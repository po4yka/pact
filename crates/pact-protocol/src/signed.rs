// SPDX-License-Identifier: MPL-2.0

//! The signed object of `Pact-Sign-1` for an approval request
//! (`docs/CRYPTOGRAPHY.md` §7.1) and its candidate registry
//! (`protocol/schemas/signed-object.md`).
//!
//! [`SignedRequest::to_be_signed`] gives the exact bytes that the two signing
//! keys sign. [`SignedRequest::verify`] is the only way to read such bytes: it
//! decodes them with limits, checks that they name the pinned signing bundle,
//! and verifies both signatures before it returns the request.

use pact_codec::{Reader, Writer};
use pact_crypto::signature::{CompositeVerifyingKey, MLDSA87_SIGNATURE_LEN, P256_SIGNATURE_LEN};
use pact_trust::{ApprovalPermission, Domain, Identity, SigningKeys};
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, KeyPurpose, MemberReference, RelationshipId,
    TrustStateHash, TrustStateVersion,
};

use crate::request::{ApprovalRequest, Intent, SIGNATURE_PROFILE};

pub mod binding;
mod freshness;
pub mod response;

const LABEL: &str = Domain::PRODUCTION.signed_object();
#[cfg(feature = "trial")]
const TRIAL_LABEL: &str = Domain::TRIAL.signed_object();
const PROTOCOL_VERSION: u64 = 1;
const MESSAGE_APPROVAL_REQUEST: u64 = 1;
const KEY_USAGE_APPROVAL: u64 = 2;
const KEY_USAGE_BIOMETRIC: u64 = 4;
const PAYLOAD_MESSAGE: u64 = 0;
const FIELDS: u64 = 11;

/// The bytes that a signed payload without evidence adds to a `ToBeSigned`
/// of at least 256 bytes (`docs/CAPSULE-FORMAT.md`): the map head, the key and
/// the byte string head of each of the three fields, and both signatures.
const PAYLOAD_OVERHEAD: usize =
    1 + (1 + 3) + (1 + 2 + P256_SIGNATURE_LEN) + (1 + 3 + MLDSA87_SIGNATURE_LEN);

/// The largest size of the `ToBeSigned` of an approval request without the
/// bytes of its body: each other field at its largest encoding, the null
/// evidence binding, and the byte string head of a body of at least 256
/// bytes.
const HEADER_MAX_LEN: usize = 275;

/// The trust head of the sender: the version and the hash of its canonical
/// trust state in the identity scope (`docs/CRYPTOGRAPHY.md` §7.1).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct TrustHead {
    /// The version of the trust state.
    pub version: TrustStateVersion,
    /// The hash of the trust state.
    pub state_hash: TrustStateHash,
}

/// The signing bundle of the sender, as the contact store pinned it.
///
/// The caller takes the four values from one verified bundle of the sender
/// device. This type does not compute the bundle hash.
#[derive(Clone, Debug)]
pub struct PinnedSigningBundle {
    device: DeviceId,
    hash: KeyBundleHash,
    purpose: KeyPurpose,
    key: CompositeVerifyingKey,
    label: &'static str,
}

impl PinnedSigningBundle {
    /// Pins the device, the hash, the purpose, and the two public keys of
    /// one bundle.
    #[must_use]
    pub const fn new(
        device: DeviceId,
        hash: KeyBundleHash,
        purpose: KeyPurpose,
        key: CompositeVerifyingKey,
    ) -> Self {
        Self {
            device,
            hash,
            purpose,
            key,
            label: LABEL,
        }
    }

