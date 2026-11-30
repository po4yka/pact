// SPDX-License-Identifier: MPL-2.0

//! The native provider interfaces (`docs/ARCHITECTURE.md` §15.2).
//!
//! Swift and Kotlin implement these interfaces with platform APIs. The
//! interfaces do not cross the FFI yet: `pact-ffi` does not export them.
//!
//! The methods are candidates. The provider design depends on open decisions
//! (`docs/ARCHITECTURE.md` §19: "Portable backend", "Hardware X-Wing",
//! "Hybrid signature", "Two auth-per-use operations", "Attestation",
//! "Local channel").
//!
//! Rules for each provider:
//!
//! - An error is a rejection. The caller does not try a weaker algorithm, a
//!   software key, or a different library (`docs/CRYPTOGRAPHY.md` §14.3).
//! - The core does not hold a lock during a call that can show a system
//!   prompt (`docs/ARCHITECTURE.md` §15.4).
//! - The core applies its size limit to each byte string that a provider
//!   returns, before it uses the bytes (`docs/CRYPTOGRAPHY.md` §5.3).

use pact_types::{
    Challenge, ErrorCategory, KeyHandle, KeyPurpose, MonotonicTime, OperationToken, UtcTime,
};

/// The result of a provider call.
pub type ProviderResult<T> = Result<T, ErrorCategory>;

/// What a native callback receives for one key operation
/// (`docs/ARCHITECTURE.md` §15.2).
///
/// The token contains each field of `docs/ARCHITECTURE.md` §15.4, with the
/// operation ID, the session generation, and the exact hash of the object.
/// The native adapter does not select the meaning of the action.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct KeyOperation {
    /// The token of the operation that needs the key.
    pub token: OperationToken,
    /// The key that the operation requires.
    pub key: KeyHandle,
    /// The purpose that the key is used for.
    pub purpose: KeyPurpose,
}

/// Opaque key handles, public keys, and operation results.
pub trait PlatformKeyProvider: Send + Sync {
    /// Returns the encoded public key of `key`.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. The key is not replaced by a
    /// different key.
    fn public_key(&self, key: KeyHandle) -> ProviderResult<Vec<u8>>;

    /// Signs the exact, immutable `to_be_signed` bytes with the key of
    /// `operation`.
    ///
    /// The hash in the token binds the call to the operation. It does not
    /// replace the message to sign.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. No signature exists after an
    /// error.
    fn sign(&self, operation: &KeyOperation, to_be_signed: &[u8]) -> ProviderResult<Vec<u8>>;
}

/// Completion of a specific system operation: the biometric prompt or the
/// device passcode.
pub trait UserAuthorizationProvider: Send + Sync {
    /// Asks the user to authorize the key use of `operation`.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. A dismissed prompt and a timeout
    /// are rejections.
    fn authorize(&self, operation: &KeyOperation) -> ProviderResult<()>;
}

/// Access to the selected system protection of secrets: Keychain or Keystore.
///
/// The interface has no method yet. Each method moves a secret, and the
/// secret buffer type of the core does not exist: it needs an approved
/// zeroization dependency (`AGENTS.md`, invariant 10).
// TODO(npochaev): add the protect and open operations together with the
// secret buffer type.
pub trait PlatformSecureStorage: Send + Sync {}

/// A change of the availability of protected data.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum LifecycleEvent {
    /// The device was locked.
    DeviceLocked,
    /// The protected data of the application cannot be read.
    ProtectedDataUnavailable,
    /// The protected data of the application can be read again.
    ProtectedDataAvailable,
}

/// Events of lock and protected data availability.
pub trait LifecycleProvider: Send + Sync {
    /// Returns the next event that the platform recorded, or `None` if no
    /// event waits.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. The core then treats the
    /// protected data as unavailable.
    fn next_event(&self) -> ProviderResult<Option<LifecycleEvent>>;
}

/// Monotonic time and, separately, UTC.
pub trait ClockProvider: Send + Sync {
    /// Reads the monotonic clock.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. No freshness decision is made
    /// without a reading.
    fn monotonic(&self) -> ProviderResult<MonotonicTime>;

    /// Reads the UTC wall clock.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure.
    fn utc(&self) -> ProviderResult<UtcTime>;
}

/// Random bytes from the system CSPRNG, or an explicit error.
pub trait EntropyProvider: Send + Sync {
    /// Fills all of `destination` with random bytes.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. The content of `destination` is
    /// then not random, and the operation stops (`docs/CRYPTOGRAPHY.md`
    /// §3.2).
    fn fill(&self, destination: &mut [u8]) -> ProviderResult<()>;
}

/// Delivery of ciphertext without trust in its content.
pub trait TransportProvider: Send + Sync {
    /// Gives the stored bytes of one capsule to the carrier.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. A success is not a proof that
    /// the recipient has the capsule.
    fn deliver(&self, capsule: &[u8]) -> ProviderResult<()>;
}

