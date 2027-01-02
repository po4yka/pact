// SPDX-License-Identifier: MPL-2.0

//! One receive generation for all application routes. Pairing still uses
//! the original card. A new contact must confirm the current receive key
//! before the journal allows an application message on that relationship.

use super::{
    Journal, Phase, Pin, Reader, Rejected, Result, Secret, Stale, TrialExchange, TrialStatus,
    Writer, Zeroizing, capsule, clear_outbox, digest, local_time, pin_mut, reading,
};
use crate::deferred::clock_moved;
use pact_trust::Reading;

/// Device-wide receive key progress. Each relationship has its own
/// references and signed confirmation, including after a restart.
#[derive(uniffi::Record)]
pub struct TrialDeviceRotation {
    /// Device generation. One is the original pairing profile.
    pub generation: u64,
    /// Relationships that still need an offer or a local proof.
    pub pending: Vec<Vec<u8>>,
    /// True while the previous receive generation has a live grace period.
    pub overlap: bool,
}

#[derive(Default)]
pub(crate) struct DeviceKeys {
    pub(super) generation: u64,
    pub(super) seed: Secret,
    pub(super) overlap: Option<Cutover>,
}

pub(super) struct Cutover {
    pub(super) boot: [u8; 32],
    pub(super) start: u64,
    pub(super) last: u64,
}

impl DeviceKeys {
    pub(crate) fn is_empty(&self) -> bool {
        self.generation == 0
    }

    pub(crate) fn clock_growth(&self) -> Result<usize> {
        let Some(cut) = &self.overlap else {
            return Ok(0);
        };
        let mut start = Writer::default();
        let mut last = Writer::default();
        start.uint(cut.start)?;
        last.uint(cut.last)?;
        Ok(last.byte_count().saturating_sub(start.byte_count()))
    }

    pub(crate) fn encode(&self) -> Result<Secret> {
        if self.is_empty() {
            return Ok(Secret::default());
        }
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        w.array(3)?;
        w.uint(self.generation)?;
        w.bytes(&self.seed)?;
        if let Some(cut) = &self.overlap {
            w.array(3)?;
            w.bytes(&cut.boot)?;
            w.uint(cut.start)?;
            w.uint(cut.last)?;
        } else {
            w.array(0)?;
        }
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn decode(bytes: &[u8]) -> Result<Self> {
        if bytes.is_empty() {
            return Ok(Self::default());
        }
        let mut r = Reader::new(bytes);
        r.array(3)?;
        let generation = r.uint()?;
        if generation < 2 {
            return Err(Rejected);
        }
        let seed = Zeroizing::new(r.fixed::<32>()?.to_vec());
        let overlap = match r.array_in(0..=3)? {
            0 => None,
            3 => {
                let cut = Cutover {
                    boot: r.fixed()?,
                    start: r.uint()?,
                    last: r.uint()?,
                };
                if cut.last < cut.start {
                    return Err(Rejected);
                }
                Some(cut)
            }
            _ => return Err(Rejected),
        };
        r.finish()?;
        Ok(Self {
            generation,
            seed,
            overlap,
        })
    }
}

impl Journal {
    #[cfg(test)]
    pub(crate) fn leave_one_route_slot(&mut self, id: &[u8]) -> Result<()> {
        let used = &mut pin_mut(self, id)?.rotation.used;
        for i in used.len()..super::MAX_HASHES - 3 {
            used.insert(digest(&i.to_be_bytes()));
        }
        Ok(())
    }

    pub(crate) fn prepare_new_route(&self, pin: &mut Pin) -> Result<()> {
        if !self.device_keys.is_empty() {
            if pin.rotation.local.is_some() {
                return Err(Rejected);
            }
            pin.rotation.pending = true;
        }
        Ok(())
    }

    fn device_progress(&self) -> TrialDeviceRotation {
        TrialDeviceRotation {
            generation: self.device_keys.generation.max(1),
            pending: self
                .pins
                .iter()
                .filter(|p| !p.revoked && p.rotation.pending)
                .map(|p| p.id.to_vec())
                .collect(),
            overlap: self.device_keys.overlap.is_some()
                && self
                    .pins
                    .iter()
                    .any(|pin| pin.rotation.retain || pin.rotation.retired.is_some()),
        }
    }
}

impl Journal {
    fn check_device_routes(&self) -> Result<()> {
        let keys = &self.device_keys;
        for pin in self.pins.iter().filter(|pin| !pin.revoked) {
            let route = &pin.rotation;
            if keys.is_empty() {
                if route.pending {
                    return Err(Rejected);
                }
                continue;
            }
            if route.retain && keys.overlap.is_none() {
                return Err(Rejected);
            }
            if let Some(old) = &route.retired {
                let cut = keys.overlap.as_ref().ok_or(Rejected)?;
                if old.boot != cut.boot || old.start != cut.start {
                    return Err(Rejected);
                }
            }
            let proposed = match &route.phase {
                Phase::Offer(key, _) if route.pending => Some(key),
                Phase::Offer(..) => return Err(Rejected),
                _ if route.pending => None,
                _ => Some(route.local.as_ref().ok_or(Rejected)?),
            };
            if let Some(key) = proposed
                && (key.generation != keys.generation || key.material != keys.seed)
            {
                return Err(Rejected);
            }
        }
        Ok(())
    }

