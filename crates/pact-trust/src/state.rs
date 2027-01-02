// SPDX-License-Identifier: MPL-2.0

//! The identity state and the policies (`protocol/schemas/trust.md`).

use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, PolicyHash, PolicyVersion, ResponderSetHash,
    TrustStateHash, TrustStateVersion,
};

use crate::Domain;

/// The relationship field of the identity scope.
const IDENTITY_SCOPE: [u8; 32] = [0; 32];
const THRESHOLD: u64 = 1;
/// The intent types with a parser (`protocol/schemas/approval-request.md`).
/// Type 6, `recovery_approval`, has none.
const INTENTS: [u64; 8] = [1, 2, 3, 4, 5, 7, 8, 9];
/// The intent types that permit the deferred profile: `contact_check`,
/// `claim_confirmation`, `details_confirmation` and `payment_opinion`.
const DEFERRED_INTENTS: [u64; 4] = [1, 2, 8, 9];
const CONTACT_CHECK: u64 = 1;

fn labelled(label: &str, fields: u64) -> Result<Writer, ErrorCategory> {
    let mut w = Writer::default();
    w.array(2)?;
    w.text(label)?;
    w.array(fields)?;
    Ok(w)
}

fn open<'a>(
    bytes: &'a [u8],
    max: usize,
    label: &str,
    fields: u64,
) -> Result<Reader<'a>, ErrorCategory> {
    if bytes.len() > max {
        return Err(ErrorCategory::MalformedInput);
    }
    let mut r = Reader::new(bytes);
    r.array(2)?;
    if r.text(label.len())? != label {
        return Err(ErrorCategory::MalformedInput);
    }
    r.array(fields)?;
    Ok(r)
}

pub(crate) fn flag(r: &mut Reader<'_>) -> Result<bool, ErrorCategory> {
    match r.uint()? {
        0 => Ok(false),
        1 => Ok(true),
        _ => Err(ErrorCategory::MalformedInput),
    }
}

/// The identity policy. The threshold of version 1 is exactly 1.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct IdentityPolicy {
    /// Whether contacts accept a self-revocation (`docs/ARCHITECTURE.md` §11.9).
    pub self_revocation: bool,
}

impl IdentityPolicy {
    /// The largest size of an encoded policy item in bytes.
    pub const MAX_LEN: usize = 64;

    /// Encodes the policy item with its label.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode(self, domain: Domain) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = labelled(domain.trust_policy, 2)?;
        w.uint(THRESHOLD)?;
        w.uint(u64::from(self.self_revocation))?;
        Ok(w.finish())
    }

    /// Decodes a policy item.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(domain: Domain, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let mut r = open(bytes, Self::MAX_LEN, domain.trust_policy, 2)?;
        r.require(THRESHOLD)?;
        let self_revocation = flag(&mut r)?;
        r.finish()?;
        Ok(Self { self_revocation })
    }

    /// Returns `policy_hash`.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::encode`].
    pub fn hash(self, domain: Domain) -> Result<PolicyHash, ErrorCategory> {
        Ok(PolicyHash::from_bytes(digest(&self.encode(domain)?)))
    }
}

/// The approval permission of a device.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ApprovalPermission {
    /// The device approves nothing.
    None,
    /// The device approves all intent types.
    All,
    /// The device approves only `contact_check`.
    ContactCheck,
}

impl ApprovalPermission {
    /// The number of the permission in the registry.
    #[must_use]
    pub const fn value(self) -> u64 {
        match self {
            Self::None => 0,
            Self::All => 1,
            Self::ContactCheck => 2,
        }
    }

    /// Reads the number of a permission.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for another number.
    pub const fn from_value(value: u64) -> Result<Self, ErrorCategory> {
        match value {
            0 => Ok(Self::None),
            1 => Ok(Self::All),
            2 => Ok(Self::ContactCheck),
            _ => Err(ErrorCategory::MalformedInput),
        }
    }

    /// Whether the device can approve a request of an intent type.
    #[must_use]
    pub const fn permits(self, intent: u64) -> bool {
        match self {
            Self::None => false,
            Self::All => true,
            Self::ContactCheck => intent == CONTACT_CHECK,
        }
    }

