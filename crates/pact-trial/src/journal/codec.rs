// SPDX-License-Identifier: MPL-2.0

use super::{
    Card, CriticalText, Journal, LIMIT, Live, MAX_PINS, MAX_ROWS, MAX_SEEN, Pin, Profile, Reader,
    Reading, Rejected, Result, Secret, TrialHistory, TrialPayment, TrialStatus, Unavailable,
    Writer, Zeroizing,
};
use super::{TrialIntentKind, TrialReviewTerms, Window};
use pact_protocol::{DeviceTarget, FamilyAction};

const STATES: [TrialStatus; 8] = [
    TrialStatus::Pending,
    TrialStatus::Reviewing,
    TrialStatus::Approved,
    TrialStatus::Declined,
    TrialStatus::Cancelled,
    TrialStatus::Expired,
    TrialStatus::Revoked,
    TrialStatus::Invalid,
];

fn status(r: &mut Reader<'_>) -> Result<TrialStatus> {
    STATES
        .get(usize::try_from(r.uint()?).map_err(|_| Rejected)?)
        .copied()
        .ok_or(Rejected)
}

fn tag(state: TrialStatus) -> Result<u64> {
    size(STATES.iter().position(|s| *s == state).ok_or(Rejected)?)
}

fn flag(r: &mut Reader<'_>) -> Result<bool> {
    match r.uint()? {
        0 => Ok(false),
        1 => Ok(true),
        _ => Err(Rejected),
    }
}

fn size(value: usize) -> Result<u64> {
    u64::try_from(value).map_err(|_| Unavailable)
}

impl Journal {
    pub(crate) fn read(original: Secret) -> Result<Self> {
        if original.is_empty() {
            return Ok(Self::default());
        }
        if original.len() > LIMIT {
            return Err(Rejected);
        }
        let mut r = Reader::new(&original);
        let extended = match r.array_in(7..=9)? {
            7 => false,
            9 => true,
            _ => return Err(Rejected),
        };
        r.require(if extended { 2 } else { 1 })?;
        let profile = Profile {
            card: r.bytes(8192)?.to_vec(),
            seed: Zeroizing::new(r.fixed()?),
        };
        Card::read(&profile.card)?;
        let mut journal = Self {
            profile: Some(profile),
            approved: flag(&mut r)?,
            ..Self::default()
        };
        for _ in 0..r.array_in(0..=MAX_PINS)? {
            let pin = Pin::read(&mut r)?;
            if journal.pins.iter().any(|p| p.id == pin.id) {
                return Err(Rejected);
            }
            journal.pins.push(pin);
        }
        for _ in 0..r.array_in(0..=MAX_ROWS)? {
            journal
                .rows
                .push(TrialHistory::read(&mut r, &journal.pins)?);
        }
        for _ in 0..r.array_in(0..=MAX_SEEN)? {
            r.array(2)?;
            if !journal.seen.insert((r.fixed()?, r.fixed()?)) {
                return Err(Rejected);
            }
        }
        if extended {
            journal.read_extension(&mut r)?;
        }
        r.finish()?;
        if journal.encode()? != original {
            return Err(Rejected);
        }
        journal.original = original;
        Ok(journal)
    }

    fn read_extension(&mut self, r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(0..=32)? {
            self.save_link(r.bytes(crate::devices::MAX_NOTICE)?.to_vec(), true)?;
        }
        let restored = r.bytes(LIMIT)?;
        if !restored.is_empty() {
            crate::archive::validate(restored)?;
            self.restored = Zeroizing::new(restored.to_vec());
        }
        Ok(())
    }

