// SPDX-License-Identifier: MPL-2.0

//! The signed payload of `docs/CAPSULE-FORMAT.md` without evidence, and the signed object of type 4 that endorses a trust event or a self-revocation (`protocol/schemas/trust.md`).

use pact_codec::{Reader, Writer};
use pact_crypto::signature::{MLDSA87_SIGNATURE_LEN, P256_SIGNATURE_LEN};
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, KeyPurpose, TrustStateHash, TrustStateVersion,
};

use crate::{DeviceKeyBundle, Domain, SigningKeys};

const PROTOCOL_VERSION: u64 = 1;
const SIGNATURE_PROFILE: u64 = 1;
const MESSAGE_ENDORSEMENT: u64 = 4;
const KEY_USAGE_MANAGEMENT: u64 = 1;
const OBJECT_FIELDS: u64 = 11;
/// The first element of the payload of type 4.
const ENDORSEMENT: u64 = 1;
/// The recipient and the relationship of an endorsement.
const IDENTITY_SCOPE: [u8; 32] = [0; 32];

/// A `ToBeSigned` with its two signatures. Nothing is verified.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Signed {
    /// The exact `ToBeSigned` bytes.
    pub message: Vec<u8>,
    /// The low-S P-256 signature.
    pub classic: Vec<u8>,
    /// The ML-DSA-87 signature.
    pub quantum: Vec<u8>,
}

impl Signed {
    /// The largest size of the `ToBeSigned` of a trust or an admission message.
    pub const MAX_MESSAGE_LEN: usize = 2048;
    /// The largest size of an encoded payload: the message, both signatures and the heads of the map.
    pub const MAX_LEN: usize =
        Self::MAX_MESSAGE_LEN + P256_SIGNATURE_LEN + MLDSA87_SIGNATURE_LEN + 16;

    pub(crate) fn write(&self, w: &mut Writer) -> Result<(), ErrorCategory> {
        if self.message.len() > Self::MAX_MESSAGE_LEN
            || self.classic.len() != P256_SIGNATURE_LEN
            || self.quantum.len() != MLDSA87_SIGNATURE_LEN
        {
            return Err(ErrorCategory::MalformedInput);
        }
        w.map(3)?;
        for (key, value) in (0..).zip([&self.message, &self.classic, &self.quantum]) {
            w.uint(key)?;
            w.bytes(value)?;
        }
        Ok(())
    }

    pub(crate) fn read(r: &mut Reader<'_>) -> Result<Self, ErrorCategory> {
        r.map(3)?;
        r.require(0)?;
        let message = r.bytes(Self::MAX_MESSAGE_LEN)?.to_vec();
        r.require(1)?;
        let classic = r.fixed::<P256_SIGNATURE_LEN>()?.to_vec();
        r.require(2)?;
        let quantum = r.fixed::<MLDSA87_SIGNATURE_LEN>()?.to_vec();
        Ok(Self {
            message,
            classic,
            quantum,
        })
    }

    /// Encodes the payload as the map with the keys 0, 1 and 2.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for a signature of a wrong length or a message over the limit.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        self.write(&mut w)?;
        Ok(w.finish())
    }

    /// Decodes one payload without evidence.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the format.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let mut r = Reader::new(bytes);
        let signed = Self::read(&mut r)?;
        r.finish()?;
        if signed.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(signed)
    }

    /// Verifies both signatures over the message.
    ///
    /// # Errors
    ///
    /// The errors of the composite verifier.
    pub fn verify(&self, keys: &SigningKeys) -> Result<(), ErrorCategory> {
        keys.verifying_key()?
            .verify(&self.message, &self.classic, &self.quantum)
    }
}

/// The fields of the `ToBeSigned` of an endorsement.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) struct Endorsement {
    pub(crate) signing: KeyBundleHash,
    pub(crate) sender: DeviceId,
    pub(crate) version: TrustStateVersion,
    pub(crate) state: TrustStateHash,
    pub(crate) hash: [u8; 64],
}

impl Endorsement {
    /// Reads the form of the message. A verifier then compares the whole message with the bytes that it expects.
    pub(crate) fn parse(domain: Domain, message: &[u8]) -> Result<Self, ErrorCategory> {
        let label = domain.signed_object();
        let mut r = Reader::new(message);
        r.array(OBJECT_FIELDS)?;
        if r.text(label.len())? != label {
            return Err(ErrorCategory::MalformedInput);
        }
        for value in [
            PROTOCOL_VERSION,
            SIGNATURE_PROFILE,
            MESSAGE_ENDORSEMENT,
            KEY_USAGE_MANAGEMENT,
        ] {
            r.require(value)?;
        }
        let signing = KeyBundleHash::from_bytes(r.fixed()?);
        let sender = DeviceId::from_bytes(r.fixed()?);
        for _ in 0..2 {
            if r.fixed()? != IDENTITY_SCOPE {
                return Err(ErrorCategory::MalformedInput);
            }
        }
        r.array(2)?;
        let version = TrustStateVersion::new(r.uint()?).ok_or(ErrorCategory::MalformedInput)?;
        let state = TrustStateHash::from_bytes(r.fixed()?);
        r.array(2)?;
        r.require(ENDORSEMENT)?;
        let hash = r.fixed()?;
        r.finish()?;
        Ok(Self {
            signing,
            sender,
            version,
            state,
            hash,
        })
    }
}

/// The `ToBeSigned` of an endorsement by the management keys of `signer`: message type 4 with the payload `[1, hash]`. `version` and `state` are the trust head.
///
/// # Errors
///
/// The errors of [`DeviceKeyBundle::hash`].
pub fn endorsement_input(
    domain: Domain,
    signer: &DeviceKeyBundle,
    (version, state): (TrustStateVersion, TrustStateHash),
    hash: &[u8; 64],
) -> Result<Vec<u8>, ErrorCategory> {
    let signing = signer.signing_hash(domain, KeyPurpose::DeviceManagementSigning)?;
    let mut w = Writer::default();
    w.array(OBJECT_FIELDS)?;
    w.text(domain.signed_object())?;
    for value in [
        PROTOCOL_VERSION,
        SIGNATURE_PROFILE,
        MESSAGE_ENDORSEMENT,
        KEY_USAGE_MANAGEMENT,
    ] {
        w.uint(value)?;
    }
    w.bytes(signing.as_bytes())?;
    w.bytes(signer.device.as_bytes())?;
    w.bytes(&IDENTITY_SCOPE)?;
    w.bytes(&IDENTITY_SCOPE)?;
    w.array(2)?;
    w.uint(version.get())?;
    w.bytes(state.as_bytes())?;
    w.array(2)?;
    w.uint(ENDORSEMENT)?;
    w.bytes(hash)?;
    Ok(w.finish())
}
