// SPDX-License-Identifier: MPL-2.0

//! The pairing in person of ADR-049 (`protocol/schemas/pairing.md`) with
//! trial labels. Two scanned codes commit to the offers of both phones. The
//! signed messages then prove the possession of the keys. The journal keeps
//! an unfinished pairing, so a lock or a restart loses no step.

mod contacts;
mod flow;
mod items;
mod state;
mod wire;

#[cfg(test)]
pub(crate) use items::Former;
pub(crate) use items::{
    DOMAIN, Met, core, read_biometric, signing_keys, state as identity_state, write_biometric,
};
pub(crate) use state::{MAX_STATE, Pending};

use crate::{
    TrialContact,
    TrialError::{Rejected, Stale},
    TrialExchange, TrialIntentKind, TrialManagement,
    devices::Authorization,
    error::Result,
    identity::Card,
    journal::{Id, Journal, Pin, reading},
    name,
    session::Session,
    signer::local_time,
};
use flow::Local;
use pact_protocol::{CriticalText, pairing::Role};
use state::{Choice, Stage};
use std::fmt;

/// What the user selects before a pairing. The phones cannot find this out:
/// a peer can copy the identity value of another person.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialPairingChoice {
    /// The person is not in the contact list.
    NewContact,
    /// The person has a new phone. The selected contact ends.
    ReplaceContact {
        /// The contact that ends.
        relationship_id: Vec<u8>,
    },
    /// The same phone gets a new relationship.
    ChangeRelationship {
        /// The relationship that ends.
        relationship_id: Vec<u8>,
    },
}

/// The step of a pairing on this phone.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialPairingStage {
    /// Show the code of this phone, then scan the code of the other phone.
    Offer,
    /// Show the permissions and wait for the confirmation of the user.
    Review,
    /// Show the signed messages, then scan the answer of the other phone.
    Confirmation,
    /// The other phone is verified. The user must confirm one more time.
    Finish,
    /// The contact is stored. The initiator shows the last code.
    Complete,
}

/// One type of request that the pairing permits.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialPermission {
    /// The type of the request.
    pub kind: TrialIntentKind,
    /// Whether the peer can answer later.
    pub deferred: bool,
}

/// A pairing in person as the screen shows it. The `Debug` output has no name
/// and no packet.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialPairing {
    /// Whether this phone shows the first code.
    pub initiator: bool,
    /// The current step.
    pub stage: TrialPairingStage,
    /// The bytes of the code to show. Empty in a step without a code.
    pub packet: Vec<u8>,
    /// The name in the offer of the other phone.
    pub peer_name: Option<String>,
    /// Whether signatures cover this name. Before that, the screen must not
    /// show it as verified.
    pub peer_verified: bool,
    /// The name of the contact whose earlier relationship ends with this pairing.
    pub replaced_name: Option<String>,
    /// Whether the earlier phone of that contact is blocked at the end.
    pub blocks_replaced: bool,
    /// The permitted requests. Empty until this phone knows them.
    pub permissions: Vec<TrialPermission>,
    /// The number of system prompts of the next confirmation.
    pub prompts: u8,
    /// The stored contact in the last step.
    pub contact: Option<TrialContact>,
    /// What this pairing changes for the biometric key of the other phone,
    /// which the user must know before the confirmation.
    pub biometric_note: Option<TrialKeyNote>,
}

/// Candidate of ADR-038, for debug and trial builds only. The biometric key of
/// the other phone in a pairing (ADR-054).
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialKeyNote {
    /// A new contact reports a biometric key.
    Reported,
    /// A stored contact has a new biometric key.
    New,
    /// A stored contact reports no biometric key any more.
    Removed,
}

impl fmt::Debug for TrialPairing {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TrialPairing")
            .field("initiator", &self.initiator)
            .field("stage", &self.stage)
            .field("peer_verified", &self.peer_verified)
            .finish_non_exhaustive()
    }
}

impl TryFrom<TrialPairingChoice> for Choice {
    type Error = crate::TrialError;

    fn try_from(choice: TrialPairingChoice) -> Result<Self> {
        let id = |bytes: Vec<u8>| Id::try_from(bytes).map_err(|_| Rejected);
        Ok(match choice {
            TrialPairingChoice::NewContact => Self::New,
            TrialPairingChoice::ReplaceContact { relationship_id } => {
                Self::Replace(id(relationship_id)?)
            }
            TrialPairingChoice::ChangeRelationship { relationship_id } => {
                Self::Change(id(relationship_id)?)
            }
        })
    }
}

