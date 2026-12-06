// SPDX-License-Identifier: MPL-2.0

//! Verification of the two signatures of `Pact-Sign-1`
//! (`docs/CRYPTOGRAPHY.md` §7).
//!
//! An object is valid only if its ECDSA P-256 signature and its ML-DSA-87
//! signature are both valid for one composite signing bundle (§7.1). Thus the
//! only public check is [`CompositeVerifyingKey::verify`]. The caller gives
//! the exact `ToBeSigned` bytes.
//!
//! The selected backend is the `RustCrypto` crates `p256` and `ml-dsa` (§14.5). It accepts
//! more encodings than Pact permits, so this module checks the encodings of
//! §7.2 before it calls the backend: an uncompressed P-256 key, `r || s` with
//! low-S, and the raw ML-DSA-87 formats.

use core::fmt;

use ml_dsa::{EncodedSignature, EncodedVerifyingKey, MlDsa87};
use p256::ecdsa::signature::Verifier;
use pact_types::{ErrorCategory, RequestHash};
use sha2::{Digest, Sha512};

/// Hashes the exact request signing input, without either signature.
#[must_use]
pub fn request_hash(to_be_signed: &[u8]) -> RequestHash {
    RequestHash::from_bytes(Sha512::digest(to_be_signed).into())
}

/// The ML-DSA-87 context of `Pact-Sign-1` (§7.1): empty. The device spike
/// decides if it becomes `Pact-Sign-1` (§3.4); that change is a new profile.
const MLDSA87_CONTEXT: &[u8] = &[];

/// The length of a P-256 signature `r || s` (§7.2).
pub const P256_SIGNATURE_LEN: usize = 64;

/// The length of an ML-DSA-87 signature (§3.5).
pub const MLDSA87_SIGNATURE_LEN: usize = 4627;

/// The SEC1 tag of an uncompressed point.
const UNCOMPRESSED: u8 = 0x04;

/// A P-256 public key in the uncompressed form `0x04 || X || Y` (§7.2). The
/// import checks that the point is on the curve.
#[derive(Clone)]
pub struct P256PublicKey(p256::ecdsa::VerifyingKey);

impl P256PublicKey {
    /// The length of the encoded key in bytes.
    pub const LEN: usize = 65;

    /// Checks the Android `SHA256withECDSA` signature over the original
    /// `dataThatWasConfirmed` bytes. This check alone does not attest the key.
    ///
    /// # Errors
    ///
    /// Returns `InvalidEvidence` for invalid DER or a signature mismatch.
    pub fn verify_confirmation(
        &self,
        system_cbor: &[u8],
        signature_der: &[u8],
    ) -> Result<(), ErrorCategory> {
        let signature = p256::ecdsa::Signature::from_der(signature_der)
            .map_err(|_| ErrorCategory::InvalidEvidence)?;
        self.0
            .verify(system_cbor, &signature)
            .map_err(|_| ErrorCategory::InvalidEvidence)
    }

    /// Imports the encoded key.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the key does not have exactly
    /// [`Self::LEN`] bytes, is not uncompressed, or is not a point of the
    /// curve.
    pub fn from_bytes(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() != Self::LEN || bytes.first() != Some(&UNCOMPRESSED) {
            return Err(ErrorCategory::MalformedInput);
        }
        p256::ecdsa::VerifyingKey::from_sec1_bytes(bytes)
            .map(Self)
            .map_err(|_| ErrorCategory::MalformedInput)
    }
}

impl fmt::Debug for P256PublicKey {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("P256PublicKey(..)")
    }
}

/// An ML-DSA-87 public key in the raw format of FIPS 204 (§7.2).
#[derive(Clone)]
pub struct MlDsa87PublicKey(EncodedVerifyingKey<MlDsa87>);

impl MlDsa87PublicKey {
    /// The length of the encoded key in bytes (§3.5).
    pub const LEN: usize = 2592;

    /// Imports the encoded key.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the key does not have exactly
    /// [`Self::LEN`] bytes.
    pub fn from_bytes(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        EncodedVerifyingKey::<MlDsa87>::try_from(bytes)
            .map(Self)
            .map_err(|_| ErrorCategory::MalformedInput)
    }
}

impl fmt::Debug for MlDsa87PublicKey {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("MlDsa87PublicKey(..)")
    }
}

/// The two public keys of one composite signing bundle, pinned together
/// (`docs/CRYPTOGRAPHY.md` §6).
#[derive(Clone, Debug)]
pub struct CompositeVerifyingKey {
    p256: P256PublicKey,
    mldsa87: MlDsa87PublicKey,
}

impl CompositeVerifyingKey {
    /// Pins the two keys of one bundle. The caller takes them from one
    /// verified bundle; this type does not check the bundle hash.
    #[must_use]
    pub const fn new(p256: P256PublicKey, mldsa87: MlDsa87PublicKey) -> Self {
        Self { p256, mldsa87 }
    }

    /// Verifies the two signatures of the exact `ToBeSigned` bytes (§7.1).
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::MalformedInput`] if a signature does not have the
    ///   exact length of its algorithm.
    /// - [`ErrorCategory::InvalidEvidence`] if a signature is not valid: the
    ///   P-256 `r` or `s` is outside [1, n - 1], the P-256 `s` is high (§7.2),
    ///   the ML-DSA-87 signature does not decode, or a check fails.
    pub fn verify(
        &self,
        to_be_signed: &[u8],
        p256_signature: &[u8],
        mldsa87_signature: &[u8],
    ) -> Result<(), ErrorCategory> {
        if p256_signature.len() != P256_SIGNATURE_LEN
            || mldsa87_signature.len() != MLDSA87_SIGNATURE_LEN
        {
            return Err(ErrorCategory::MalformedInput);
        }
        verify_p256(&self.p256, to_be_signed, p256_signature)?;
        verify_mldsa87(
            &self.mldsa87,
            to_be_signed,
            MLDSA87_CONTEXT,
            mldsa87_signature,
        )
    }
}

/// ECDSA P-256 with SHA-256 over the message, with the low-S rule of §7.2.
fn verify_p256(key: &P256PublicKey, message: &[u8], signature: &[u8]) -> Result<(), ErrorCategory> {
    if signature.len() != P256_SIGNATURE_LEN {
        return Err(ErrorCategory::MalformedInput);
    }
    let signature = p256::ecdsa::Signature::from_slice(signature)
        .map_err(|_| ErrorCategory::InvalidEvidence)?;
    if signature.normalize_s() != signature {
        return Err(ErrorCategory::InvalidEvidence);
    }
    key.0
        .verify(message, &signature)
        .map_err(|_| ErrorCategory::InvalidEvidence)
}

/// Pure ML-DSA-87 (FIPS 204 Algorithm 3) over the message with the context.
fn verify_mldsa87(
    key: &MlDsa87PublicKey,
    message: &[u8],
    context: &[u8],
    signature: &[u8],
) -> Result<(), ErrorCategory> {
    let encoded = EncodedSignature::<MlDsa87>::try_from(signature)
        .map_err(|_| ErrorCategory::MalformedInput)?;
    let signature =
        ml_dsa::Signature::<MlDsa87>::decode(&encoded).ok_or(ErrorCategory::InvalidEvidence)?;
    if ml_dsa::VerifyingKey::<MlDsa87>::decode(&key.0)
        .verify_with_context(message, context, &signature)
    {
        Ok(())
    } else {
        Err(ErrorCategory::InvalidEvidence)
    }
}

#[cfg(test)]
mod tests;
