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
//! Only a one-use transfer number crosses the generated callback boundary.

mod transfer;

use std::panic::AssertUnwindSafe;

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
#[uniffi::export(callback_interface)]
pub trait SecureStorageProvider: Send + Sync {
    /// Reports slot occupancy from metadata. Never opens a secret or shows a prompt.
    ///
    /// # Errors
    ///
    /// Returns a storage error when the result is uncertain.
    fn contains_item(&self, item: SecretItem) -> Result<bool, PactError>;
    /// Reads `transfer` once and keeps its secret as `item` with `policy`, and returns the protection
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
        transfer: u64,
    ) -> Result<ProtectionLevel, PactError>;

    /// Supplies `transfer` once on success. Returns false only for a missing item.
    ///
    /// # Errors
    ///
    /// `UnsupportedCapability`, `Cancelled`, `Locked`, or `StorageFailure`. A
    /// stored policy that is not `policy` is `StorageFailure`.
    fn open_item(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        transfer: u64,
    ) -> Result<bool, PactError>;

    /// Deletes `item`. The delete of a missing item succeeds.
    ///
    /// # Errors
    ///
    /// `StorageFailure` if the platform failed.
    fn delete_item(&self, item: SecretItem) -> Result<(), PactError>;
}

/// The core side of a native [`SecureStorageProvider`].
pub(crate) struct ForeignSecureStorage {
    provider: Box<dyn SecureStorageProvider>,
}

impl ForeignSecureStorage {
    pub(crate) fn new(provider: Box<dyn SecureStorageProvider>) -> Self {
        Self { provider }
    }
}

impl PlatformSecureStorage for ForeignSecureStorage {
    fn contains(&self, item: secure_storage::SecretItem) -> ProviderResult<bool> {
        self.provider
            .contains_item(item.into())
            .map_err(PactError::provider_category)
    }
    fn protect(
        &self,
        item: secure_storage::SecretItem,
        policy: secure_storage::AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<secure_storage::ProtectionLevel> {
        transfer::protect(item, secret, |id| {
            self.provider.protect_item(item.into(), policy.into(), id)
        })
        .map(Into::into)
        .map_err(PactError::provider_category)
    }

    fn open(
        &self,
        item: secure_storage::SecretItem,
        policy: secure_storage::AccessPolicy,
    ) -> ProviderResult<Option<SecretBytes>> {
        transfer::open(item, |id| {
            self.provider.open_item(item.into(), policy.into(), id)
        })
        .map_err(PactError::provider_category)
    }

    fn delete(&self, item: secure_storage::SecretItem) -> ProviderResult<()> {
        self.provider
            .delete_item(item.into())
            .map_err(PactError::provider_category)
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
    provider: Box<dyn SecureStorageProvider>,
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

/// The exact length of the value of one item, in bytes.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Record)]
pub struct SecretItemLength {
    /// The item.
    pub item: SecretItem,
    /// The length that each slot transfer of the item requires.
    pub byte_count: u32,
}

/// Returns the exact length of the value of each item. The native adapters
/// read the lengths here, so they do not keep a copy of them.
///
/// # Errors
///
/// Returns [`PactError::InternalFailure`] if the core fails internally.
#[uniffi::export]
pub fn secret_item_lengths() -> Result<Vec<SecretItemLength>, PactError> {
    use secure_storage::SecretItem as Item;
    guard(|| {
        [
            Item::VaultDekA,
            Item::StorageProbe,
            Item::VaultDekB,
            Item::RecipientSeedA,
            Item::RecipientSeedB,
            Item::VaultAnchorA,
            Item::VaultAnchorB,
        ]
        .into_iter()
        .map(|item| {
            Ok(SecretItemLength {
                item: item.into(),
                byte_count: u32::try_from(item.value_len())
                    .map_err(|_| PactError::InternalFailure)?,
            })
        })
        .collect()
    })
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