/// Bounded evidence with a challenge binding.
pub trait AttestationProvider: Send + Sync {
    /// Returns the platform evidence for `key`, bound to `challenge`.
    ///
    /// # Errors
    ///
    /// Returns the category of the failure. Missing evidence is never
    /// reported as verified hardware.
    fn attest(&self, key: KeyHandle, challenge: &Challenge) -> ProviderResult<Vec<u8>>;
}

/// The fail-closed provider.
///
/// Each call returns [`ErrorCategory::UnsupportedCapability`]. A component
/// that has no real provider uses this type, so a missing provider rejects
/// the operation and is not replaced by a weaker one (`AGENTS.md`,
/// invariant 3).
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Unsupported;

impl PlatformKeyProvider for Unsupported {
    fn public_key(&self, _key: KeyHandle) -> ProviderResult<Vec<u8>> {
        Err(ErrorCategory::UnsupportedCapability)
    }

    fn sign(&self, _operation: &KeyOperation, _to_be_signed: &[u8]) -> ProviderResult<Vec<u8>> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

impl UserAuthorizationProvider for Unsupported {
    fn authorize(&self, _operation: &KeyOperation) -> ProviderResult<()> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

impl PlatformSecureStorage for Unsupported {}

impl LifecycleProvider for Unsupported {
    fn next_event(&self) -> ProviderResult<Option<LifecycleEvent>> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

impl ClockProvider for Unsupported {
    fn monotonic(&self) -> ProviderResult<MonotonicTime> {
        Err(ErrorCategory::UnsupportedCapability)
    }

    fn utc(&self) -> ProviderResult<UtcTime> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

impl EntropyProvider for Unsupported {
    fn fill(&self, _destination: &mut [u8]) -> ProviderResult<()> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

impl TransportProvider for Unsupported {
    fn deliver(&self, _capsule: &[u8]) -> ProviderResult<()> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

impl AttestationProvider for Unsupported {
    fn attest(&self, _key: KeyHandle, _challenge: &Challenge) -> ProviderResult<Vec<u8>> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

#[cfg(test)]
mod tests {
    use pact_types::{
        CancellationGeneration, DeviceEpoch, OperationId, PayloadHash, PolicyVersion,
        SessionGeneration,
    };

    use super::*;

    const UNSUPPORTED: ErrorCategory = ErrorCategory::UnsupportedCapability;

    fn operation() -> KeyOperation {
        KeyOperation {
            token: OperationToken {
                operation_id: OperationId::from_bytes([1; 32]),
                session_generation: SessionGeneration::new(1),
                device_epoch: DeviceEpoch::new(1),
                policy_version: PolicyVersion::new(1),
                immutable_payload_hash: PayloadHash::from_bytes([2; 64]),
                cancellation_generation: CancellationGeneration::new(0),
            },
            key: KeyHandle::from_bytes([3; 32]),
            purpose: KeyPurpose::ApprovalSigning,
        }
    }

    #[test]
    fn the_key_provider_rejects_each_call() {
        let provider: &dyn PlatformKeyProvider = &Unsupported;
        assert_eq!(provider.public_key(operation().key), Err(UNSUPPORTED));
        assert_eq!(
            provider.sign(&operation(), b"to be signed"),
            Err(UNSUPPORTED)
        );
    }

    #[test]
    fn the_authorization_provider_does_not_authorize() {
        let provider: &dyn UserAuthorizationProvider = &Unsupported;
        assert_eq!(provider.authorize(&operation()), Err(UNSUPPORTED));
    }

    #[test]
    fn the_lifecycle_provider_reports_no_event() {
        let provider: &dyn LifecycleProvider = &Unsupported;
        assert_eq!(provider.next_event(), Err(UNSUPPORTED));
    }

    #[test]
    fn the_clock_provider_gives_no_reading() {
        let provider: &dyn ClockProvider = &Unsupported;
        assert_eq!(provider.monotonic(), Err(UNSUPPORTED));
        assert_eq!(provider.utc(), Err(UNSUPPORTED));
    }

    #[test]
    fn the_entropy_provider_does_not_change_the_buffer() {
        let provider: &dyn EntropyProvider = &Unsupported;
        let mut buffer = [0x5A_u8; 32];
        assert_eq!(provider.fill(&mut buffer), Err(UNSUPPORTED));
        assert_eq!(buffer, [0x5A_u8; 32]);
    }

    #[test]
    fn the_transport_provider_delivers_nothing() {
        let provider: &dyn TransportProvider = &Unsupported;
        assert_eq!(provider.deliver(b"capsule"), Err(UNSUPPORTED));
    }

    #[test]
    fn the_attestation_provider_gives_no_evidence() {
        let provider: &dyn AttestationProvider = &Unsupported;
        let challenge = Challenge::from_bytes([4; 32]);
        assert_eq!(
            provider.attest(operation().key, &challenge),
            Err(UNSUPPORTED)
        );
    }

    #[test]
    fn the_fail_closed_provider_is_a_secure_storage_provider() {
        fn accept(_provider: &dyn PlatformSecureStorage) {}
        accept(&Unsupported);
    }
}