pub(crate) fn kind(intent: u64) -> Result<TrialIntentKind> {
    Ok(match intent {
        1 => TrialIntentKind::ContactCheck,
        2 => TrialIntentKind::ClaimConfirmation,
        3 => TrialIntentKind::ActionApproval,
        4 => TrialIntentKind::DeviceAdmission,
        5 => TrialIntentKind::DeviceRevocation,
        8 => TrialIntentKind::DetailsConfirmation,
        9 => TrialIntentKind::PaymentOpinion,
        _ => return Err(Rejected),
    })
}

impl Pending {
    /// What this pairing changes for the biometric key of the other phone,
    /// before the user confirms. A meeting with a new contact also completes a
    /// remote contact with the same card, and ends its stored key.
    fn key_note(&self, journal: &Journal, replaced: Option<&Pin>) -> Option<TrialKeyNote> {
        let (card, terms) = self.peer.as_ref()?;
        if self.stage == Stage::Done {
            return None;
        }
        let replaced = replaced.or_else(|| {
            journal
                .pins
                .iter()
                .find(|pin| pin.gives_way(&self.choice, &card.bytes))
        });
        let stored = replaced.and_then(|pin| pin.biometric.peer.as_ref());
        match (stored, terms.biometric.as_ref()) {
            (Some(old), Some(new)) if old == new => None,
            (_, Some(_)) if replaced.is_some() => Some(TrialKeyNote::New),
            (_, Some(_)) => Some(TrialKeyNote::Reported),
            (Some(_), None) => Some(TrialKeyNote::Removed),
            (None, None) => None,
        }
    }

    fn view(&self, journal: &Journal, prompts: u8) -> Result<TrialPairing> {
        let stage = match self.stage {
            Stage::Items => TrialPairingStage::Offer,
            Stage::Review => TrialPairingStage::Review,
            Stage::Messages => TrialPairingStage::Confirmation,
            Stage::Acknowledge => TrialPairingStage::Finish,
            Stage::Done => TrialPairingStage::Complete,
        };
        let peer = self.peer.as_ref().map(|(card, _)| card);
        let initiator = self.role == Role::Initiator;
        let pin = |id: &Id| journal.pins.iter().find(|pin| pin.id == *id);
        let replaced = match (&self.choice, self.stage) {
            (Choice::Change(_), Stage::Done) => self.relationship.map(|id| *id.as_bytes()),
            (choice, _) => choice.contact().copied(),
        };
        let replaced = replaced.as_ref().and_then(pin);
        let biometric_note = self.key_note(journal, replaced);
        let mut permissions = Vec::new();
        if let Some(policy) = self.policy.as_ref().filter(|_| peer.is_some()) {
            for intent in policy.intents() {
                permissions.push(TrialPermission {
                    kind: kind(*intent)?,
                    deferred: policy.permits(*intent, true),
                });
            }
        }
        Ok(TrialPairing {
            initiator,
            stage,
            packet: self.output.clone(),
            peer_name: peer.map(|card| card.name.as_str().to_owned()),
            peer_verified: match self.stage {
                Stage::Items => false,
                Stage::Review | Stage::Messages => !initiator,
                Stage::Acknowledge | Stage::Done => true,
            },
            replaced_name: replaced.map(|pin| pin.label(journal)).transpose()?,
            blocks_replaced: matches!(self.choice, Choice::Replace(_)),
            permissions,
            prompts: self.signatures().saturating_mul(prompts),
            contact: match (self.stage, self.relationship.as_ref()) {
                (Stage::Done, Some(id)) => pin(id.as_bytes())
                    .map(|pin| pin.contact(journal))
                    .transpose()?,
                _ => None,
            },
            biometric_note,
        })
    }
}

impl Pin {
    fn label(&self, journal: &Journal) -> Result<String> {
        match journal.aliases.get(&self.id) {
            Some(alias) => Ok(alias.clone()),
            None => Ok(Card::read(&self.peer)?.name.as_str().to_owned()),
        }
    }
}

impl Journal {
    /// Drops a pairing that concerns a contact that ends.
    pub(crate) fn forget_meeting(&mut self, id: &[u8]) {
        if self.meeting.as_ref().is_some_and(|m| m.concerns(id)) {
            self.meeting = None;
        }
    }
}

impl Session {
    fn check_new_pairing(&mut self, e: &TrialExchange, name: &CriticalText) -> Result<()> {
        if e.store.is_none() {
            return Err(crate::TrialError::Unavailable);
        }
        if self.journal.meeting.is_some() {
            return Err(Stale);
        }
        self.deselect();
        self.pairing.offer(e, name, &mut self.journal.profile)?;
        self.deselect();
        Ok(())
    }

