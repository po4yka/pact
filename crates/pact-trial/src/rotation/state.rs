// SPDX-License-Identifier: MPL-2.0

use super::{
    Key, Phase, Reader, Rejected, Result, Retired, Secret, State, TrialRotation,
    TrialRotationPhase, Writer, Zeroizing, capsule, digest,
};
use crate::identity::Enrollment;
use hpke::{Deserializable, Serializable};
use pact_trust::Reading;
use pact_types::RoutingReference;

impl Key {
    pub(crate) fn public(&self) -> Result<capsule::Public> {
        match self.material.len() {
            32 => Ok(capsule::derive(self.seed()?).1),
            1216 => capsule::Public::from_bytes(&self.material).map_err(|_| Rejected),
            _ => Err(Rejected),
        }
    }

    fn seed(&self) -> Result<&[u8; 32]> {
        self.material.as_slice().try_into().map_err(|_| Rejected)
    }

    pub(crate) fn private(&self) -> Result<capsule::Private> {
        Ok(capsule::derive(self.seed()?).0)
    }

    pub(super) fn hashes(&self) -> Result<[[u8; 64]; 3]> {
        Ok([
            digest(&self.public()?.to_bytes()),
            digest(self.request.as_bytes()),
            digest(self.response.as_bytes()),
        ])
    }

    fn write(key: Option<&Self>, w: &mut Writer) -> Result<()> {
        if let Some(key) = key {
            w.array(4)?;
            w.uint(key.generation)?;
            w.bytes(&key.material)?;
            w.bytes(key.request.as_bytes())?;
            w.bytes(key.response.as_bytes())?;
        } else {
            w.array(0)?;
        }
        Ok(())
    }

    fn read(r: &mut Reader<'_>, local: bool) -> Result<Option<Self>> {
        match r.array_in(0..=4)? {
            0 => return Ok(None),
            4 => (),
            _ => return Err(Rejected),
        }
        let generation = r.uint()?;
        let material = Zeroizing::new(r.bytes(1216)?.to_vec());
        let request = RoutingReference::from_bytes(r.fixed()?);
        let response = RoutingReference::from_bytes(r.fixed()?);
        if generation <= 1 || material.len() != if local { 32 } else { 1216 } || request == response
        {
            return Err(Rejected);
        }
        Ok(Some(Self {
            generation,
            material,
            request,
            response,
        }))
    }
}

impl Retired {
    pub(super) fn permits(&self, now: Reading) -> bool {
        self.boot == now.boot
            && self.last <= now.elapsed
            && now
                .elapsed
                .checked_sub(self.start)
                .is_some_and(|age| age < 86_400_000)
    }

    fn write(key: Option<&Self>, w: &mut Writer) -> Result<()> {
        if let Some(old) = key {
            w.array(5)?;
            w.bytes(&old.live_hash)?;
            w.bytes(&old.boot)?;
            w.uint(old.start)?;
            w.uint(old.last)?;
            Key::write(old.key.as_ref(), w)?;
        } else {
            w.array(0)?;
        }
        Ok(())
    }

    fn read(r: &mut Reader<'_>, local: Option<&Key>) -> Result<Option<Self>> {
        match r.array_in(0..=5)? {
            0 => return Ok(None),
            5 => (),
            _ => return Err(Rejected),
        }
        let old = Self {
            live_hash: r.bytes(64)?.to_vec(),
            boot: r.fixed()?,
            start: r.uint()?,
            last: r.uint()?,
            key: Key::read(r, true)?,
        };
        if old.last < old.start
            || old.key.as_ref().map_or(1, |k| k.generation).checked_add(1)
                != Some(local.ok_or(Rejected)?.generation)
        {
            return Err(Rejected);
        }
        Ok(Some(old))
    }
}

impl State {
    pub(crate) fn is_empty(&self) -> bool {
        matches!(self.phase, Phase::Idle)
    }

    pub(crate) fn retired_clock(&self) -> Option<(u64, u64)> {
        self.retired.as_ref().map(|old| (old.start, old.last))
    }

    pub(crate) fn conflicts(&self, enrollment: &Enrollment) -> Result<bool> {
        let references = [
            digest(enrollment.route.as_bytes()),
            digest(enrollment.response.as_bytes()),
        ];
        if references.iter().any(|r| self.used.contains(r)) {
            return Ok(true);
        }
        if let Phase::Offer(key, _) | Phase::Challenge(key, _) = &self.phase {
            return Ok(key.hashes()?.iter().any(|h| references.contains(h)));
        }
        Ok(false)
    }

    pub(super) fn retry(&self) -> TrialRotation {
        if self.previous_proof.is_empty() {
            return self.display();
        }
        TrialRotation {
            phase: TrialRotationPhase::Proof,
            packet: self.previous_proof.clone(),
        }
    }

