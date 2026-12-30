// SPDX-License-Identifier: MPL-2.0

//! The trust events of version 1 (`protocol/schemas/trust.md`) and their envelope (`docs/CAPSULE-FORMAT.md`).

use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_types::{ErrorCategory, KeyBundleHash, PolicyHash, TrustStateHash, TrustStateVersion};

use crate::{ApprovalPermission, Domain, Signed, TrustState};

const CORE_FIELDS: u64 = 8;
/// The identity scope. The value 1, the relationship scope, is reserved.
const SCOPE: u64 = 0;

/// What an event does to one device.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum EventKind {
    /// Changes the permissions of a device.
    PermissionChange,
    /// Adds a device.
    Admission,
    /// Takes both permissions from a device.
    Revocation,
}

impl EventKind {
    const fn value(self) -> u64 {
        match self {
            Self::PermissionChange => 1,
            Self::Admission => 2,
            Self::Revocation => 3,
        }
    }

    const fn from_value(value: u64) -> Result<Self, ErrorCategory> {
        match value {
            1 => Ok(Self::PermissionChange),
            2 => Ok(Self::Admission),
            3 => Ok(Self::Revocation),
            _ => Err(ErrorCategory::MalformedInput),
        }
    }
}

/// `event_body`: the event core and the evidence binding. It has no signature.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct TrustEvent {
    /// The kind.
    pub kind: EventKind,
    /// The hash of the preceding state.
    pub previous: TrustStateHash,
    /// The version of the preceding state plus 1.
    pub version: TrustStateVersion,
    /// A random identifier, not all zero.
    pub id: [u8; 32],
    /// The bundle hash of the affected device.
    pub affected: KeyBundleHash,
    /// The new management permission.
    pub management: bool,
    /// The new approval permission.
    pub approval: ApprovalPermission,
    /// The hash of the identity policy after the event.
    pub policy: PolicyHash,
    /// The SHA-512 hash of the evidence, only for an admission.
    pub evidence: Option<[u8; 64]>,
}

impl TrustEvent {
    /// The largest size of an encoded event body in bytes.
    pub const MAX_LEN: usize = 384;

    /// Refuses a body that violates the registry. No state has version 0, so no event makes version 1.
    fn check(&self) -> Result<(), ErrorCategory> {
        let revoked = !self.management && self.approval == ApprovalPermission::None;
        if self.id == [0; 32]
            || self.version.get() < 2
            || revoked != (self.kind == EventKind::Revocation)
            || self.evidence.is_some() != (self.kind == EventKind::Admission)
        {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(())
    }

    /// Encodes the event body, which is field 0 of an envelope.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for an identifier of zero bytes, for a version below 2, for permissions that the kind does not permit, or for evidence that the kind does not permit.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        self.check()?;
        let mut w = Writer::default();
        w.array(2)?;
        w.array(CORE_FIELDS)?;
        w.uint(self.kind.value())?;
        w.uint(SCOPE)?;
        w.bytes(self.previous.as_bytes())?;
        w.uint(self.version.get())?;
        w.bytes(&self.id)?;
        w.bytes(self.affected.as_bytes())?;
        w.array(2)?;
        w.uint(u64::from(self.management))?;
        w.uint(self.approval.value())?;
        w.bytes(self.policy.as_bytes())?;
        match &self.evidence {
            Some(hash) => w.bytes(hash)?,
            None => w.null()?,
        }
        Ok(w.finish())
    }

    /// Decodes an event body. The bytes are not authenticated.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry. The relationship scope is such a violation.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(2)?;
        r.array(CORE_FIELDS)?;
        let kind = EventKind::from_value(r.uint()?)?;
        r.require(SCOPE)?;
        let previous = TrustStateHash::from_bytes(r.fixed()?);
        let version = TrustStateVersion::new(r.uint()?).ok_or(ErrorCategory::MalformedInput)?;
        let id = r.fixed()?;
        let affected = KeyBundleHash::from_bytes(r.fixed()?);
        r.array(2)?;
        let management = crate::state::flag(&mut r)?;
        let approval = ApprovalPermission::from_value(r.uint()?)?;
        let policy = PolicyHash::from_bytes(r.fixed()?);
        let mut absent = r.clone();
        let evidence = if absent.null().is_ok() {
            r = absent;
            None
        } else {
            Some(r.fixed()?)
        };
        r.finish()?;
        let event = Self {
            kind,
            previous,
            version,
            id,
            affected,
            management,
            approval,
            policy,
            evidence,
        };
        if event.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(event)
    }

    /// Returns `event_hash`, which each endorsement signs.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::encode`].
    pub fn hash(&self, domain: Domain) -> Result<[u8; 64], ErrorCategory> {
        let mut w = Writer::default();
        w.array(2)?;
        w.text(domain.trust_event)?;
        let mut bytes = w.finish();
        bytes.extend_from_slice(&self.encode()?);
        Ok(digest(&bytes))
    }
}

/// `trust-event-envelope`: an event, its endorsements and its evidence. It is the content of a capsule with tag 1 and also an open object.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Envelope {
    /// The event.
    pub event: TrustEvent,
    /// One endorsement for each endorsing device.
    pub endorsements: Vec<Signed>,
    /// The exact evidence bytes that the event binds.
    pub evidence: Option<Vec<u8>>,
}

impl Envelope {
    /// The largest size of an encoded envelope: the largest capsule of version 1.
    pub const MAX_LEN: usize = 69_632;
    /// The largest size of the evidence of an event.
    pub const MAX_EVIDENCE_LEN: usize = 24 * 1024;

    fn check(&self) -> Result<u64, ErrorCategory> {
        let binding = self.evidence.as_deref().map(digest);
        let count =
            u64::try_from(self.endorsements.len()).map_err(|_| ErrorCategory::MalformedInput)?;
        if count == 0
            || count > TrustState::MAX_DEVICES
            || binding != self.event.evidence
            || self
                .evidence
                .as_ref()
                .is_some_and(|bytes| bytes.len() > Self::MAX_EVIDENCE_LEN)
        {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(count)
    }

    /// Encodes the envelope.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for no endorsement, too many endorsements, evidence that the event does not bind, or a size over the limits.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let count = self.check()?;
        let mut w = Writer::default();
        w.map(if self.evidence.is_some() { 3 } else { 2 })?;
        w.uint(0)?;
        w.bytes(&self.event.encode()?)?;
        w.uint(1)?;
        w.array(count)?;
        for endorsement in &self.endorsements {
            endorsement.write(&mut w)?;
        }
        if let Some(evidence) = &self.evidence {
            w.uint(2)?;
            w.bytes(evidence)?;
        }
        let bytes = w.finish();
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(bytes)
    }

    /// Decodes an envelope. No signature is verified: [`crate::Identity::accept`] does that.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the format or a registry.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let with_evidence = Reader::new(bytes).map(3).is_ok();
        let mut r = Reader::new(bytes);
        r.map(if with_evidence { 3 } else { 2 })?;
        r.require(0)?;
        let event = TrustEvent::decode(r.bytes(TrustEvent::MAX_LEN)?)?;
        r.require(1)?;
        let mut endorsements = Vec::new();
        for _ in 0..r.array_up_to(TrustState::MAX_DEVICES)? {
            endorsements.push(Signed::read(&mut r)?);
        }
        let evidence = if with_evidence {
            r.require(2)?;
            Some(r.bytes(Self::MAX_EVIDENCE_LEN)?.to_vec())
        } else {
            None
        };
        r.finish()?;
        let envelope = Self {
            event,
            endorsements,
            evidence,
        };
        if envelope.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(envelope)
    }
}