    /// Keep only a public predecessor after the overlap. It binds an
    /// offline peer's next offer without restoring decryption authority.
    pub(super) fn tick_device(&mut self, now: Reading) -> Result<()> {
        self.check_device_routes()?;
        let Some(cut) = &mut self.device_keys.overlap else {
            return Ok(());
        };
        if cut.boot == now.boot
            && cut.last <= now.elapsed
            && now
                .elapsed
                .checked_sub(cut.start)
                .is_some_and(|age| age < 86_400_000)
        {
            if clock_moved(cut.last, now.elapsed) {
                cut.last = now.elapsed;
            }
            return Ok(());
        }
        self.device_keys.overlap = None;
        let mut expired = Vec::new();
        for pin in &mut self.pins {
            let state = &mut pin.rotation;
            if state.retain {
                state.drop_predecessor()?;
                if pin.live.as_ref().is_some_and(|l| l.status.open()) {
                    expired.push(pin.id);
                }
            }
        }
        for id in expired {
            self.finish(&id, TrialStatus::Expired, None)?;
        }
        Ok(())
    }

    fn next_generation(&self) -> Result<u64> {
        let mut generation = self.device_keys.generation.max(1);
        for pin in &self.pins {
            if let Some(key) = &pin.rotation.local {
                generation = generation.max(key.generation);
            }
            if let Phase::Offer(key, _) = &pin.rotation.phase {
                generation = generation.max(key.generation);
            }
        }
        generation.checked_add(1).ok_or(Stale)
    }

    fn stage_route(&mut self, id: &[u8], planned: bool) -> Result<()> {
        let pin = self.active(id)?;
        let state = &pin.rotation;
        let previous = state.retired.as_ref().is_some_and(|old| {
            pin.live
                .as_ref()
                .is_some_and(|live| old.live_hash == digest(&live.content))
        });
        let retain = planned && !state.pending;
        if !retain || previous || !pin.live.as_ref().is_some_and(|l| l.status.open()) {
            clear_outbox(self, id)?;
        }
        self.introductions.invalidate(id);
        let state = &mut pin_mut(self, id)?.rotation;
        state.retired = None;
        if matches!(state.phase, Phase::Offer(..)) {
            if state.previous_proof.is_empty() {
                state.phase = Phase::Idle;
                state.input.clear();
                state.packet.clear();
            } else {
                state.phase = Phase::Proof;
                state.packet = std::mem::take(&mut state.previous_proof);
            }
        }
        state.pending = true;
        state.retain = retain;
        if !retain {
            state.drop_predecessor()?;
        }
        Ok(())
    }

    /// Closes all legacy per-contact keys at conversion to keep at most one retiring key.
    /// Before a planned change each peer must finish sending its proof to the current key.
    fn stage_device(&mut self, emergency: bool, now: Reading) -> Result<TrialDeviceRotation> {
        let ids: Vec<_> = self
            .pins
            .iter()
            .filter(|p| !p.revoked)
            .map(|p| p.id)
            .collect();
        if ids.is_empty()
            || !emergency
                && self
                    .pins
                    .iter()
                    .any(|p| !p.revoked && !p.rotation.can_stage_device())
        {
            return Err(Stale);
        }
        let planned = !emergency
            && (!self.device_keys.is_empty()
                || self.pins.iter().all(|pin| pin.rotation.local.is_none()));
        let generation = self.next_generation()?;
        for id in ids {
            self.stage_route(&id, planned)?;
        }
        self.device_keys = DeviceKeys {
            generation,
            seed: Zeroizing::new(capsule::generate()?.to_vec()),
            overlap: self
                .pins
                .iter()
                .any(|pin| pin.rotation.retain)
                .then_some(Cutover {
                    boot: now.boot,
                    start: now.elapsed,
                    last: now.elapsed,
                }),
        };
        Ok(self.device_progress())
    }
}

impl super::State {
    fn can_stage_device(&self) -> bool {
        !self.awaiting_peer_proof() && self.has_route_capacity(1)
    }

    fn awaiting_peer_proof(&self) -> bool {
        matches!(self.phase, Phase::Suspended(_) | Phase::Challenge(..))
    }

    #[cfg(test)]
    pub(crate) fn local_hashes(&self) -> Result<[[u8; 64]; 3]> {
        self.local.as_ref().ok_or(Stale)?.hashes()
    }

    /// Discard a challenge if the peer can no longer send a readable proof.
    /// An offer can arrive after staging and before the end of the overlap.
    fn drop_predecessor(&mut self) -> Result<()> {
        use hpke::Serializable;
        if let Some(key) = &mut self.local {
            key.material = Zeroizing::new(key.public()?.to_bytes().to_vec());
            if self.awaiting_peer_proof() {
                self.phase = Phase::Idle;
                self.input.clear();
                self.packet.clear();
            }
        }
        self.retain = false;
        Ok(())
    }
}

#[uniffi::export]
impl TrialExchange {
    /// List the contacts waiting for the current device key.
    ///
    /// # Errors
    /// Rejects a locked or stale journal.
    pub fn device_rotation(&self) -> Result<TrialDeviceRotation> {
        self.run(|s| Ok(s.journal.device_progress()))
    }

    /// Stage one key across all contacts. Each contact needs a separate
    /// signed offer and proof. Emergency mode closes previous routes now.
    ///
    /// # Errors
    /// Fails without a paired contact or if the store cannot commit.
    /// A planned change also requires completed incoming key exchanges and
    /// space in each contact's route history.
    pub fn start_device_rotation(&self, emergency: bool) -> Result<TrialDeviceRotation> {
        self.run(|s| {
            let progress = s
                .journal
                .stage_device(emergency, reading(local_time(self)?)?)?;
            s.deselect();
            Ok(progress)
        })
    }
}
