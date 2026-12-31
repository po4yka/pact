// SPDX-License-Identifier: MPL-2.0

//! The native callback of the trial path.

use crate::error::Result;

/// Candidate of ADR-038, for debug and trial builds only. The public keys of
/// one signing key of the device: an ECDSA P-256 key in SEC1 form and an
/// ML-DSA-87 key.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialPublicKeys {
    /// The uncompressed SEC1 point of the P-256 key (65 bytes).
    pub classic: Vec<u8>,
    /// The encoded ML-DSA-87 key (2592 bytes).
    pub quantum: Vec<u8>,
}

/// Candidate of ADR-038, for debug and trial builds only. The two clock
/// readings of the device.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialClock {
    /// The monotonic time in milliseconds.
    pub elapsed_millis: u64,
    /// The wall-clock time in milliseconds since the Unix epoch.
    pub utc_millis: u64,
}

/// Candidate of ADR-038, for debug and trial builds only. The position of a
/// signature in the authorization prompts of an operation. With one prompt,
/// both signatures have the step 1 of 1.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Record)]
pub struct TrialStep {
    /// The position, from 1.
    pub position: u8,
    /// The number of authorizations of the operation.
    pub total: u8,
}

/// Candidate of ADR-038, for debug and trial builds only. The native side of
/// the trial path. The native side holds the signing keys. The Rust side
/// never sees a private signing key.
#[uniffi::export(callback_interface)]
pub trait TrialNative: Send + Sync {
    /// Returns the public approval keys of the device.
    ///
    /// # Errors
    ///
    /// `Unavailable` when the device cannot give the keys.
    fn keys(&self) -> Result<TrialPublicKeys>;
    /// Returns the public management keys of the device. They differ from the
    /// approval keys.
    ///
    /// # Errors
    ///
    /// `Unavailable` when the device cannot give the keys.
    fn management_keys(&self) -> Result<TrialPublicKeys>;
    /// Signs a message with the classic approval key. The result is a DER
    /// ECDSA signature.
    ///
    /// # Errors
    ///
    /// `Cancelled` when the user cancels. `Unavailable` when the key fails.
    fn sign_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>>;
    /// Signs a message with the quantum approval key.
    ///
    /// # Errors
    ///
    /// `Cancelled` when the user cancels. `Unavailable` when the key fails.
    fn sign_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>>;
    /// Returns the public keys of the biometric approval key of ADR-054, or
    /// nothing when the user did not turn it on or it ended. A pairing sends
    /// these keys to the contact.
    ///
    /// # Errors
    ///
    /// `Unavailable` when the device cannot tell.
    fn biometric_keys(&self) -> Result<Option<TrialPublicKeys>>;
    /// Signs a message with the classic biometric approval key, which only a
    /// biometric of the current set can use. The result is a DER ECDSA
    /// signature.
    ///
    /// # Errors
    ///
    /// `Cancelled` when the user cancels. `Unavailable` when the key fails.
    fn sign_biometric_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>>;
    /// Signs a message with the quantum biometric approval key.
    ///
    /// # Errors
    ///
    /// `Cancelled` when the user cancels. `Unavailable` when the key fails.
    fn sign_biometric_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>>;
    /// Returns the clock readings of the device.
    ///
    /// # Errors
    ///
    /// `Unavailable` when the clock fails.
    fn clock(&self) -> Result<TrialClock>;
}
