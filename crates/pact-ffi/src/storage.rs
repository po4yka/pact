// SPDX-License-Identifier: MPL-2.0

//! The platform secure storage across the FFI (`docs/ARCHITECTURE.md`
//! §15.2, §15.3).
//!
//! Swift and Kotlin implement [`SecureStorageProvider`]. The core wraps the
//! implementation in [`ForeignSecureStorage`], which implements
//! [`pact_crypto::provider::PlatformSecureStorage`].
//!
//! The method names have the suffix `_item`, because `open` is a keyword in
//! Swift and the generated Swift code escapes it.
//!
//! A secret crosses the FFI as a byte buffer in two places: the argument of
//! `protect_item` and the result of `open_item`. `UniFFI` copies such a buffer into a
//! `RustBuffer` and into a native `Data` or `ByteArray` value, and it does not
//! clear these copies. The core clears its own [`SecretBytes`] only
//! (`docs/ARCHITECTURE.md` §15.7).

use std::panic::AssertUnwindSafe;
use std::sync::Arc;

use pact_crypto::provider::{PlatformSecureStorage, ProviderResult};
use pact_crypto::secret::SecretBytes;
use pact_crypto::secure_storage;

use crate::boundary::guard;
use crate::error::PactError;

/// A secret that the platform secure storage keeps. The native adapter maps
/// each item to a fixed name.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum SecretItem {
    /// The vault DEK.
    VaultDekA,
    /// The item of the storage probe. It holds a fixed value that is not
    /// secret.
    StorageProbe,
    /// The second vault DEK slot.
    VaultDekB,
    /// The first X-Wing recipient seed slot.
    RecipientSeedA,
    /// The second X-Wing recipient seed slot.
    RecipientSeedB,
    /// The vault rollback anchor of an odd manifest version. It is not
    /// secret.
    VaultAnchorA,
    /// The vault rollback anchor of an even manifest version.
    VaultAnchorB,
}

/// The access policy of an item (`docs/ARCHITECTURE.md` §13.3, §14.3).
///
/// Each policy also binds the item to this device, needs a set device
/// passcode, and needs an unlocked device.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum AccessPolicy {
    /// Each use needs a strong biometric or the device passcode.
    UserPresence,
    /// Each use needs a strong biometric of the current enrolled set. The
    /// adapters reject it as an unsupported capability.
    CurrentBiometry,
    /// Each use needs only an unlocked device; no prompt shows. The vault
    /// rollback anchor uses it.
    UnlockedDevice,
}

/// Where the platform keeps the protection of an item, as the native adapter
/// reports it. It is not verified hardware attestation.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum ProtectionLevel {
    /// An Android Keystore key in a `StrongBox` secure element.
    StrongBox,
    /// An Android Keystore key in the trusted execution environment.
    TrustedEnvironment,
    /// An item of the iOS data protection Keychain.
    Keychain,
    /// A key that only software protects. The core rejects it.
    Software,
}

/// The native secure storage: Keychain on iOS, Keystore on Android.
///
/// Each method can show a system prompt and block the calling thread until
/// the user answers. The core calls it from the thread of an exported call and
/// holds no lock during the call. An error is a rejection: the adapter does
/// not fall back to weaker protection (`AGENTS.md`, invariant 3).
#[uniffi::export(with_foreign)]
pub trait SecureStorageProvider: Send + Sync {
    /// Reports slot occupancy from metadata. Never opens a secret or shows a prompt.
    ///
    /// # Errors
    ///
    /// Returns a storage error when the result is uncertain.
    fn contains_item(&self, item: SecretItem) -> Result<bool, PactError>;
    /// Keeps `secret` as `item` with `policy`, and returns the protection
    /// level. The adapter does not replace an item that exists.
    ///
    /// # Errors
    ///
    /// `UnsupportedCapability`, `Cancelled`, `Locked`, or `StorageFailure`.
    /// No new item exists after an error. An item that existed before stays.
    fn protect_item(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: Vec<u8>,
    ) -> Result<ProtectionLevel, PactError>;

    /// Opens `item` with `policy`. Returns `None` if the item does not exist.
    ///
    /// # Errors
    ///
    /// `UnsupportedCapability`, `Cancelled`, `Locked`, or `StorageFailure`. A
    /// stored policy that is not `policy` is `StorageFailure`.
    fn open_item(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
    ) -> Result<Option<Vec<u8>>, PactError>;

    /// Deletes `item`. The delete of a missing item succeeds.
    ///
    /// # Errors
    ///
    /// `StorageFailure` if the platform failed.
    fn delete_item(&self, item: SecretItem) -> Result<(), PactError>;
}

/// The core side of a native [`SecureStorageProvider`].
pub(crate) struct ForeignSecureStorage {
    provider: Arc<dyn SecureStorageProvider>,
}

impl ForeignSecureStorage {
    pub(crate) fn new(provider: Arc<dyn SecureStorageProvider>) -> Self {
        Self { provider }
    }
}

