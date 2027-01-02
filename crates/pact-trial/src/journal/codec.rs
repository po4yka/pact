// SPDX-License-Identifier: MPL-2.0

mod aliases;
mod clock;
mod history;
mod layout;
mod pin;
mod terms;
mod used;

use super::{
    Card, CriticalText, Journal, LIMIT, Live, MAX_PINS, MAX_ROWS, MAX_SEEN, MAX_USED, Pin, Profile,
    Reader, Rejected, Result, Secret, TrialHistory, TrialPayment, TrialStatus, Unavailable, Writer,
    Zeroizing,
};
use super::{TrialIntentKind, TrialReviewTerms, Window};
use crate::meeting::Pending;
use layout::{DEVICE_ID, Layout, fields, read_layout};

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
        let layout = read_layout(&mut r)?;
        let profile = Profile {
            card: layout.card(r.bytes(8192)?)?.bytes,
            seed: Zeroizing::new(r.fixed()?),
        };
        let mut journal = Self {
            profile: Some(profile),
            approved: flag(&mut r)?,
            outdated: layout.outdated,
            ..Self::default()
        };
        journal.read_pins(&mut r, layout)?;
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
        if layout.outdated {
            journal.read_outdated(&mut r, layout)?;
            journal.original = original;
            return Ok(journal);
        }
        let meeting = r.bytes(crate::meeting::MAX_STATE)?;
        if !meeting.is_empty() {
            journal.meeting = Some(Pending::decode(meeting)?);
        }
        journal.read_extra(&mut r, layout.version)?;
        r.finish()?;
        let (canonical, excess) = journal.encode_bounded()?;
        if canonical != original {
            return Err(Rejected);
        }
        journal.legacy_excess = excess;
        journal.original = original;
        Ok(journal)
    }

    /// Skips an unfinished pairing and reads what stays after the upgrade.
    fn read_outdated(&mut self, r: &mut Reader<'_>, layout: Layout) -> Result<()> {
        if layout.in_person {
            r.bytes(crate::meeting::MAX_STATE)?;
        }
        if layout.version >= 2 {
            self.read_old_extension(r)?;
        }
        if layout.version >= 8 {
            Self::skip_to_used(r)?;
            self.read_used(r)?;
        }
        Ok(())
    }

    /// Skips the fields of layouts 3 to 7, which do not stay after the upgrade.
    fn skip_to_used(r: &mut Reader<'_>) -> Result<()> {
        r.bytes(crate::introduction::MAX_STATE)?;
        for _ in 0..r.array_in(0..=MAX_PINS)? {
            r.fixed::<32>()?;
        }
        r.bytes(65_536)?;
        r.bytes(256)?;
        Self::skip_events(r)?;
        for _ in 0..r.array_in(0..=MAX_PINS)? {
            r.array(2)?;
            r.fixed::<32>()?;
            r.text(crate::name::MAX_DEVICE_NAME)?;
        }
        Ok(())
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
            self.read_aliases(r, version)?;
        }
        if version >= 8 {
            self.read_used(r)?;
        }
        Ok(())
    }

    fn read_extension(&mut self, r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(0..=32)? {
            self.save_link(r.bytes(crate::devices::MAX_NOTICE)?.to_vec(), true)?;
        }
        self.read_restored(r)
    }

    fn read_pins(&mut self, r: &mut Reader<'_>, layout: Layout) -> Result<()> {
        for _ in 0..r.array_in(0..=MAX_PINS)? {
            let pin = Pin::read(r, layout)?;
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
        if !self.used.is_empty() {
            8
        } else if !self.aliases.is_empty() {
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
        w.uint(version.saturating_add(DEVICE_ID))?;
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
        if version >= 8 {
            self.write_used(w)?;
        }
        Ok(growth)
    }
}
