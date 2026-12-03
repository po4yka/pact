// SPDX-License-Identifier: MPL-2.0

//! Cryptographic operations for the local Pact-Vault-1 profile.

use chacha20poly1305::XChaCha20Poly1305;
use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use hkdf::Hkdf;
use pact_types::ErrorCategory;
use sha2::{Digest, Sha512};
use zeroize::{Zeroize, Zeroizing};

use crate::provider::{EntropyProvider, ProviderResult};
use crate::secret::SecretBytes;

/// The operating system entropy source for the local vault.
pub struct SystemEntropy;

impl SystemEntropy {
    /// Returns public random bytes for a salt, nonce or identifier.
    ///
    /// # Errors
    ///
    /// An OS entropy failure aborts the operation before any bytes can be used.
    #[expect(
        clippy::disallowed_methods,
        reason = "This is the production OS entropy provider."
    )]
    pub fn public_bytes<const N: usize>() -> ProviderResult<[u8; N]> {
        let mut buffer = [std::mem::MaybeUninit::uninit(); N];
        let bytes =
            getrandom::fill_uninit(&mut buffer).map_err(|_| ErrorCategory::InternalFailure)?;
        bytes.try_into().map_err(|_| ErrorCategory::InternalFailure)
    }
}

impl EntropyProvider for SystemEntropy {
    #[expect(
        clippy::disallowed_methods,
        reason = "This is the production OS entropy provider."
    )]
    fn fill(&self, destination: &mut [u8]) -> ProviderResult<()> {
        getrandom::fill(destination).map_err(|_| ErrorCategory::InternalFailure)
    }
}

/// SHA-512 record digest and seed commitment.
#[must_use]
pub fn digest(input: &[u8]) -> [u8; 64] {
    Sha512::digest(input).into()
}

fn cipher(dek: &SecretBytes, salt: &[u8; 32], context: &[u8]) -> ProviderResult<XChaCha20Poly1305> {
    if dek.len() != 32 {
        return Err(ErrorCategory::StorageFailure);
    }
    let mut key = Zeroizing::new([0_u8; 32]);
    let (mut prk, hkdf) = Hkdf::<Sha512>::extract(Some(salt), dek.expose_secret());
    prk.as_mut_slice().zeroize();
    hkdf.expand(context, &mut *key)
        .map_err(|_| ErrorCategory::InternalFailure)?;
    XChaCha20Poly1305::new_from_slice(key.as_slice()).map_err(|_| ErrorCategory::InternalFailure)
}

/// Encrypts a record or manifest under its separate derived key with a fresh random nonce.
///
/// The nonce comes from [`SystemEntropy`], so a caller cannot choose or repeat a nonce on purpose.
/// `aad` receives the new nonce and returns the authenticated header, because the header
/// contains the nonce. The function returns the nonce and the ciphertext with its tag.
///
/// # Errors
///
/// Returns an error when the entropy source, `aad`, derivation or authenticated encryption fails.
pub fn seal(
    dek: &SecretBytes,
    salt: &[u8; 32],
    context: &[u8],
    aad: impl FnOnce(&[u8; 24]) -> ProviderResult<Vec<u8>>,
    value: &[u8],
) -> ProviderResult<([u8; 24], Vec<u8>)> {
    let nonce = SystemEntropy::public_bytes()?;
    let sealed = seal_with_nonce(dek, salt, context, &nonce, &aad(&nonce)?, value)?;
    Ok((nonce, sealed))
}

// Private: an explicit nonce is reachable only through `seal` and the tests of this module.
fn seal_with_nonce(
    dek: &SecretBytes,
    salt: &[u8; 32],
    context: &[u8],
    nonce: &[u8; 24],
    aad: &[u8],
    value: &[u8],
) -> ProviderResult<Vec<u8>> {
    cipher(dek, salt, context)?
        .encrypt(nonce.into(), Payload { msg: value, aad })
        .map_err(|_| ErrorCategory::InternalFailure)
}

/// Authenticates the ciphertext and returns plaintext in a buffer that wipes on drop.
///
/// # Errors
///
/// Refuses a wrong key, header or tag.
pub fn open(
    dek: &SecretBytes,
    salt: &[u8; 32],
    context: &[u8],
    nonce: &[u8; 24],
    aad: &[u8],
    sealed: &[u8],
) -> ProviderResult<Zeroizing<Vec<u8>>> {
    cipher(dek, salt, context)?
        .decrypt(nonce.into(), Payload { msg: sealed, aad })
        .map(Zeroizing::new)
        .map_err(|_| ErrorCategory::InvalidEvidence)
}

#[cfg(test)]
mod tests;