    pub(crate) fn encode(&self) -> Result<Secret> {
        let Some(profile) = &self.profile else {
            return Ok(Zeroizing::default());
        };
        let active = self.pins.iter().filter(|p| !p.revoked).count();
        if size(self.pins.len())? > MAX_PINS
            || size(self.rows.len().saturating_add(active))? > MAX_ROWS
            || size(self.seen.len())? > MAX_SEEN
        {
            return Err(Unavailable);
        }
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        let extended = !self.links.is_empty() || !self.restored.is_empty();
        w.array(if extended { 9 } else { 7 })?;
        w.uint(if extended { 2 } else { 1 })?;
        w.bytes(&profile.card)?;
        w.bytes(profile.seed.as_slice())?;
        w.uint(u64::from(self.approved))?;
        w.array(size(self.pins.len())?)?;
        let mut reserve = 0usize;
        for pin in &self.pins {
            reserve = reserve.saturating_add(pin.write(&mut w)?);
        }
        w.array(size(self.rows.len())?)?;
        for row in &self.rows {
            row.write(&mut w)?;
        }
        w.array(size(self.seen.len())?)?;
        for (id, request) in &self.seen {
            w.array(2)?;
            w.bytes(id)?;
            w.bytes(request)?;
        }
        if extended {
            w.array(size(self.links.len())?)?;
            for link in &self.links {
                w.bytes(&link.event)?;
            }
            w.bytes(&self.restored)?;
        }
        if w.byte_count().saturating_add(reserve) > LIMIT {
            return Err(Unavailable);
        }
        Ok(Zeroizing::new(w.finish()))
    }
}

impl Pin {
    fn read(r: &mut Reader<'_>) -> Result<Self> {
        r.array(8)?;
        let head = r.fixed()?;
        let id = r.fixed()?;
        let peer = r.bytes(8192)?.to_vec();
        let device = Card::read(&peer)?.device;
        let sent = Zeroizing::new(r.bytes(256)?.to_vec());
        let received = Zeroizing::new(r.bytes(256)?.to_vec());
        let revoked = flag(r)?;
        let evidence = r.bytes(8192)?.to_vec();
        let live = match r.array_in(0..=9)? {
            0 => None,
            9 if !revoked => Some(Live {
                window: {
                    let start = Reading {
                        utc: r.uint()?,
                        elapsed: r.uint()?,
                        boot: r.fixed()?,
                    };
                    let last = Reading {
                        utc: r.uint()?,
                        elapsed: r.uint()?,
                        boot: start.boot,
                    };
                    let expires = r.uint()?;
                    if !start.permits(last, expires) {
                        return Err(Rejected);
                    }
                    Window {
                        start,
                        last,
                        expires,
                    }
                },
                content: Zeroizing::new(r.bytes(65_538)?.to_vec()),
                packet: r.bytes(70_000)?.to_vec(),
                status: status(r)?,
            }),
            _ => return Err(Rejected),
        };
        Ok(Self {
            device,
            id,
            peer,
            head,
            sent,
            received,
            revoked,
            evidence,
            live,
        })
    }

    /// Keep space for the clock readings, a local revocation row and the signed
    /// event. A row with a 64-byte name and two full-width clocks fits in 254
    /// bytes. After local revocation only the event needs more space. Its
    /// 8192-byte payload adds two bytes to the empty CBOR string header.
    fn write(&self, w: &mut Writer) -> Result<usize> {
        let evidence = if self.evidence.is_empty() {
            8192 + 2
        } else {
            0
        };
        let mut reserve = if self.revoked { 0usize } else { 254 };
        w.array(8)?;
        w.bytes(&self.head)?;
        w.bytes(&self.id)?;
        w.bytes(&self.peer)?;
        w.bytes(&self.sent)?;
        w.bytes(&self.received)?;
        w.uint(u64::from(self.revoked))?;
        w.bytes(&self.evidence)?;
        if let Some(live) = &self.live {
            w.array(9)?;
            w.uint(live.window.start.utc)?;
            w.uint(live.window.start.elapsed)?;
            w.bytes(&live.window.start.boot)?;
            let before = w.byte_count();
            w.uint(live.window.last.utc)?;
            w.uint(live.window.last.elapsed)?;
            reserve = reserve.saturating_sub(w.byte_count().saturating_sub(before));
            w.uint(live.window.expires)?;
            w.bytes(&live.content)?;
            w.bytes(&live.packet)?;
            w.uint(tag(live.status)?)?;
        } else {
            w.array(0)?;
        }
        Ok(reserve.saturating_add(evidence))
    }
}

