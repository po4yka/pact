// SPDX-License-Identifier: MPL-2.0

//! The secret buffer type of the core (`INVARIANTS.md`, invariant 10;
//! `docs/ARCHITECTURE.md` §15.7).

use p256::elliptic_curve::ctutils::CtEq;
use pact_types::ErrorCategory;
use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

/// A byte string that is a secret, for example the vault DEK.
///
/// Rules of the type:
///
/// - It has no `Debug`, `Display`, `Clone`, `PartialEq`, or serialization,
///   so a secret cannot go into a log, a format string, a copy, or a
///   comparison that is not constant time by accident.
/// - The buffer does not grow, so it is never reallocated and no earlier
///   copy stays on the heap from a reallocation.
/// - [`Zeroize::zeroize`] clears the buffer explicitly. The destructor also
///   clears it. The clear covers the full capacity of the buffer.
///
/// The type reduces risk. It does not prove that no copy of the secret is in
/// memory: the compiler, the FFI bindings, and the platform can make copies
/// (`docs/ARCHITECTURE.md` §15.7).
pub struct SecretBytes {
    bytes: Zeroizing<Vec<u8>>,
}

impl SecretBytes {
    /// General buffer limit. Platform storage requires exactly 32 bytes.
    pub const MAX_LEN: usize = 1024;

    /// Takes ownership of `bytes` without a copy.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] if `bytes` is empty or longer
    /// than [`Self::MAX_LEN`]. The function clears `bytes` before it returns
    /// the error.
    pub fn from_vec(bytes: Vec<u8>) -> Result<Self, ErrorCategory> {
        let bytes = Zeroizing::new(bytes);
        if bytes.is_empty() || bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self { bytes })
    }

    /// Returns a secret of `len` zero bytes. The caller fills it in place
    /// through [`Self::expose_secret_mut`], for example from the entropy
    /// provider, so the secret is not copied.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] if `len` is zero or more
    /// than [`Self::MAX_LEN`].
    pub fn zeroed(len: usize) -> Result<Self, ErrorCategory> {
        if len == 0 || len > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self {
            bytes: Zeroizing::new(vec![0; len]),
        })
    }

    /// Gives read access to the secret bytes.
    ///
    /// The name makes each access visible in a review.
    #[must_use]
    pub fn expose_secret(&self) -> &[u8] {
        &self.bytes
    }

    /// Gives write access to the secret bytes. The length does not change.
    #[must_use]
    pub fn expose_secret_mut(&mut self) -> &mut [u8] {
        &mut self.bytes
    }

    /// Compares the secret with other bytes. The time of the comparison does
    /// not depend on the content, only on the lengths.
    #[must_use]
    pub fn matches(&self, other: &[u8]) -> bool {
        self.bytes.as_slice().ct_eq(other).to_bool()
    }

    /// The length of the secret in bytes. The length is not secret.
    #[must_use]
    pub fn len(&self) -> usize {
        self.bytes.len()
    }

    /// Returns `true` after [`Zeroize::zeroize`]. A secret that a
    /// constructor returned is never empty.
    #[must_use]
    pub fn is_empty(&self) -> bool {
        self.bytes.is_empty()
    }
}

impl Zeroize for SecretBytes {
    /// Clears the full buffer and makes the secret empty.
    fn zeroize(&mut self) {
        self.bytes.zeroize();
    }
}

impl ZeroizeOnDrop for SecretBytes {}

#[cfg(test)]
mod tests;
