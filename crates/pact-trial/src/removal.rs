// SPDX-License-Identifier: MPL-2.0

//! Removal of a saved device from this phone. It gives no trust back: only a
//! new pairing can add the device again.

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange,
    error::Result,
    identity::Card,
    journal::{Journal, Pin, Secret},
    pairing::{Pairing, fingerprint},
};

/// Whether this phone can remove the record of a saved device.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialRemoval {
    /// The user can remove the record after a confirmation.
    Allowed,
    /// The device signed its own revocation. The record keeps it out.
    Revoked,
    /// A device link uses the record to check the trust history.
    Linked,
    /// The block comes from a journal of an earlier pairing. The upgrade dropped
    /// the evidence, so the block can be a signed revocation.
    Retired,
}

/// A saved device, including a device that this phone blocked.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialSavedDevice {
    /// The local pairing.
    pub relationship_id: Vec<u8>,
    /// The name from the saved card.
    pub device_name: String,
    /// The full fingerprint from the saved card.
    pub device_id: String,
    /// True after a local block or a signed revocation.
    pub blocked: bool,
    /// Whether the user can remove this record.
    pub removal: TrialRemoval,
}

impl std::fmt::Debug for TrialSavedDevice {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("TrialSavedDevice(..)")
    }
}

impl Journal {
    fn removal(&self, pin: &Pin) -> TrialRemoval {
        if !pin.evidence.is_empty() {
            TrialRemoval::Revoked
        } else if self.links.iter().any(|link| link.has(pin.device)) {
            TrialRemoval::Linked
        } else if pin.revoked && !self.current(pin) {
            TrialRemoval::Retired
        } else {
            TrialRemoval::Allowed
        }
    }

    /// An upgrade makes a new local card, and the relationship binds both cards.
    fn current(&self, pin: &Pin) -> bool {
        self.profile
            .as_ref()
            .and_then(|profile| Card::read(&profile.card).ok())
            .is_some_and(|card| Pairing::binds(card, pin))
    }

    /// The relationships of the pin stay used: no pairing can make them again.
    fn remove(&mut self, id: &[u8]) -> Result<()> {
        let index = self.pins.iter().position(|p| p.id == id).ok_or(Stale)?;
        let pin = self.pins.get(index).ok_or(Stale)?;
        if self.removal(pin) != TrialRemoval::Allowed {
            return Err(Rejected);
        }
        let id = pin.id;
        let earlier = pin.met.iter().flat_map(|met| &met.former).map(|old| old.id);
        let previous = pin.previous.as_ref().map(|(old, _)| *old);
        self.used.extend(earlier.chain(previous).chain([id]));
        if !self.remote.is_empty() && crate::remote::involves(&self.remote, &pin.peer, &id)? {
            self.remote = Secret::default();
        }
        self.rows.retain(|row| !pin.owns(&row.relationship_id));
        self.seen
            .retain(|(relationship, _)| !pin.owns(relationship));
        self.introductions.forget(&id);
        self.forget_meeting(&id);
        self.aliases.remove(&id);
        self.circle.remove(&id);
        self.pins.remove(index);
        Ok(())
    }
}

impl Journal {
    pub(crate) fn devices(&self) -> Result<Vec<TrialSavedDevice>> {
        self.pins
            .iter()
            .map(|pin| {
                Ok(TrialSavedDevice {
                    relationship_id: pin.id.to_vec(),
                    device_name: Card::read(&pin.peer)?.name.as_str().to_owned(),
                    device_id: fingerprint(pin.device.as_bytes()),
                    blocked: pin.revoked,
                    removal: self.removal(pin),
                })
            })
            .collect()
    }
}

#[uniffi::export]
impl TrialExchange {
    /// Lists every saved device, including blocked and revoked devices.
    ///
    /// # Errors
    ///
    /// Fails on lock, stale storage or invalid records.
    pub fn saved_devices(&self) -> Result<Vec<TrialSavedDevice>> {
        self.run(|s| s.journal.devices())
    }

    /// Removes the device with its routes, requests, history and private label.
    /// A new pairing makes a new relationship, so no old packet can return. The
    /// relationships of the device stay in the list of used relationships.
    ///
    /// # Errors
    ///
    /// Rejects a signed revocation, a linked device, a block from before an upgrade, an unknown device and a failed commit. `Unavailable` when the list of used relationships is full.
    pub fn remove_device(&self, relationship_id: Vec<u8>) -> Result<()> {
        self.run(move |s| {
            s.journal.remove(&relationship_id)?;
            s.deselect();
            Ok(())
        })
    }
}
