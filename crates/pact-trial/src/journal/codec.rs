// SPDX-License-Identifier: MPL-2.0

mod clock;

use super::{
    Card, CriticalText, Journal, LIMIT, Live, MAX_PINS, MAX_ROWS, MAX_SEEN, Pin, Profile, Reader,
    Rejected, Result, Secret, TrialHistory, TrialPayment, TrialStatus, Unavailable, Writer,
    Zeroizing,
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
        let version = match r.array_in(7..=11)? {
            7 => 1,
            9 => 2,
            11 => 3,
            _ => return Err(Rejected),
        };
        r.require(version)?;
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
        journal.read_extra(&mut r, version)?;
        r.finish()?;
        if journal.encode()? != original {
            return Err(Rejected);
        }
        journal.original = original;
        Ok(journal)
    }

    fn read_extra(&mut self, r: &mut Reader<'_>, version: u64) -> Result<()> {
        if version >= 2 {
            self.read_extension(r)?;
        }
        if version == 3 {
            self.introductions = crate::introduction::Introductions::decode(
                r.bytes(crate::introduction::MAX_STATE)?,
            )?;
            for _ in 0..r.array_in(0..=MAX_PINS)? {
                let id = r.fixed()?;
                if !self.pins.iter().any(|pin| pin.id == id) || !self.circle.insert(id) {
                    return Err(Rejected);
                }
            }
        }
        Ok(())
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
        let continuity = !self.introductions.is_empty()
            || !self.circle.is_empty()
            || self.pins.iter().any(|p| !p.rotation.is_empty());
        let (fields, version) = if continuity {
            (11, 3)
        } else if !self.links.is_empty() || !self.restored.is_empty() {
            (9, 2)
        } else {
            (7, 1)
        };
        w.array(fields)?;
        w.uint(version)?;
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
        reserve = reserve.saturating_sub(self.write_extra(&mut w, version)?);
        if w.byte_count().saturating_add(reserve) > LIMIT {
            return Err(Unavailable);
        }
        Ok(Zeroizing::new(w.finish()))
    }
    fn write_extra(&self, w: &mut Writer, version: u64) -> Result<usize> {
        let mut growth = 0;
        if version >= 2 {
            w.array(size(self.links.len())?)?;
            for link in &self.links {
                w.bytes(&link.event)?;
            }
            w.bytes(&self.restored)?;
        }
        if version == 3 {
            growth = clock::write_introductions(w, &self.introductions)?;
            w.array(size(self.circle.len())?)?;
            for id in &self.circle {
                w.bytes(id)?;
            }
        }
        Ok(growth)
    }
}

impl Pin {
    fn read(r: &mut Reader<'_>) -> Result<Self> {
        let rotated = r.array_in(8..=9)? == 9;
        let head = r.fixed()?;
        let id = r.fixed()?;
        let peer = r.bytes(8192)?.to_vec();
        let device = Card::read(&peer)?.device;
        let sent = Zeroizing::new(r.bytes(256)?.to_vec());
        let received = Zeroizing::new(r.bytes(256)?.to_vec());
        let revoked = flag(r)?;
        let evidence = r.bytes(8192)?.to_vec();
        let live = match r.array_in(0..=11)? {
            0 => None,
            fields @ (9 | 11) if !revoked => Some(Live {
                window: Window::read(r, fields == 11)?,
                content: Zeroizing::new(r.bytes(65_538)?.to_vec()),
                packet: r.bytes(70_000)?.to_vec(),
                status: status(r)?,
            }),
            _ => return Err(Rejected),
        };
        let rotation = if rotated {
            if revoked {
                return Err(Rejected);
            }
            crate::rotation::State::decode(r.bytes(65_536)?)?
        } else {
            crate::rotation::State::default()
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
            rotation,
            live,
        })
    }

    /// Keep space for the clock readings, a local revocation row and the signed
    /// event. The 254 bytes cover a row with a 64-byte name, the live and
    /// device clocks, and growth of their CBOR headers. After local revocation
    /// only the event needs more space. Its 8192-byte payload adds two bytes
    /// to the empty CBOR string header.
    fn write(&self, w: &mut Writer) -> Result<usize> {
        let evidence = if self.evidence.is_empty() {
            8192 + 2
        } else {
            0
        };
        let mut reserve = if self.revoked { 0usize } else { 254 };
        w.array(if self.rotation.is_empty() { 8 } else { 9 })?;
        w.bytes(&self.head)?;
        w.bytes(&self.id)?;
        w.bytes(&self.peer)?;
        w.bytes(&self.sent)?;
        w.bytes(&self.received)?;
        w.uint(u64::from(self.revoked))?;
        w.bytes(&self.evidence)?;
        if let Some(live) = &self.live {
            reserve = reserve.saturating_sub(live.window.write(w)?);
            w.bytes(&live.content)?;
            w.bytes(&live.packet)?;
            w.uint(tag(live.status)?)?;
        } else {
            w.array(0)?;
        }
        if !self.rotation.is_empty() {
            reserve = reserve.saturating_sub(clock::write_rotation(w, &self.rotation)?);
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