    pub(crate) fn blocked(&self) -> bool {
        matches!(
            self.phase,
            Phase::Offer(..) | Phase::Suspended | Phase::Challenge(..)
        )
    }

    pub(super) fn display(&self) -> TrialRotation {
        let phase = match self.phase {
            Phase::Idle => TrialRotationPhase::Idle,
            Phase::Offer(..) => TrialRotationPhase::Offer,
            Phase::Suspended | Phase::Challenge(..) => TrialRotationPhase::Challenge,
            Phase::Proof => TrialRotationPhase::Proof,
            Phase::Complete => TrialRotationPhase::Complete,
        };
        TrialRotation {
            phase,
            packet: self.packet.clone(),
        }
    }

    pub(crate) fn encode(&self) -> Result<Secret> {
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        w.array(8)?;
        Key::write(self.local.as_ref(), &mut w)?;
        Key::write(self.peer.as_ref(), &mut w)?;
        Retired::write(self.retired.as_ref(), &mut w)?;
        w.array(u64::try_from(self.used.len()).map_err(|_| Rejected)?)?;
        for hash in &self.used {
            w.bytes(hash)?;
        }
        w.bytes(&self.input)?;
        w.bytes(&self.packet)?;
        w.bytes(&self.previous_proof)?;
        match &self.phase {
            Phase::Offer(key, hash) => {
                w.array(3)?;
                w.uint(1)?;
                Key::write(Some(key), &mut w)?;
                w.bytes(hash)?;
            }
            Phase::Challenge(key, expected) => {
                w.array(3)?;
                w.uint(2)?;
                Key::write(Some(key), &mut w)?;
                w.bytes(expected)?;
            }
            phase => {
                w.array(1)?;
                w.uint(match phase {
                    Phase::Idle => 0,
                    Phase::Suspended => 3,
                    Phase::Proof => 4,
                    Phase::Complete => 5,
                    _ => return Err(Rejected),
                })?;
            }
        }
        if self.used.len() > super::MAX_HASHES || w.byte_count() > 65536 {
            return Err(Rejected);
        }
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn decode(bytes: &[u8]) -> Result<Self> {
        let mut r = Reader::new(bytes);
        r.array(8)?;
        let local = Key::read(&mut r, true)?;
        let peer = Key::read(&mut r, false)?;
        let retired = Retired::read(&mut r, local.as_ref())?;
        let mut used = std::collections::BTreeSet::new();
        for _ in 0..r.array_in(0..=u64::try_from(super::MAX_HASHES).map_err(|_| Rejected)?)? {
            if !used.insert(r.fixed()?) {
                return Err(Rejected);
            }
        }
        let input = r.bytes(64)?.to_vec();
        let packet = r.bytes(10_240)?.to_vec();
        let previous_proof = r.bytes(10_240)?.to_vec();
        let phase = match (r.array_up_to(3)?, r.uint()?) {
            (1, 0) => Phase::Idle,
            (3, 1) => Phase::Offer(Key::read(&mut r, true)?.ok_or(Rejected)?, r.fixed()?),
            (3, 2) => Phase::Challenge(
                Key::read(&mut r, false)?.ok_or(Rejected)?,
                Zeroizing::new(r.bytes(1024)?.to_vec()),
            ),
            (1, 3) => Phase::Suspended,
            (1, 4) => Phase::Proof,
            (1, 5) => Phase::Complete,
            _ => return Err(Rejected),
        };
        r.finish()?;
        if packet.is_empty() != matches!(phase, Phase::Idle | Phase::Suspended | Phase::Complete)
            || input.len()
                != if matches!(phase, Phase::Idle | Phase::Offer(..)) && previous_proof.is_empty() {
                    0
                } else {
                    64
                }
            || !previous_proof.is_empty() && !matches!(phase, Phase::Offer(..))
            || matches!(phase, Phase::Idle)
                && (local.is_some() || peer.is_some() || !used.is_empty())
        {
            return Err(Rejected);
        }
        Ok(Self {
            local,
            peer,
            retired,
            used,
            phase,
            input,
            packet,
            previous_proof,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn overlap_checks_exact_monotonic_boundaries_and_the_same_boot() {
        let old = Retired {
            key: None,
            boot: [1; 32],
            start: 500,
            last: 700,
            live_hash: Vec::new(),
        };
        let permits = |elapsed, boot| {
            old.permits(Reading {
                utc: 0,
                elapsed,
                boot: [boot; 32],
            })
        };
        assert!(!permits(699, 1));
        assert!(permits(700, 1));
        assert!(!permits(700, 2));
        assert!(permits(86_400_499, 1));
        assert!(!permits(86_400_500, 1));
        assert!(!permits(86_400_501, 1));
    }
}
