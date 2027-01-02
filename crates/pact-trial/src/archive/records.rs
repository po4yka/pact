// SPDX-License-Identifier: MPL-2.0

//! Portable, read-only records. Device identifiers are display data, never routes.

use super::{TrialRecoveredContact, TrialRecovery};
use crate::{
    TrialError::{Rejected, Unavailable},
    TrialHistory, TrialStatus,
    error::Result,
    identity::Card,
    journal::{Id, Journal},
    name,
    pairing::fingerprint,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::SystemEntropy;
use std::collections::{BTreeMap, BTreeSet};
use zeroize::{Zeroize, Zeroizing};

const MAX_ITEMS: u64 = 4096;
const MAX_UTC_MILLIS: u64 = 253_402_300_799_999;
const OUTCOMES: [TrialStatus; 6] = [
    TrialStatus::Approved,
    TrialStatus::Declined,
    TrialStatus::Cancelled,
    TrialStatus::Expired,
    TrialStatus::Revoked,
    TrialStatus::Invalid,
];

#[derive(Default)]
pub(super) struct Records {
    haptics: Option<bool>,
    pub(super) source: Option<Card>,
    contacts: BTreeMap<Id, TrialRecoveredContact>,
    rows: Vec<(Id, Id, TrialHistory)>,
}

fn flag(r: &mut Reader<'_>) -> Result<bool> {
    match r.uint()? {
        0 => Ok(false),
        1 => Ok(true),
        _ => Err(Rejected),
    }
}

fn row(r: &mut Reader<'_>) -> Result<(Id, TrialHistory)> {
    r.array(6)?;
    let device = r.fixed()?;
    let incoming = flag(r)?;
    let created_millis = r.uint()?;
    if created_millis > MAX_UTC_MILLIS {
        return Err(Rejected);
    }
    let status = *OUTCOMES
        .get(usize::try_from(r.uint()?).map_err(|_| Rejected)?)
        .ok_or(Rejected)?;
    let (kind, payment, extra) = TrialHistory::read_terms(r)?;
    let is_payment = kind == crate::TrialIntentKind::ClaimConfirmation;
    Ok((
        device,
        TrialHistory {
            history_ref: None,
            remote: None,
            relationship_id: Vec::new(),
            device_name: String::new(),
            device_id: fingerprint(&device),
            incoming,
            created_millis,
            status,
            is_payment,
            payment,
            kind,
            extra,
        },
    ))
}

fn header(w: &mut Writer, class: u64, id: &Id) -> Result<()> {
    w.map(3)?;
    w.uint(0)?;
    w.uint(class)?;
    w.uint(1)?;
    w.bytes(id)?;
    w.uint(2)?;
    Ok(())
}

fn write_row(w: &mut Writer, device: &Id, record: &TrialHistory) -> Result<()> {
    if record.created_millis > MAX_UTC_MILLIS {
        return Err(Rejected);
    }
    w.array(6)?;
    w.bytes(device)?;
    w.uint(u64::from(record.incoming))?;
    w.uint(record.created_millis)?;
    let index = OUTCOMES
        .iter()
        .position(|s| *s == record.status)
        .ok_or(Rejected)?;
    w.uint(u64::try_from(index).map_err(|_| Rejected)?)?;
    record.write_terms(w)
}

impl Records {
    /// Reads the records. An earlier build archived a card with a random device
    /// ID. Its records stay, without the guide for a lost phone.
    pub(super) fn read(bytes: &[u8]) -> Result<Self> {
        let mut out = Self::default();
        let mut r = Reader::new(bytes);
        let mut ids = BTreeSet::new();
        for _ in 0..r.array_in(1..=MAX_ITEMS)? {
            r.map(3)?;
            r.require(0)?;
            let class = r.uint()?;
            r.require(1)?;
            let id = r.fixed()?;
            if !ids.insert((class, id)) {
                return Err(Rejected);
            }
            r.require(2)?;
            match class {
                1 if id == [0; 32] => {
                    r.array(1)?;
                    out.haptics = Some(flag(&mut r)?);
                }
                2 => {
                    r.array(2)?;
                    let device_name = name::check(r.text(name::MAX_DEVICE_NAME)?)?
                        .as_str()
                        .to_owned();
                    let revoked = flag(&mut r)?;
                    out.contacts.insert(
                        id,
                        TrialRecoveredContact {
                            device_id: fingerprint(&id),
                            device_name,
                            revoked,
                        },
                    );
                }
                3 => {
                    let (device, history) = row(&mut r)?;
                    out.rows.push((id, device, history));
                }
                5 if out.source.is_none() => {
                    let bytes = r.bytes(8192)?;
                    let card = Card::upgrade(bytes)?;
                    if card.bytes == bytes && card.device.as_bytes() == &id {
                        out.source = Some(card);
                    }
                }
                _ => return Err(Rejected),
            }
        }
        r.finish()?;
        out.resolve_names()?;
        Ok(out)
    }

    fn resolve_names(&mut self) -> Result<()> {
        for (_, id, entry) in &mut self.rows {
            entry
                .device_name
                .clone_from(&self.contacts.get(id).ok_or(Rejected)?.device_name);
        }
        Ok(())
    }

    pub(super) fn encode(&self) -> Result<Zeroizing<Vec<u8>>> {
        let count = self
            .rows
            .len()
            .saturating_add(self.contacts.len())
            .saturating_add(usize::from(self.haptics.is_some()))
            .saturating_add(usize::from(self.source.is_some()));
        let count = u64::try_from(count).map_err(|_| Unavailable)?;
        if !(1..=MAX_ITEMS).contains(&count) {
            return Err(Unavailable);
        }
        let mut w = Writer::with_cleanup(Zeroize::zeroize);
        w.array(count)?;
        if let Some(value) = self.haptics {
            header(&mut w, 1, &[0; 32])?;
            w.array(1)?;
            w.uint(u64::from(value))?;
        }
        for (id, contact) in &self.contacts {
            header(&mut w, 2, id)?;
            w.array(2)?;
            w.text(&contact.device_name)?;
            w.uint(u64::from(contact.revoked))?;
        }
        for (id, device, record) in &self.rows {
            header(&mut w, 3, id)?;
            write_row(&mut w, device, record)?;
        }
        if let Some(source) = &self.source {
            header(&mut w, 5, source.device.as_bytes())?;
            w.bytes(&source.bytes)?;
        }
        Ok(Zeroizing::new(w.finish()))
    }

    pub(super) fn expire(&mut self, now: u64) -> bool {
        let mut changed = false;
        for (_, _, entry) in &mut self.rows {
            changed |= entry.expire_terms(now);
        }
        changed
    }

    pub(super) fn include(&mut self, journal: &Journal, haptics: bool) -> Result<()> {
        self.haptics = Some(haptics);
        self.source = Some(Card::read(&journal.profile.as_ref().ok_or(Rejected)?.card)?);
        let mut devices = BTreeMap::new();
        for pin in &journal.pins {
            let id = *pin.device.as_bytes();
            let device_name = Card::read(&pin.peer)?.name.as_str().to_owned();
            let old = self.contacts.get(&id);
            if old.is_some_and(|contact| contact.device_name != device_name) {
                return Err(Rejected);
            }
            let revoked = pin.revoked || old.is_some_and(|contact| contact.revoked);
            self.contacts.insert(
                id,
                TrialRecoveredContact {
                    device_id: fingerprint(&id),
                    device_name,
                    revoked,
                },
            );
            let earlier = pin.previous.iter().map(|(old, _)| *old);
            let former = pin.met.iter().flat_map(|met| &met.former);
            let ended = earlier.chain(former.map(|old| old.id));
            devices.extend(ended.chain([pin.id]).map(|relationship| (relationship, id)));
        }
        let mut ids: BTreeSet<_> = self.rows.iter().map(|(id, _, _)| *id).collect();
        for record in journal.rows.iter().filter(|row| !row.status.open()) {
            let device = *devices
                .get(record.relationship_id.as_slice())
                .ok_or(Rejected)?;
            let id = SystemEntropy::public_bytes()?;
            if !ids.insert(id) {
                return Err(Unavailable);
            }
            self.rows.push((id, device, record.clone()));
        }
        Ok(())
    }

    /// Adds a journal whose contacts are no longer active. The guide for a lost
    /// phone needs signatures with the current labels, so no source card stays.
    pub(super) fn retire(&mut self, journal: &Journal) -> Result<()> {
        let haptics = self.haptics;
        for pin in &journal.pins {
            if let Some(contact) = self.contacts.get_mut(pin.device.as_bytes()) {
                Card::read(&pin.peer)?
                    .name
                    .as_str()
                    .clone_into(&mut contact.device_name);
            }
        }
        self.include(journal, false)?;
        self.haptics = haptics;
        self.source = None;
        Ok(())
    }

    /// Encodes the records and drops the oldest decisions that do not fit.
    pub(super) fn fit(&mut self, limit: usize) -> Result<Zeroizing<Vec<u8>>> {
        if self.haptics.is_none() && self.contacts.is_empty() && self.rows.is_empty() {
            return Ok(Zeroizing::default());
        }
        loop {
            match self.encode() {
                Ok(bytes) if bytes.len() <= limit => return Ok(bytes),
                Ok(_) | Err(Unavailable) if !self.rows.is_empty() => {
                    let excess = self.rows.len().div_ceil(16);
                    self.rows.drain(..excess);
                }
                Ok(_) => return Err(Unavailable),
                Err(error) => return Err(error),
            }
        }
    }

    pub(super) fn display(self) -> Result<TrialRecovery> {
        let mut history = Vec::with_capacity(self.rows.len());
        for (_, _, mut entry) in self.rows.into_iter().rev() {
            entry.display_terms()?;
            history.push(entry);
        }
        Ok(TrialRecovery {
            haptics: self.haptics,
            contacts: self.contacts.into_values().collect(),
            history,
        })
    }
}
