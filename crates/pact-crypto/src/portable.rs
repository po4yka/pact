// SPDX-License-Identifier: MPL-2.0

//! One-use keys for the recovery file and the foreground radio transfer.

use crate::{
    provider::{EntropyProvider, ProviderResult},
    secret::SecretBytes,
    vault::SystemEntropy,
};
use chacha20poly1305::{
    XChaCha20Poly1305,
    aead::{Aead, KeyInit, Payload},
};
use pact_types::ErrorCategory::{InternalFailure, InvalidEvidence, MalformedInput};
use zeroize::Zeroizing;

/// Makes an independent random 256-bit key.
///
/// # Errors
/// Refuses to export anything if OS entropy fails.
pub fn generate() -> ProviderResult<SecretBytes> {
    let mut key = SecretBytes::zeroed(32)?;
    SystemEntropy.fill(key.expose_secret_mut())?;
    Ok(key)
}

/// Canonical presentation for separate delivery to the user.
///
/// # Errors
/// Rejects the wrong key size.
pub fn present(key: &SecretBytes) -> ProviderResult<String> {
    use std::fmt::Write;
    if key.len() != 32 {
        return Err(MalformedInput);
    }
    let mut text = String::with_capacity(64);
    for byte in key.expose_secret() {
        write!(text, "{byte:02x}").map_err(|_| InternalFailure)?;
    }
    Ok(text)
}

/// Parses exactly 64 lower-case hexadecimal digits.
///
/// # Errors
/// Rejects noncanonical input before a key is used.
pub fn parse(text: String) -> ProviderResult<SecretBytes> {
    let text = Zeroizing::new(text);
    if text.len() != 64 || !text.bytes().all(|b| matches!(b,b'0'..=b'9'|b'a'..=b'f')) {
        return Err(MalformedInput);
    }
    let mut key = SecretBytes::zeroed(32)?;
    for (out, pair) in key
        .expose_secret_mut()
        .iter_mut()
        .zip(text.as_bytes().as_chunks::<2>().0)
    {
        *out = u8::from_str_radix(std::str::from_utf8(pair).map_err(|_| MalformedInput)?, 16)
            .map_err(|_| MalformedInput)?;
    }
    Ok(key)
}

/// Seals one payload with a fresh nonce and authenticates its exact header.
///
/// # Errors
/// Rejects a wrong key size, entropy failure or encryption failure.
pub fn seal(
    key: &SecretBytes,
    header: impl FnOnce(&[u8; 24]) -> ProviderResult<Vec<u8>>,
    bytes: &[u8],
) -> ProviderResult<([u8; 24], Vec<u8>)> {
    let nonce = SystemEntropy::public_bytes()?;
    let cipher =
        XChaCha20Poly1305::new_from_slice(key.expose_secret()).map_err(|_| MalformedInput)?;
    let sealed = cipher
        .encrypt(
            (&nonce).into(),
            Payload {
                msg: bytes,
                aad: &header(&nonce)?,
            },
        )
        .map_err(|_| InternalFailure)?;
    Ok((nonce, sealed))
}

/// Opens an entire authenticated payload in a buffer that clears on drop.
///
/// # Errors
/// Rejects a wrong key, nonce, header or ciphertext.
pub fn open(
    key: &SecretBytes,
    nonce: &[u8; 24],
    header: &[u8],
    sealed: &[u8],
) -> ProviderResult<Zeroizing<Vec<u8>>> {
    XChaCha20Poly1305::new_from_slice(key.expose_secret())
        .map_err(|_| MalformedInput)?
        .decrypt(
            nonce.into(),
            Payload {
                msg: sealed,
                aad: header,
            },
        )
        .map(Zeroizing::new)
        .map_err(|_| InvalidEvidence)
}