impl TrialHistory {
    fn read(r: &mut Reader<'_>, pins: &[Pin]) -> Result<Self> {
        r.array(7)?;
        let relationship_id = r.fixed::<32>()?.to_vec();
        let pin = pins
            .iter()
            .find(|p| p.id == relationship_id.as_slice())
            .ok_or(Rejected)?;
        let device_name = crate::name::check(r.text(64)?)?.as_str().to_owned();
        let incoming = flag(r)?;
        let created_millis = r.uint()?;
        let status = status(r)?;
        let (kind, payment, extra) = Self::read_terms(r)?;
        let is_payment = kind == TrialIntentKind::ClaimConfirmation;
        Ok(Self {
            relationship_id,
            device_id: crate::pairing::fingerprint(pin.device.as_bytes()),
            device_name,
            incoming,
            created_millis,
            status,
            payment,
            kind,
            extra,
            is_payment,
        })
    }

    fn write(&self, w: &mut Writer) -> Result<()> {
        w.array(7)?;
        w.bytes(&self.relationship_id)?;
        w.text(&self.device_name)?;
        w.uint(u64::from(self.incoming))?;
        w.uint(self.created_millis)?;
        w.uint(tag(self.status)?)?;
        self.write_terms(w)
    }

    pub(crate) fn read_terms(
        r: &mut Reader<'_>,
    ) -> Result<(
        TrialIntentKind,
        Option<TrialPayment>,
        Option<TrialReviewTerms>,
    )> {
        let kind = match r.uint()? {
            0 => TrialIntentKind::ContactCheck,
            1 => TrialIntentKind::ClaimConfirmation,
            2 => TrialIntentKind::ActionApproval,
            3 => TrialIntentKind::DeviceAdmission,
            4 => TrialIntentKind::DeviceRevocation,
            _ => return Err(Rejected),
        };
        match (kind, r.array_in(0..=5)?) {
            (_, 0) => Ok((kind, None, None)),
            (TrialIntentKind::ActionApproval, 1) => Ok((
                kind,
                None,
                Some(TrialReviewTerms::ActionApproval {
                    action: (&FamilyAction::read(r)?).into(),
                }),
            )),
            (TrialIntentKind::DeviceAdmission, 1) => Ok((
                kind,
                None,
                Some(TrialReviewTerms::DeviceAdmission {
                    device: DeviceTarget::read(r)?.into(),
                }),
            )),
            (TrialIntentKind::DeviceRevocation, 1) => Ok((
                kind,
                None,
                Some(TrialReviewTerms::DeviceRevocation {
                    device: DeviceTarget::read(r)?.into(),
                }),
            )),
            (TrialIntentKind::ClaimConfirmation, 5) => {
                let draft = TrialPayment {
                    amount: r.text(21)?.to_owned(),
                    currency: r.text(3)?.to_owned(),
                    beneficiary: r.text(CriticalText::MAX_LEN)?.to_owned(),
                    account: r.text(34)?.to_owned(),
                    purpose: r.text(CriticalText::MAX_LEN)?.to_owned(),
                };
                draft.claim()?;
                Ok((kind, Some(draft), None))
            }
            _ => Err(Rejected),
        }
    }

    pub(crate) fn write_terms(&self, w: &mut Writer) -> Result<()> {
        w.uint(match self.kind {
            TrialIntentKind::ContactCheck => 0,
            TrialIntentKind::ClaimConfirmation => 1,
            TrialIntentKind::ActionApproval => 2,
            TrialIntentKind::DeviceAdmission => 3,
            TrialIntentKind::DeviceRevocation => 4,
        })?;
        match (self.kind, &self.payment, &self.extra) {
            (_, None, None) => w.array(0)?,
            (
                TrialIntentKind::ActionApproval,
                None,
                Some(TrialReviewTerms::ActionApproval { action }),
            ) => {
                w.array(1)?;
                action.checked()?.write(w)?;
            }
            (
                TrialIntentKind::DeviceAdmission,
                None,
                Some(TrialReviewTerms::DeviceAdmission { device }),
            )
            | (
                TrialIntentKind::DeviceRevocation,
                None,
                Some(TrialReviewTerms::DeviceRevocation { device }),
            ) => {
                w.array(1)?;
                device.target()?.write(w)?;
            }
            (TrialIntentKind::ClaimConfirmation, Some(draft), None) => {
                w.array(5)?;
                for text in [
                    &draft.amount,
                    &draft.currency,
                    &draft.beneficiary,
                    &draft.account,
                    &draft.purpose,
                ] {
                    w.text(text)?;
                }
            }
            _ => return Err(Rejected),
        }
        Ok(())
    }
}