impl PlatformSecureStorage for ForeignSecureStorage {
    fn contains(&self, item: secure_storage::SecretItem) -> ProviderResult<bool> {
        self.provider
            .contains_item(item.into())
            .map_err(PactError::category)
    }
    fn protect(
        &self,
        item: secure_storage::SecretItem,
        policy: secure_storage::AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<secure_storage::ProtectionLevel> {
        // UniFFI takes the buffer by value; this copy is the one that crosses
        // the FFI.
        let level = self
            .provider
            .protect_item(item.into(), policy.into(), secret.expose_secret().to_vec())
            .map_err(PactError::category)?;
        Ok(level.into())
    }

    fn open(
        &self,
        item: secure_storage::SecretItem,
        policy: secure_storage::AccessPolicy,
    ) -> ProviderResult<Option<SecretBytes>> {
        let opened = self
            .provider
            .open_item(item.into(), policy.into())
            .map_err(PactError::category)?;
        // The size limit applies before the core uses the bytes
        // (`docs/CRYPTOGRAPHY.md` §5.3).
        opened.map(SecretBytes::from_vec).transpose()
    }

    fn delete(&self, item: secure_storage::SecretItem) -> ProviderResult<()> {
        self.provider
            .delete_item(item.into())
            .map_err(PactError::category)
    }
}

/// Checks that the native secure storage works with `policy`, and returns
/// the protection level that the platform reports
/// (`docs/CRYPTOGRAPHY.md` §4.2).
///
/// The probe keeps a fixed value that is not secret under
/// [`SecretItem::StorageProbe`], opens it, compares it, and deletes it. It
/// does not touch the other items. With [`AccessPolicy::UserPresence`], the
/// probe can show two system prompts. Call it from a background thread.
///
/// # Errors
///
/// The error of the provider. `UnsupportedCapability` if the platform
/// reports software protection. `StorageFailure` if a step gives a wrong
/// result.
#[uniffi::export]
pub fn probe_secure_storage(
    provider: Arc<dyn SecureStorageProvider>,
    policy: AccessPolicy,
) -> Result<ProtectionLevel, PactError> {
    // After a panic, the core does not use `provider` again: the call
    // returns an internal failure and drops the wrapper.
    guard(AssertUnwindSafe(move || {
        let storage = ForeignSecureStorage::new(provider);
        secure_storage::probe(&storage, policy.into())
            .map(ProtectionLevel::from)
            .map_err(PactError::from)
    }))
}

impl From<secure_storage::SecretItem> for SecretItem {
    fn from(item: secure_storage::SecretItem) -> Self {
        match item {
            secure_storage::SecretItem::VaultDekA => Self::VaultDekA,
            secure_storage::SecretItem::VaultDekB => Self::VaultDekB,
            secure_storage::SecretItem::RecipientSeedA => Self::RecipientSeedA,
            secure_storage::SecretItem::RecipientSeedB => Self::RecipientSeedB,
            secure_storage::SecretItem::StorageProbe => Self::StorageProbe,
            secure_storage::SecretItem::VaultAnchorA => Self::VaultAnchorA,
            secure_storage::SecretItem::VaultAnchorB => Self::VaultAnchorB,
        }
    }
}

impl From<secure_storage::AccessPolicy> for AccessPolicy {
    fn from(policy: secure_storage::AccessPolicy) -> Self {
        match policy {
            secure_storage::AccessPolicy::UserPresence => Self::UserPresence,
            secure_storage::AccessPolicy::CurrentBiometry => Self::CurrentBiometry,
            secure_storage::AccessPolicy::UnlockedDevice => Self::UnlockedDevice,
        }
    }
}

impl From<AccessPolicy> for secure_storage::AccessPolicy {
    fn from(policy: AccessPolicy) -> Self {
        match policy {
            AccessPolicy::UserPresence => Self::UserPresence,
            AccessPolicy::CurrentBiometry => Self::CurrentBiometry,
            AccessPolicy::UnlockedDevice => Self::UnlockedDevice,
        }
    }
}

impl From<ProtectionLevel> for secure_storage::ProtectionLevel {
    fn from(level: ProtectionLevel) -> Self {
        match level {
            ProtectionLevel::StrongBox => Self::StrongBox,
            ProtectionLevel::TrustedEnvironment => Self::TrustedEnvironment,
            ProtectionLevel::Keychain => Self::Keychain,
            ProtectionLevel::Software => Self::Software,
        }
    }
}

impl From<secure_storage::ProtectionLevel> for ProtectionLevel {
    fn from(level: secure_storage::ProtectionLevel) -> Self {
        match level {
            secure_storage::ProtectionLevel::StrongBox => Self::StrongBox,
            secure_storage::ProtectionLevel::TrustedEnvironment => Self::TrustedEnvironment,
            secure_storage::ProtectionLevel::Keychain => Self::Keychain,
            secure_storage::ProtectionLevel::Software => Self::Software,
        }
    }
}

#[cfg(test)]
mod tests;