    /// Returns the pins that check the answers of one device to `request`, from the record of its person: its approval bundle, and the biometric bundle that the relationship stores. `bundle` is its `device_bundle_hash`.
    ///
    /// A revocation or a self-revocation of the device also ends the biometric key (ADR-054). That key is not in the core, so take both pins from the record, and take them again for each check: earlier pins do not see a later revocation. `biometric` MUST hold the keys that the relationship stored for this device: the record does not hold them, so it cannot refuse the keys of another device.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] if the record does not trust the device ([`Identity::trusted`]), or if the device has no permission to approve the intent of `request`. The errors of [`pact_trust::DeviceKeyBundle::biometric_hash`] for the biometric keys.
    pub fn responder(
        identity: &Identity,
        bundle: KeyBundleHash,
        biometric: Option<&SigningKeys>,
        request: &ApprovalRequest,
    ) -> Result<(Self, Option<Self>), ErrorCategory> {
        let (_, core) = identity
            .trusted(bundle)
            .filter(|(entry, _)| match entry.approval {
                ApprovalPermission::All => true,
                ApprovalPermission::ContactCheck => request.intent == Intent::ContactCheck,
                ApprovalPermission::None => false,
            })
            .ok_or(ErrorCategory::InvalidEvidence)?;
        let domain = identity.domain();
        let pin = |hash, purpose, keys: &SigningKeys| {
            keys.verifying_key().map(|key| Self {
                label: domain.signed_object(),
                ..Self::new(core.device, hash, purpose, key)
            })
        };
        let purpose = KeyPurpose::ApprovalSigning;
        let approval = pin(core.signing_hash(domain, purpose)?, purpose, &core.approval)?;
        let biometric = biometric.map(|keys| {
            let purpose = KeyPurpose::BiometricApprovalSigning;
            pin(core.biometric_hash(domain, keys)?, purpose, keys)
        });
        Ok((approval, biometric.transpose()?))
    }

    /// Pins a bundle that signs only trial objects. Release objects never verify with it.
    #[cfg(feature = "trial")]
    #[must_use]
    pub const fn trial(
        device: DeviceId,
        hash: KeyBundleHash,
        purpose: KeyPurpose,
        key: CompositeVerifyingKey,
    ) -> Self {
        Self {
            label: TRIAL_LABEL,
            ..Self::new(device, hash, purpose, key)
        }
    }
}

/// The content of the signed object of an approval request.
///
/// The three references of the object come from the request: the sender is
/// `initiator_device_id`, the recipient is `intended_responder`, and the
/// relationship is `relationship_id`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SignedRequest {
    /// The request that is the message body.
    pub request: ApprovalRequest,
    /// The hash of the signing bundle of the sender.
    pub signing_bundle_hash: KeyBundleHash,
    /// The trust head of the sender.
    pub sender_trust_head: TrustHead,
}

/// A [`SignedRequest`] whose two signatures are valid for a pinned bundle.
///
/// It keeps no copy of the signed bytes. The decoder accepts only input that
/// the object encodes again to the same bytes, so
/// [`SignedRequest::to_be_signed`] gives the exact bytes that were verified.
/// The request hash is taken from those bytes at verification. The two
/// signatures are not kept.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct VerifiedRequest {
    object: SignedRequest,
    hash: pact_types::RequestHash,
}

impl SignedRequest {
    /// The maximum size of the signed payload of a capsule in bytes: the
    /// `ToBeSigned` and both signatures (`docs/CRYPTOGRAPHY.md` §5.3).
    pub const MAX_PAYLOAD_LEN: usize = 65_536;

    /// The maximum size of a `ToBeSigned` in bytes, so that its signed
    /// payload fits in [`Self::MAX_PAYLOAD_LEN`].
    pub const MAX_LEN: usize = Self::MAX_PAYLOAD_LEN - PAYLOAD_OVERHEAD;

    /// The maximum size of an encoded request body in bytes, so that each
    /// `ToBeSigned` with such a body fits in [`Self::MAX_LEN`].
    pub const MAX_BODY_LEN: usize = Self::MAX_LEN - HEADER_MAX_LEN;

    /// Encodes the exact `ToBeSigned` bytes.
    ///
    /// # Errors
    ///
    /// Returns the errors of [`ApprovalRequest::encode`], and
    /// [`ErrorCategory::MalformedInput`] if the object is larger than
    /// [`Self::MAX_LEN`].
    pub fn to_be_signed(&self) -> Result<Vec<u8>, ErrorCategory> {
        self.labelled(LABEL)
    }

    /// Encodes the request under the trial label.
    ///
    /// # Errors
    ///
    /// The same as [`Self::to_be_signed`].
    #[cfg(feature = "trial")]
    pub fn trial_to_be_signed(&self) -> Result<Vec<u8>, ErrorCategory> {
        self.labelled(TRIAL_LABEL)
    }