    /// Whether this permission includes each intent type of another one.
    pub(crate) const fn covers(self, other: Self) -> bool {
        matches!(
            (self, other),
            (Self::All, _) | (_, Self::None) | (Self::ContactCheck, Self::ContactCheck)
        )
    }
}

/// One device of an identity state.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct DeviceEntry {
    /// The device.
    pub device: DeviceId,
    /// The bundle hash of the device.
    pub bundle: KeyBundleHash,
    /// Whether the device can endorse a trust event.
    pub management: bool,
    /// What the device can approve.
    pub approval: ApprovalPermission,
}

impl DeviceEntry {
    /// Whether the entry has a permission. An entry without one is revoked.
    #[must_use]
    pub const fn is_active(&self) -> bool {
        self.management || !matches!(self.approval, ApprovalPermission::None)
    }
}

/// The canonical trust state of an identity.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct TrustState {
    /// The version, from 1.
    pub version: TrustStateVersion,
    /// The hash of the [`IdentityPolicy`].
    pub policy: PolicyHash,
    /// The devices in strictly ascending order of their identifiers.
    pub devices: Vec<DeviceEntry>,
}

impl TrustState {
    /// The largest number of devices.
    pub const MAX_DEVICES: u64 = 16;
    /// The largest size of an encoded state in bytes.
    pub const MAX_LEN: usize = 2048;

    /// Encodes the state with its label.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for no device, too many devices, or
    /// devices that are not in ascending order.
    pub fn encode(&self, domain: Domain) -> Result<Vec<u8>, ErrorCategory> {
        let count = u64::try_from(self.devices.len()).map_err(|_| ErrorCategory::MalformedInput)?;
        let ascending = self
            .devices
            .iter()
            .zip(self.devices.iter().skip(1))
            .all(|(a, b)| a.device.as_bytes() < b.device.as_bytes());
        if count == 0 || count > Self::MAX_DEVICES || !ascending {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut w = labelled(domain.trust_state, 4)?;
        w.uint(self.version.get())?;
        w.bytes(self.policy.as_bytes())?;
        w.bytes(&IDENTITY_SCOPE)?;
        w.array(count)?;
        for entry in &self.devices {
            w.array(4)?;
            w.bytes(entry.device.as_bytes())?;
            w.bytes(entry.bundle.as_bytes())?;
            w.uint(u64::from(entry.management))?;
            w.uint(entry.approval.value())?;
        }
        Ok(w.finish())
    }

    /// Decodes a state. The bytes are not authenticated.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(domain: Domain, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let mut r = open(bytes, Self::MAX_LEN, domain.trust_state, 4)?;
        let version = TrustStateVersion::new(r.uint()?).ok_or(ErrorCategory::MalformedInput)?;
        let policy = PolicyHash::from_bytes(r.fixed()?);
        if r.fixed()? != IDENTITY_SCOPE {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut devices = Vec::new();
        for _ in 0..r.array_up_to(Self::MAX_DEVICES)? {
            r.array(4)?;
            devices.push(DeviceEntry {
                device: DeviceId::from_bytes(r.fixed()?),
                bundle: KeyBundleHash::from_bytes(r.fixed()?),
                management: flag(&mut r)?,
                approval: ApprovalPermission::from_value(r.uint()?)?,
            });
        }
        r.finish()?;
        let state = Self {
            version,
            policy,
            devices,
        };
        if state.encode(domain)? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(state)
    }

    /// Returns `state_hash`.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::encode`].
    pub fn hash(&self, domain: Domain) -> Result<TrustStateHash, ErrorCategory> {
        Ok(TrustStateHash::from_bytes(digest(&self.encode(domain)?)))
    }

    /// Returns the entry of a device.
    #[must_use]
    pub fn device(&self, id: DeviceId) -> Option<&DeviceEntry> {
        self.devices.iter().find(|entry| entry.device == id)
    }
}

/// Returns `permitted_responder_set_hash`. In version 1 the set is the one device that gets the capsule.
///
/// # Errors
///
/// [`ErrorCategory::InternalFailure`] if the encoder fails.
pub fn responder_set_hash(
    domain: Domain,
    bundle: KeyBundleHash,
) -> Result<ResponderSetHash, ErrorCategory> {
    let mut w = labelled(domain.responder_set, 1)?;
    w.bytes(bundle.as_bytes())?;
    Ok(ResponderSetHash::from_bytes(digest(&w.finish())))
}

/// The relationship policy: the requests that two devices permit.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct RelationshipPolicy {
    version: PolicyVersion,
    intents: Vec<u64>,
    deferred: Vec<u64>,
    confirmation_required: bool,
}

