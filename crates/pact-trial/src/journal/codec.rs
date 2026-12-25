// SPDX-License-Identifier: MPL-2.0

mod aliases;
mod clock;
mod history;
mod pin;

use super::{
    Card, CriticalText, Journal, LIMIT, Live, MAX_PINS, MAX_ROWS, MAX_SEEN, Pin, Profile, Reader,
    Rejected, Result, Secret, TrialHistory, TrialPayment, TrialStatus, Unavailable, Writer,
    Zeroizing,
};
use super::{TrialIntentKind, TrialReviewTerms, Window};
use crate::meeting::Pending;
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
        let (version, outdated) = read_layout(&mut r)?;
        let profile = Profile {
            card: r.bytes(8192)?.to_vec(),
            seed: Zeroizing::new(r.fixed()?),
        };
        Card::read(&profile.card)?;
        let mut journal = Self {
            profile: Some(profile),
            approved: flag(&mut r)?,
            outdated,
            ..Self::default()
        };
        journal.read_pins(&mut r, version, outdated)?;
        for _ in 0..r.array_in(0..=MAX_ROWS)? {
            let row = TrialHistory::read(&mut r, &journal.pins)?;
            journal.rows.push(row);
        }
        for _ in 0..r.array_in(0..=MAX_SEEN)? {
            r.array(2)?;
            if !journal.seen.insert((r.fixed()?, r.fixed()?)) {
                return Err(Rejected);
            }
        }
        if outdated {
            if version >= 2 {
                journal.read_old_extension(&mut r)?;
            }
            journal.original = original;
            return Ok(journal);
        }
        let meeting = r.bytes(crate::meeting::MAX_STATE)?;
        if !meeting.is_empty() {
            journal.meeting = Some(Pending::decode(meeting)?);
        }
        journal.read_extra(&mut r, version)?;
        r.finish()?;
        let (canonical, excess) = journal.encode_bounded()?;
        if canonical != original {
            return Err(Rejected);
        }
        journal.legacy_excess = excess;
        journal.original = original;
        Ok(journal)
    }

    fn read_extra(&mut self, r: &mut Reader<'_>, version: u64) -> Result<()> {
        if version >= 2 {
            self.read_extension(r)?;
        }
        if version >= 3 {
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
        if version >= 4 {
            self.remote = Zeroizing::new(r.bytes(65_536)?.to_vec());
        }
        if version >= 5 {
            self.device_keys = crate::rotation::DeviceKeys::decode(r.bytes(256)?)?;
        }
        if version >= 6 {
            self.read_events(r, version)?;
        }
        if version >= 7 {
            self.read_aliases(r)?;
        }
        Ok(())
    }

    fn read_extension(&mut self, r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(0..=32)? {
            self.save_link(r.bytes(crate::devices::MAX_NOTICE)?.to_vec(), true)?;
        }
        self.read_restored(r)
    }

    fn read_pins(&mut self, r: &mut Reader<'_>, version: u64, outdated: bool) -> Result<()> {
        for _ in 0..r.array_in(0..=MAX_PINS)? {
            let pin = Pin::read(r, version, outdated)?;
            if self.pins.iter().any(|p| p.id == pin.id) {
                return Err(Rejected);
            }
            self.pins.push(pin);
        }
        Ok(())
    }

    /// Skips the device links: their signatures bind an earlier pairing.
    fn read_old_extension(&mut self, r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(0..=32)? {
            r.bytes(crate::devices::MAX_NOTICE)?;
        }
        self.read_restored(r)
    }

    fn read_restored(&mut self, r: &mut Reader<'_>) -> Result<()> {
        let restored = r.bytes(LIMIT)?;
        if !restored.is_empty() {
            crate::archive::validate(restored)?;
            self.restored = Zeroizing::new(restored.to_vec());
        }
        Ok(())
    }

    fn layout(&self) -> u64 {
        let continuity = !self.introductions.is_empty()
            || !self.circle.is_empty()
            || self.pins.iter().any(|p| !p.rotation.is_empty());
        if !self.aliases.is_empty() {
            7
        } else if self.has_events() {
            6
        } else if !self.device_keys.is_empty() {
            5
        } else if !self.remote.is_empty()
            || self
                .pins
                .iter()
                .any(|p| p.remote.is_some() || p.previous.is_some())
        {
            4
        } else if continuity {
            3
        } else if !self.links.is_empty() || !self.restored.is_empty() {
            2
        } else {
            1
        }
    }

    pub(crate) fn encode(&self) -> Result<Secret> {
        let (bytes, excess) = self.encode_bounded()?;
        if excess > self.legacy_excess {
            return Err(Unavailable);
        }
        Ok(bytes)
    }

    fn encode_bounded(&self) -> Result<(Secret, usize)> {
        let Some(profile) = &self.profile else {
            return Ok((Zeroizing::default(), 0));
        };
        let active = self.pins.iter().filter(|p| !p.revoked).count();
        if size(self.pins.len())? > MAX_PINS
            || size(self.rows.len().saturating_add(active))? > MAX_ROWS
            || size(self.seen.len())? > MAX_SEEN
        {
            return Err(Unavailable);
        }
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        let version = self.layout();
        w.array(fields(version)?.saturating_add(1))?;
        w.uint(version.saturating_add(PAIRING_IN_PERSON))?;
        w.bytes(&profile.card)?;
        w.bytes(profile.seed.as_slice())?;
        w.uint(u64::from(self.approved))?;
        w.array(size(self.pins.len())?)?;
        let mut reserve = if self.device_keys.is_empty() {
            0usize
        } else {
            8
        };
        for pin in &self.pins {
            reserve = reserve.saturating_add(pin.write(&mut w, version)?);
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
        match &self.meeting {
            Some(pending) => w.bytes(&pending.encode()?)?,
            None => w.bytes(&[])?,
        }
        reserve = reserve.saturating_sub(self.write_extra(&mut w, version)?);
        if w.byte_count().saturating_add(reserve) > LIMIT {
            return Err(Unavailable);
        }
        let excess = w
            .byte_count()
            .saturating_add(reserve)
            .saturating_add(self.trust_reserve())
            .saturating_sub(LIMIT);
        Ok((Zeroizing::new(w.finish()), excess))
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
        if version >= 3 {
            growth = clock::write_introductions(w, &self.introductions)?;
            w.array(size(self.circle.len())?)?;
            for id in &self.circle {
                w.bytes(id)?;
            }
        }
        if version >= 4 {
            w.bytes(&self.remote)?;
        }
        if version >= 5 {
            w.bytes(&self.device_keys.encode()?)?;
            growth = growth.saturating_add(self.device_keys.clock_growth()?);
        }
        if version >= 6 {
            self.write_events(w)?;
        }
        if version >= 7 {
            self.write_aliases(w)?;
        }
        Ok(growth)
    }
}

impl TrialHistory {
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

/// Added to the layout version since the signatures use only trial labels.
const TRIAL_LABELS: u64 = 8;
/// Added to the layout version since the pairing in person of ADR-049. This
/// journal has one more field, the unfinished pairing.
const PAIRING_IN_PERSON: u64 = 16;

/// The fields of a layout without the unfinished pairing.
fn fields(version: u64) -> Result<u64> {
    Ok(match version {
        1 => 7,
        2 => 9,
        3 => 11,
        4 => 12,
        5 => 13,
        6 => 14,
        7 => 15,
        _ => return Err(Rejected),
    })
}

/// Returns the layout version, and true for a journal from before the
/// pairing in person of ADR-049.
fn read_layout(r: &mut Reader<'_>) -> Result<(u64, bool)> {
    let found = r.array_in(7..=16)?;
    let number = r.uint()?;
    let version = [PAIRING_IN_PERSON, TRIAL_LABELS, 0]
        .into_iter()
        .find_map(|offset| number.checked_sub(offset).filter(|v| *v > 0))
        .ok_or(Rejected)?;
    let outdated = number <= PAIRING_IN_PERSON;
    if found != fields(version)?.saturating_add(u64::from(!outdated)) {
        return Err(Rejected);
    }
    Ok((version, outdated))
}