    fn labelled(&self, label: &str) -> Result<Vec<u8>, ErrorCategory> {
        let body = self.request.encode()?;
        let mut w = Writer::default();
        w.array(FIELDS)?;
        w.text(label)?;
        w.uint(PROTOCOL_VERSION)?;
        w.uint(SIGNATURE_PROFILE)?;
        w.uint(MESSAGE_APPROVAL_REQUEST)?;
        w.uint(KEY_USAGE_APPROVAL)?;
        w.bytes(self.signing_bundle_hash.as_bytes())?;
        w.bytes(self.request.initiator_device_id.as_bytes())?;
        w.bytes(self.request.intended_responder.as_bytes())?;
        w.bytes(self.request.relationship_id.as_bytes())?;
        w.array(2)?;
        w.uint(self.sender_trust_head.version.get())?;
        w.bytes(self.sender_trust_head.state_hash.as_bytes())?;
        w.array(3)?;
        w.uint(PAYLOAD_MESSAGE)?;
        w.bytes(&body)?;
        w.null()?;
        let bytes = w.finish();
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(bytes)
    }

    /// Decodes a signed object and verifies its two signatures.
    ///
    /// # Errors
    ///
    /// - The errors of [`ApprovalRequest::decode`] for the body.
    /// - [`ErrorCategory::MalformedInput`] if the object violates the schema,
    ///   or if a signature does not have the exact length of its algorithm.
    /// - [`ErrorCategory::InvalidEvidence`] if the object names a different
    ///   bundle or a different sender device, if the bundle is not an
    ///   approval bundle, or if a signature is not valid.
    pub fn verify(
        to_be_signed: &[u8],
        p256_signature: &[u8],
        mldsa87_signature: &[u8],
        bundle: &PinnedSigningBundle,
    ) -> Result<VerifiedRequest, ErrorCategory> {
        let object = Self::decode(to_be_signed, bundle.label)?;
        if bundle.purpose != KeyPurpose::ApprovalSigning
            || object.signing_bundle_hash != bundle.hash
            || object.request.initiator_device_id != bundle.device
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        bundle
            .key
            .verify(to_be_signed, p256_signature, mldsa87_signature)?;
        Ok(VerifiedRequest {
            object,
            hash: pact_crypto::signature::request_hash(to_be_signed),
        })
    }

    /// Decodes the object without a signature check. Only a fuzz build has
    /// this function: the application gets a request only from
    /// [`Self::verify`].
    ///
    /// # Errors
    ///
    /// The errors of the decoder of [`Self::verify`].
    #[cfg(fuzzing)]
    #[doc(hidden)]
    pub fn decode_unverified(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        Self::decode(bytes, LABEL)
    }

    /// Decodes the object without a signature check.
    fn decode(bytes: &[u8], label: &str) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(FIELDS)?;
        if r.text(label.len())? != label {
            return Err(ErrorCategory::MalformedInput);
        }
        r.require(PROTOCOL_VERSION)?;
        r.require(SIGNATURE_PROFILE)?;
        r.require(MESSAGE_APPROVAL_REQUEST)?;
        r.require(KEY_USAGE_APPROVAL)?;
        let signing_bundle_hash = KeyBundleHash::from_bytes(r.fixed()?);
        let sender = DeviceId::from_bytes(r.fixed()?);
        let recipient = MemberReference::from_bytes(r.fixed()?);
        let relationship = RelationshipId::from_bytes(r.fixed()?);
        r.array(2)?;
        let sender_trust_head = TrustHead {
            version: TrustStateVersion::new(r.uint()?).ok_or(ErrorCategory::MalformedInput)?,
            state_hash: TrustStateHash::from_bytes(r.fixed()?),
        };
        r.array(3)?;
        r.require(PAYLOAD_MESSAGE)?;
        let body = r.bytes(ApprovalRequest::MAX_LEN)?;
        r.null()?;
        r.finish()?;
        let request = ApprovalRequest::decode(body)?;
        if request.initiator_device_id != sender
            || request.intended_responder != recipient
            || request.relationship_id != relationship
        {
            return Err(ErrorCategory::MalformedInput);
        }
        let object = Self {
            request,
            signing_bundle_hash,
            sender_trust_head,
        };
        if object.labelled(label)? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(object)
    }
}

#[cfg(test)]
mod tests;
