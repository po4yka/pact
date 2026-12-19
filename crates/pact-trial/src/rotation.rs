// SPDX-License-Identifier: MPL-2.0

//! A recipient-key change for one confirmed relationship. The device card
//! stays the anchor for independent links, revocation and new introductions.

mod message;
mod receive;
mod state;
mod update;

const MAX_HASHES: usize = 600;

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, TrialManagement, TrialStatus, capsule,
    devices::Authorization,
    error::Result,
    journal::{Journal, Pin, Secret, reading},
    pair::Pair,
    pairing::Pairing,
    signer::local_time,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_types::{Direction, RoutingReference};
use zeroize::Zeroizing;

/// The local step of the selected relationship's recipient-key change.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialRotationPhase {
    /// No earlier change.
    Idle,
    /// Deliver the offer and wait for the peer's challenge.
    Offer,
    /// Deliver the challenge and wait for proof of possession.
    Challenge,
    /// The new local key is active. Deliver the proof to the peer.
    Proof,
    /// The peer's replacement key is confirmed.
    Complete,
}

/// Only the saved encrypted packet can be shared with the selected device.
#[derive(uniffi::Record)]
pub struct TrialRotation {
    /// The step that the user can resume.
    pub phase: TrialRotationPhase,
    /// Empty if no file is ready. A suspended challenge requires the same offer again.
    pub packet: Vec<u8>,
}

pub(crate) struct Key {
    pub(crate) generation: u64,
    material: Secret,
    pub(crate) request: RoutingReference,
    pub(crate) response: RoutingReference,
}

struct Retired {
    key: Option<Key>,
    boot: [u8; 32],
    start: u64,
    last: u64,
    live_hash: Vec<u8>,
}

#[derive(Default)]
enum Phase {
    #[default]
    Idle,
    Offer(Key, [u8; 64]),
    Suspended,
    Challenge(Key, Secret),
    Proof,
    Complete,
}

#[derive(Default)]
pub(crate) struct State {
    local: Option<Key>,
    peer: Option<Key>,
    retired: Option<Retired>,
    used: std::collections::BTreeSet<[u8; 64]>,
    phase: Phase,
    input: Vec<u8>,
    packet: Vec<u8>,
    previous_proof: Vec<u8>,
}

impl State {
    /// The first outgoing offer has not changed either route. A retry must preserve that offer.
    pub(crate) fn original_routes(&self) -> bool {
        self.local.is_none()
            && self.peer.is_none()
            && matches!(self.phase, Phase::Idle | Phase::Offer(..))
    }
}

impl Pairing {
    pub(crate) fn apply_rotation(&mut self, pin: &Pin, previous: bool) -> Result<()> {
        let state = &pin.rotation;
        let local = if previous {
            &state.retired.as_ref().ok_or(Stale)?.key
        } else {
            &state.local
        };
        if let Some(key) = local {
            self.replace_key(true, key)?;
        }
        if let Some(key) = &state.peer {
            self.replace_key(false, key)?;
        }
        Ok(())
    }

    fn for_update(e: &TrialExchange, journal: &Journal, id: &[u8], previous: bool) -> Result<Self> {
        let pin = journal.active(id)?;
        let mut p = Self::default();
        p.attach(
            journal.profile.as_ref().ok_or(Stale)?,
            &e.callback(|n| n.keys())?,
            &e.callback(|n| n.management_keys())?,
        )?;
        p.load_pin(pin)?;
        p.apply_rotation(pin, previous)?;
        Ok(p)
    }
}

fn pin_mut<'a>(journal: &'a mut Journal, id: &[u8]) -> Result<&'a mut Pin> {
    journal
        .pins
        .iter_mut()
        .find(|p| !p.revoked && p.id == id)
        .ok_or(Stale)
}

fn clear_outbox(journal: &mut Journal, id: &[u8]) -> Result<()> {
    if journal
        .active(id)?
        .live
        .as_ref()
        .is_some_and(|l| l.status.open())
    {
        journal.finish(id, TrialStatus::Cancelled, None)?;
    } else {
        pin_mut(journal, id)?.live = None;
    }
    Ok(())
}

