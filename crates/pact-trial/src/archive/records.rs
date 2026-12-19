// SPDX-License-Identifier: MPL-2.0

//! Portable, read-only records. Device identifiers are display data, never routes.

use super::{TrialRecoveredContact, TrialRecovery};
use crate::{
    TrialError::{Rejected, Unavailable},
    TrialHistory, TrialPayment, TrialStatus,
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
                _ => return Err(Rejected),
            }
        }
        r.finish()?;
        for (_, id, entry) in &mut out.rows {
            entry
                .device_name
                .clone_from(&out.contacts.get(id).ok_or(Rejected)?.device_name);
        }
        Ok(out)
    }

    pub(super) fn encode(&self) -> Result<Zeroizing<Vec<u8>>> {
        let count = self
            .rows
            .len()
            .saturating_add(self.contacts.len())
            .saturating_add(usize::from(self.haptics.is_some()));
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
            devices.insert(pin.id, id);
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

    pub(super) fn display(self) -> Result<TrialRecovery> {
        let mut history = Vec::with_capacity(self.rows.len());
        for (_, _, mut entry) in self.rows.into_iter().rev() {
            if let Some(p) = &entry.payment {
                entry.payment = Some(TrialPayment::display(&p.claim()?));
            }
            history.push(entry);
        }
        Ok(TrialRecovery {
            haptics: self.haptics,
            contacts: self.contacts.into_values().collect(),
            history,
        })
    }
}
