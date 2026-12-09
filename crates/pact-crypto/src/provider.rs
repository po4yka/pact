// SPDX-License-Identifier: MPL-2.0

//! The native provider interfaces (`docs/ARCHITECTURE.md` §15.2).
//!
//! Swift and Kotlin implement these interfaces with platform APIs. Only
//! [`PlatformSecureStorage`] crosses the FFI at this time: `pact-ffi` exports
//! it as the foreign trait `SecureStorageProvider`.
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
    Challenge, ErrorCategory, KeyHandle, KeyPurpose, MonotonicTime, OperationToken,
    RoutingReference, UtcTime,
};

use crate::secret::SecretBytes;
use crate::secure_storage::{AccessPolicy, ProtectionLevel, SecretItem};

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

/// Access to the selected system protection of secrets: Keychain or Keystore
/// (`docs/ARCHITECTURE.md` §13.3, §14.3).
///
/// The core calls this interface only through the checked operations of
/// [`crate::secure_storage::CheckedStorage`] and
/// [`crate::secure_storage::probe`]. A call can show a system prompt and can
/// block the calling thread until the user answers, so the core holds no lock
/// during a call (`docs/ARCHITECTURE.md` §15.4).
pub trait PlatformSecureStorage: Send + Sync {
    /// Checks slot metadata without reading its secret or requesting user presence.
    ///
    /// # Errors
    ///
    /// Returns a storage error if the device cannot establish occupancy.
    fn contains(&self, item: SecretItem) -> ProviderResult<bool>;
    /// Keeps `secret` as `item`, with the access `policy`.
    ///
    /// The provider does not replace an item that exists: the caller deletes
    /// it first. The provider stores the policy with the item. Before it uses
    /// the secret, it must verify that the key enforces the required protection.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::UnsupportedCapability`]: the device does not
    ///   support `policy`, for example because no device passcode is set.
    /// - [`ErrorCategory::Cancelled`]: the user did not complete a system
    ///   prompt.
    /// - [`ErrorCategory::Locked`]: the device is locked.
    /// - [`ErrorCategory::StorageFailure`]: the item exists, or the platform
    ///   failed.
    ///
    /// No new item exists after an error. An item that existed before stays.
    fn protect(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel>;

    /// Opens `item` with the access `policy`.
    ///
    /// Returns `None` if the item does not exist. The core then sees a loss
    /// of state and does not create a new item silently
    /// (`docs/ARCHITECTURE.md` §10.2).
    ///
    /// # Errors
    ///
    /// The categories of [`Self::protect`]. A stored policy that is not
    /// `policy`, or an item that the platform invalidated, is
    /// [`ErrorCategory::StorageFailure`].
    fn open(&self, item: SecretItem, policy: AccessPolicy) -> ProviderResult<Option<SecretBytes>>;

    /// Deletes `item`. A delete of an item that does not exist succeeds.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::StorageFailure`] if the platform failed. The
    /// item can then still exist.
    fn delete(&self, item: SecretItem) -> ProviderResult<()>;
}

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

/// Draws a new public routing reference. The route store must reserve it
/// uniquely before it publishes the reference in an authenticated exchange.
///
/// # Errors
///
/// Returns the entropy provider's error. No reference is issued after a
/// partial or failed fill.
pub fn new_routing_reference(entropy: &dyn EntropyProvider) -> ProviderResult<RoutingReference> {
    let mut bytes = [0; RoutingReference::LEN];
    entropy.fill(&mut bytes)?;
    Ok(RoutingReference::from_bytes(bytes))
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
/// the operation and is not replaced by a weaker one (`INVARIANTS.md`,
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

impl PlatformSecureStorage for Unsupported {
    fn contains(&self, _item: SecretItem) -> ProviderResult<bool> {
        Err(ErrorCategory::UnsupportedCapability)
    }
    fn protect(
        &self,
        _item: SecretItem,
        _policy: AccessPolicy,
        _secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        Err(ErrorCategory::UnsupportedCapability)
    }

    fn open(
        &self,
        _item: SecretItem,
        _policy: AccessPolicy,
    ) -> ProviderResult<Option<SecretBytes>> {
        Err(ErrorCategory::UnsupportedCapability)
    }

    fn delete(&self, _item: SecretItem) -> ProviderResult<()> {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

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
mod tests;
