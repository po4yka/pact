// SPDX-License-Identifier: MPL-2.0

use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, PolicyHash, RelationshipId, TrustStateHash,
};
use zeroize::Zeroizing;

type Result<T> = std::result::Result<T, ErrorCategory>;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;

/// The preceding policy pinned in a four-device Stage B trial.
#[derive(Clone, Copy, PartialEq, Eq)]
pub struct TrialPolicy {
    /// Hash of the compared trial and its threshold.
    pub policy: PolicyHash,
    /// All zero bytes for identity scope.
    pub relationship: RelationshipId,
    /// Collector and Voter, in that order. Both have management rights.
    pub devices: [(DeviceId, KeyBundleHash); 2],
}

impl TrialPolicy {
    fn read_state(r: &mut Reader<'_>) -> Result<Self> {
        r.array(4)?;
        let version = r.uint()?;
        let policy = PolicyHash::from_bytes(r.fixed()?);
        let relationship = RelationshipId::from_bytes(r.fixed()?);
        r.array(2)?;
        let mut device = |approval| -> Result<_> {
            r.array(4)?;
            let pair = (
                DeviceId::from_bytes(r.fixed()?),
                KeyBundleHash::from_bytes(r.fixed()?),
            );
            r.require(1)?;
            r.require(approval)?;
            Ok(pair)
        };
        let devices = [device(1)?, device(u64::from(version == 1))?];
        Ok(Self {
            policy,
            relationship,
            devices,
        })
    }

    fn state(&self, w: &mut Writer, applied: bool) -> Result<()> {
        if self.devices[0].0 == self.devices[1].0 || self.devices[0].1 == self.devices[1].1 {
            return Err(INVALID);
        }
        w.array(4)?;
        w.uint(if applied { 2 } else { 1 })?;
        w.bytes(self.policy.as_bytes())?;
        w.bytes(self.relationship.as_bytes())?;
        w.array(2)?;
        for (i, (id, key)) in self.devices.iter().enumerate() {
            w.array(4)?;
            w.bytes(id.as_bytes())?;
            w.bytes(key.as_bytes())?;
            w.uint(1)?;
            w.uint(u64::from(!applied || i == 0))?;
        }
        Ok(())
    }

    /// Hashes the canonical state before or after Voter loses approval permission.
    ///
    /// # Errors
    ///
    /// Rejects a repeated device or bundle.
    pub fn head(&self, applied: bool) -> Result<TrustStateHash> {
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/TrustState/1")?;
        self.state(&mut w, applied)?;
        Ok(TrustStateHash::from_bytes(digest(&Zeroizing::new(
            w.finish(),
        ))))
    }
}

/// The result of admitting a complete verified event.
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum TrialResult {
    /// Version 2 is committed.
    Applied,
    /// The same event is already committed.
    Duplicate,
    /// Another complete event names the same predecessor. Exports are suspended.
    Conflict,
}

pub(crate) struct History {
    pub generation: u64,
    pub pins: TrialPolicy,
    pub vote: Option<[u8; 64]>,
    pub event: Option<[u8; 64]>,
    pub conflict: Option<[u8; 64]>,
}

impl History {
    pub(crate) fn encode(&self) -> Result<Zeroizing<Vec<u8>>> {
        let mut w = Writer::default();
        w.array(5)?;
        w.uint(self.generation)?;
        self.pins.state(&mut w, self.event.is_some())?;
        for hash in [self.vote, self.event, self.conflict] {
            w.array(u64::from(hash.is_some()))?;
            if let Some(h) = hash {
                w.bytes(&h)?;
            }
        }
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn read(bytes: &[u8]) -> Result<Option<Self>> {
        if bytes == [0x80] {
            return Ok(None);
        }
        let mut r = Reader::new(bytes);
        r.array(5)?;
        let generation = r.uint()?;
        let pins = TrialPolicy::read_state(&mut r)?;
        let mut hash = || -> Result<_> {
            if r.array_in(0..=1)? == 0 {
                Ok(None)
            } else {
                Ok(Some(r.fixed()?))
            }
        };
        let record = Self {
            generation,
            pins,
            vote: hash()?,
            event: hash()?,
            conflict: hash()?,
        };
        r.finish()?;
        if generation == 0
            || record.vote.zip(record.event).is_some_and(|(a, b)| a != b)
            || (record.conflict.is_some()
                && (record.event.is_none() || record.event == record.conflict))
            || record.encode()?.as_slice() != bytes
        {
            return Err(INVALID);
        }
        Ok(Some(record))
    }
}