impl RelationshipPolicy {
    /// The largest size of an encoded policy item in bytes.
    pub const MAX_LEN: usize = 128;

    /// Checks the permitted intent types and the types with the deferred profile.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for the version 0, for no intent
    /// type, for an unknown type, for types that are not in strictly ascending
    /// order, or for a deferred type that is not permitted.
    pub fn new(
        version: PolicyVersion,
        intents: &[u64],
        deferred: &[u64],
        confirmation_required: bool,
    ) -> Result<Self, ErrorCategory> {
        let ascending =
            |values: &[u64]| values.iter().zip(values.iter().skip(1)).all(|(a, b)| a < b);
        if version.get() == 0
            || intents.is_empty()
            || !ascending(intents)
            || !ascending(deferred)
            || intents.iter().any(|t| !INTENTS.contains(t))
            || deferred
                .iter()
                .any(|t| !DEFERRED_INTENTS.contains(t) || !intents.contains(t))
        {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self {
            version,
            intents: intents.to_vec(),
            deferred: deferred.to_vec(),
            confirmation_required,
        })
    }

    /// The version that a request repeats as `request_policy_version`.
    #[must_use]
    pub const fn version(&self) -> PolicyVersion {
        self.version
    }

    /// The permitted intent types.
    #[must_use]
    pub fn intents(&self) -> &[u64] {
        &self.intents
    }

    /// The permitted intent types that can use the deferred profile.
    #[must_use]
    pub fn deferred(&self) -> &[u64] {
        &self.deferred
    }

    /// Whether an approval needs Protected Confirmation.
    #[must_use]
    pub const fn confirmation_required(&self) -> bool {
        self.confirmation_required
    }

    /// Whether the policy permits a request of an intent type.
    #[must_use]
    pub fn permits(&self, intent: u64, deferred: bool) -> bool {
        let list = if deferred {
            &self.deferred
        } else {
            &self.intents
        };
        list.contains(&intent)
    }

    /// Encodes the policy item with its label.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode(&self, domain: Domain) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = labelled(domain.relationship_policy, 4)?;
        w.uint(self.version.get())?;
        for list in [&self.intents, &self.deferred] {
            w.array(u64::try_from(list.len()).map_err(|_| ErrorCategory::InternalFailure)?)?;
            for intent in list {
                w.uint(*intent)?;
            }
        }
        w.uint(u64::from(self.confirmation_required))?;
        Ok(w.finish())
    }

    /// Decodes a policy item.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(domain: Domain, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let mut r = open(bytes, Self::MAX_LEN, domain.relationship_policy, 4)?;
        let version = PolicyVersion::new(r.uint()?);
        let limit = u64::try_from(INTENTS.len()).map_err(|_| ErrorCategory::InternalFailure)?;
        let mut lists = [Vec::new(), Vec::new()];
        for list in &mut lists {
            for _ in 0..r.array_in(0..=limit)? {
                list.push(r.uint()?);
            }
        }
        let confirmation_required = flag(&mut r)?;
        r.finish()?;
        let [intents, deferred] = lists;
        Self::new(version, &intents, &deferred, confirmation_required)
    }

    /// Returns `request_policy_hash`.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::encode`].
    pub fn hash(&self, domain: Domain) -> Result<PolicyHash, ErrorCategory> {
        Ok(PolicyHash::from_bytes(digest(&self.encode(domain)?)))
    }
}

#[cfg(test)]
mod tests;