    /// Keeps the step. A new contact goes into the same commit.
    fn keep(
        &mut self,
        e: &TrialExchange,
        pending: Pending,
        completed: Option<Pin>,
    ) -> Result<TrialPairing> {
        if let Some(id) = pending.relationship {
            self.journal.used.insert(*id.as_bytes());
        }
        let mut route = None;
        if let Some(pin) = completed {
            let id = pin.id;
            let now = reading(local_time(e)?)?;
            self.journal.store_met(pin, &pending.choice, now)?;
            self.deselect();
            if !self.journal.active(&id)?.rotation.blocked() {
                route = Some(id);
            }
        }
        let view = pending.view(&self.journal, e.prompts.get())?;
        if pending.unfinished() || !view.packet.is_empty() {
            self.journal.meeting = Some(pending);
        }
        if let Some(id) = route {
            self.restore(e, &id)?;
        }
        Ok(view)
    }
}

fn checked_name(device_name: &str) -> Result<CriticalText> {
    name::normalize(device_name)
        .and_then(|text| CriticalText::new(text).ok())
        .ok_or(Rejected)
}

#[uniffi::export]
impl TrialExchange {
    /// Starts a pairing in person and returns the first code. The other phone
    /// must scan it directly from this screen.
    ///
    /// # Errors
    ///
    /// `Rejected` for a name without a valid normal form: this error does not
    /// close the exchange. `Stale` while another pairing is not closed, or
    /// for a contact that is not active. `Rejected` for a linked device.
    /// `Unavailable` when the contact list or the list of used relationships
    /// is full.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn start_pairing(
        &self,
        device_name: String,
        choice: TrialPairingChoice,
    ) -> Result<TrialPairing> {
        self.check()?;
        let name = checked_name(&device_name)?;
        self.run(move |s| {
            s.check_new_pairing(self, &name)?;
            let biometric = self.own_biometric()?;
            let pending = Pending::start(&Local::new(&s.journal)?, choice.try_into()?, biometric)?;
            s.keep(self, pending, None)
        })
    }

    /// Reads the first code of the other phone and returns the answer to it.
    ///
    /// # Errors
    ///
    /// The errors of `start_pairing`. `Rejected` for a code that does not
    /// follow the registry, or that conflicts with a stored contact.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn join_pairing(
        &self,
        device_name: String,
        choice: TrialPairingChoice,
        packet: Vec<u8>,
    ) -> Result<TrialPairing> {
        self.check()?;
        let name = checked_name(&device_name)?;
        self.run(move |s| {
            s.check_new_pairing(self, &name)?;
            let biometric = self.own_biometric()?;
            let local = Local::new(&s.journal)?;
            let pending = Pending::join(&local, choice.try_into()?, biometric, &packet)?;
            s.keep(self, pending, None)
        })
    }

    /// Returns the saved pairing with the exact bytes of its last code.
    ///
    /// # Errors
    ///
    /// Fails on lock or stale storage.
    pub fn current_pairing(&self) -> Result<Option<TrialPairing>> {
        self.run(|s| {
            let prompts = self.prompts.get();
            let saved = s.journal.meeting.as_ref();
            saved.map(|p| p.view(&s.journal, prompts)).transpose()
        })
    }

    /// Verifies the next code of the other phone. The same code again changes
    /// nothing. The responder stores the contact with the last code.
    ///
    /// # Errors
    ///
    /// `Rejected` for a code that does not verify, or for a relationship that
    /// this phone made or accepted before. The saved pairing stays as it was.
    /// `Stale` when this step expects no code. `Unavailable` when the list of
    /// used relationships is full.
    pub fn receive_pairing(&self, packet: Vec<u8>) -> Result<TrialPairing> {
        self.run(move |s| {
            let mut pending = s.journal.meeting.take().ok_or(Stale)?;
            let completed = pending.receive(&Local::new(&s.journal)?, &packet)?;
            s.keep(self, pending, completed)
        })
    }

    /// Signs the messages of this phone after the user confirmed the shown
    /// step. The initiator stores the contact with its last signature.
    ///
    /// # Errors
    ///
    /// `Stale` in a step without a confirmation. Fails on a refused prompt, a
    /// wrong key, a lock or a failed commit.
    pub fn confirm_pairing(&self, signer: Box<dyn TrialManagement>) -> Result<TrialPairing> {
        self.run(move |s| {
            let mut pending = s.journal.meeting.take().ok_or(Stale)?;
            let mut auth = Authorization::new(self, signer.as_ref(), &s.journal.original)?;
            let completed = pending.sign(&Local::new(&s.journal)?, &mut auth)?;
            s.keep(self, pending, completed)
        })
    }

    /// Ends the saved pairing. An unfinished pairing changes no contact. A
    /// stored contact stays.
    ///
    /// # Errors
    ///
    /// Fails if the change cannot be committed.
    pub fn close_pairing(&self) -> Result<()> {
        self.run(|s| {
            s.journal.meeting = None;
            Ok(())
        })
    }
}
