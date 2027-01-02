// SPDX-License-Identifier: MPL-2.0

//! The state of one screen from one transaction. Each transaction reads the
//! complete store, so a call for each field and each contact is too slow.

use crate::{
    TrialContact, TrialExchange, TrialHistory, TrialRecoveryTask, TrialRequestAccess, TrialResume,
    TrialSavedDevice, TrialTrustHistory, error::Result, journal::reading, signer::local_time,
};

/// A saved contact with the request types that it can use now.
#[derive(uniffi::Record)]
pub struct TrialSavedContact {
    /// The verified active device.
    pub contact: TrialContact,
    /// The open request types and the end of the wait.
    pub access: TrialRequestAccess,
    /// An introduced route was not confirmed by an in-person pairing.
    pub introduced: bool,
}

/// The committed journal as one screen shows it.
#[derive(uniffi::Record)]
pub struct TrialSnapshot {
    /// The verified active devices.
    pub contacts: Vec<TrialSavedContact>,
    /// Whether this device has an identity.
    pub has_identity: bool,
    /// The history, newest first.
    pub history: Vec<TrialHistory>,
    /// The live work that the user can continue.
    pub tasks: Vec<TrialRecoveryTask>,
    /// The stage of a remote pairing. Empty without one.
    pub remote_stage: String,
    /// Every saved device, including blocked and revoked devices.
    pub devices: Vec<TrialSavedDevice>,
    /// The accepted permission links between devices.
    pub trust: Vec<TrialTrustHistory>,
    /// The relationship that is selected after this call.
    pub current: Option<Vec<u8>>,
    /// The restored state of the contact that this call selected.
    pub selected: Option<TrialResume>,
    /// True if an unfinished key change stopped the selection.
    pub paused: bool,
}

#[uniffi::export]
impl TrialExchange {
    /// Reads the state of one screen in one transaction. With a relationship,
    /// it first selects that contact and restores the committed request or
    /// reply. An unfinished key change pauses the contact and selects nothing.
    /// The read of the tasks drops an expired invitation, so the stage is then
    /// empty.
    ///
    /// # Errors
    ///
    /// Fails on a lock, stale storage or an invalid record. Rejects an unknown
    /// or revoked contact.
    pub fn snapshot(&self, relationship_id: Option<Vec<u8>>) -> Result<TrialSnapshot> {
        self.run(move |s| {
            let mut selected = None;
            let mut paused = false;
            if let Some(id) = relationship_id {
                paused = s.journal.confirmable(&id)?.rotation.blocked();
                if paused {
                    s.deselect();
                } else {
                    selected = Some(s.restore(self, &id)?);
                }
            }
            let now = reading(local_time(self)?)?;
            let tasks = s.journal.tasks(self)?;
            let journal = &s.journal;
            Ok(TrialSnapshot {
                contacts: journal
                    .pins
                    .iter()
                    .filter(|pin| !pin.revoked)
                    .map(|pin| {
                        Ok(TrialSavedContact {
                            contact: pin.contact(journal)?,
                            access: journal.access(pin, now)?,
                            introduced: journal.introductions.was_introduced(&pin.id),
                        })
                    })
                    .collect::<Result<_>>()?,
                has_identity: journal.profile.is_some(),
                history: journal.history()?,
                tasks,
                remote_stage: crate::remote::stage(self, journal)?,
                devices: journal.devices()?,
                trust: (0..journal.links.len())
                    .map(|i| journal.display_trust(i))
                    .collect::<Result<_>>()?,
                current: s.contact().map(|c| c.relationship_id),
                selected,
                paused,
            })
        })
    }
}