impl TrialExchange {
    fn suspend(&self, journal: &mut Journal, id: &[u8], packet: &[u8]) -> Result<()> {
        let pairing = Pairing::for_update(self, journal, id, false)?;
        let state = &journal.active(id)?.rotation;
        if state.input == digest(packet) || matches!(state.phase, Phase::Challenge(..)) {
            return Ok(());
        }
        if matches!(state.phase, Phase::Suspended) || state.used.len() >= MAX_HASHES {
            return Err(Stale);
        }
        if matches!(state.phase, Phase::Offer(..)) {
            let pair = pairing.ready()?;
            let header = pact_codec::Capsule::read(packet)?;
            if header.binding != pair.route(Direction::Request, false).capsule {
                return Ok(());
            }
            if pair.local.endpoint.device.as_bytes() < pair.peer.endpoint.device.as_bytes() {
                return Err(Stale);
            }
        }
        update::proposal(pairing, packet, journal)?;
        clear_outbox(journal, id)?;
        journal.introductions.invalidate(id);
        let state = &mut pin_mut(journal, id)?.rotation;
        state.previous_proof.clear();
        state.phase = Phase::Suspended;
        state.input = digest(packet).to_vec();
        state.packet.clear();
        Ok(())
    }

    fn advance(
        &self,
        journal: &mut Journal,
        id: &[u8],
        packet: &[u8],
        signer: &dyn TrialManagement,
    ) -> Result<TrialRotation> {
        let pairing = Pairing::for_update(self, journal, id, false)?;
        let state = &journal.active(id)?.rotation;
        if state.input == digest(packet) && !matches!(state.phase, Phase::Suspended) {
            return Ok(state.retry());
        }
        let mut auth = Authorization::new(self, signer, &journal.original)?;
        let next = match &state.phase {
            Phase::Suspended if state.input == digest(packet) => {
                let (key, hash) = update::proposal(pairing, packet, journal)?;
                let pairing = Pairing::for_update(self, journal, id, false)?;
                update::challenge(&pairing, key, &hash, &mut auth)?
            }
            Phase::Offer(key, hash) => {
                let proof = update::prove(&pairing, key, hash, packet, &mut auth)?;
                update::activate_local(journal, id, reading(local_time(self)?)?)?;
                (Phase::Proof, proof)
            }
            Phase::Challenge(_, expected) => {
                update::accept(pairing, packet, expected)?;
                let state = &mut pin_mut(journal, id)?.rotation;
                let Phase::Challenge(key, _) = std::mem::take(&mut state.phase) else {
                    return Err(Stale);
                };
                state.used.extend(key.hashes()?);
                state.peer = Some(key);
                (Phase::Complete, Vec::new())
            }
            _ => return Err(Stale),
        };
        let state = &mut pin_mut(journal, id)?.rotation;
        state.previous_proof.clear();
        (state.phase, state.packet) = next;
        state.input = digest(packet).to_vec();
        Ok(state.display())
    }
}

#[uniffi::export]
impl TrialExchange {
    /// Read the saved rotation step and its exact file without another signature.
    ///
    /// # Errors
    /// Fails if the journal or contact is unavailable.
    pub fn current_rotation(&self, relationship_id: Vec<u8>) -> Result<TrialRotation> {
        self.run(move |s| Ok(s.journal.active(&relationship_id)?.rotation.display()))
    }

    /// Reserve a new recipient key and both references for a paired device.
    ///
    /// # Errors
    /// Rejects another unfinished change or a failed signature or commit.
    pub fn start_rotation(
        &self,
        relationship_id: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<TrialRotation> {
        self.run(move |s| {
            let journal = &mut s.journal;
            let id = &relationship_id;
            let pairing = Pairing::for_update(self, journal, id, false)?;
            if journal.active(id)?.rotation.blocked()
                || journal.active(id)?.rotation.used.len() >= MAX_HASHES
            {
                return Err(Stale);
            }
            let mut auth = Authorization::new(self, signer.as_ref(), &journal.original)?;
            let (phase, packet) = update::offer(&pairing, journal, &mut auth)?;
            journal.introductions.invalidate(id);
            let state = &mut pin_mut(journal, id)?.rotation;
            if matches!(state.phase, Phase::Proof) {
                state.previous_proof = std::mem::take(&mut state.packet);
            } else {
                state.input.clear();
            }
            state.phase = phase;
            state.packet = packet;
            let output = state.display();
            s.deselect();
            Ok(output)
        })
    }

    /// Verify the selected peer's file. Suspend the old destination before
    /// asking the native signer for the challenge. Retry with the same file.
    ///
    /// # Errors
    /// Rejects stale, malformed or misaddressed messages and storage failures.
    pub fn advance_rotation(
        &self,
        relationship_id: Vec<u8>,
        packet: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<TrialRotation> {
        if packet.is_empty() || packet.len() > 10_240 {
            return Err(Rejected);
        }
        self.run(|s| {
            self.suspend(&mut s.journal, &relationship_id, &packet)?;
            s.deselect();
            Ok(())
        })?;
        self.run(move |s| self.advance(&mut s.journal, &relationship_id, &packet, signer.as_ref()))
    }
}
