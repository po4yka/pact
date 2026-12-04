// SPDX-License-Identifier: MPL-2.0

//! The items, access policies, and checked operations of the platform secure
//! storage (`docs/ARCHITECTURE.md` §10.1, §13.3, §14.3).
//!
//! [`PlatformSecureStorage`] is the raw native interface. The core calls it
//! only through [`CheckedStorage`] and [`probe`], which apply the decisions of
//! the core to the results of the provider.

use std::sync::Arc;

use pact_types::ErrorCategory;

use crate::provider::{PlatformSecureStorage, ProviderResult};
use crate::secret::SecretBytes;

/// A secret that the platform secure storage keeps.
///
/// The set is closed. A native adapter maps each item to a fixed name; no
/// item name comes from text.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum SecretItem {
    /// The vault DEK (`docs/CRYPTOGRAPHY.md` §4.1, §9).
    VaultDekA,
    /// The item of [`probe`]. It holds a fixed value that is not secret.
    StorageProbe,
    /// The second vault DEK slot.
    VaultDekB,
    /// The first X-Wing recipient seed slot.
    RecipientSeedA,
    /// The second X-Wing recipient seed slot.
    RecipientSeedB,
    /// The vault rollback anchor of an odd manifest version
    /// (`docs/VAULT-AND-ARCHIVE.md`, Rollback anchor). It is not secret.
    VaultAnchorA,
    /// The vault rollback anchor of an even manifest version.
    VaultAnchorB,
}

impl SecretItem {
    /// The exact length of the value of the item.
    #[must_use]
    pub const fn value_len(self) -> usize {
        match self {
            Self::VaultAnchorA | Self::VaultAnchorB => ANCHOR_BYTES,
            Self::VaultDekA
            | Self::VaultDekB
            | Self::RecipientSeedA
            | Self::RecipientSeedB
            | Self::StorageProbe => ITEM_BYTES,
        }
    }

    /// Returns `true` if the core keeps the item with `policy`. The policy of
    /// each item is fixed, so an error of the core cannot store a DEK without
    /// user presence. The probe accepts each supported policy.
    #[must_use]
    pub const fn accepts(self, policy: AccessPolicy) -> bool {
        match self {
            Self::VaultAnchorA | Self::VaultAnchorB => {
                matches!(policy, AccessPolicy::UnlockedDevice)
            }
            Self::VaultDekA | Self::VaultDekB | Self::RecipientSeedA | Self::RecipientSeedB => {
                matches!(policy, AccessPolicy::UserPresence)
            }
            Self::StorageProbe => policy.is_supported(),
        }
    }
}

/// The access policy of an item (`docs/ARCHITECTURE.md` §13.3, §14.3).
///
/// Each policy also binds the item to this device, needs a set device
/// passcode, and needs an unlocked device. The adapter stores the policy with
/// the item. An open with a different policy is a rejection.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum AccessPolicy {
    /// Each use needs user presence: a strong biometric **or** the device
    /// passcode. iOS: `SecAccessControl` `.userPresence`. Android: a
    /// Keystore key with authorization for each use, opened through the
    /// system biometric prompt with a `CryptoObject`. This is the policy of
    /// the vault DEK.
    UserPresence,
    /// Each use needs a strong biometric of the current enrolled set. A
    /// change of the set makes the item unusable. The adapters do not
    /// implement this policy yet: it is rejected as an unsupported
    /// capability.
    CurrentBiometry,
    /// Each use needs only an unlocked device; no prompt shows. iOS:
    /// `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly` without an access
    /// control flag. Android: a Keystore key with `setUnlockedDeviceRequired`
    /// and without user authentication. This is the policy of the vault
    /// rollback anchor, which is not secret.
    UnlockedDevice,
}

impl AccessPolicy {
    /// Returns `true` if the core uses this policy. The core rejects each
    /// other policy before it calls a provider, so no platform can accept it
    /// alone.
    #[must_use]
    pub const fn is_supported(self) -> bool {
        match self {
            Self::UserPresence | Self::UnlockedDevice => true,
            Self::CurrentBiometry => false,
        }
    }
}

/// Where the platform keeps the protection of an item, as the native adapter
/// reports it (`docs/CRYPTOGRAPHY.md` §4.3).
///
/// The report comes from the platform API. It is not verified hardware
/// attestation.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ProtectionLevel {
    /// An Android Keystore key in a `StrongBox` secure element.
    StrongBox,
    /// An Android Keystore key in the trusted execution environment.
    TrustedEnvironment,
    /// An item of the iOS data protection Keychain. On a device, its class
    /// key depends on the Secure Enclave and the passcode.
    Keychain,
    /// A key that only software protects.
    Software,
}

impl ProtectionLevel {
    /// Returns `true` if the core accepts this protection for a secret.
    ///
    /// Software protection is a rejection: the core does not keep a secret
    /// with weaker protection than the platform promises
    /// (`AGENTS.md`, invariant 3).
    #[must_use]
    pub const fn is_accepted(self) -> bool {
        match self {
            Self::StrongBox | Self::TrustedEnvironment | Self::Keychain => true,
            Self::Software => false,
        }
    }
}

/// The DEK, X-Wing seed and public probe each have 32 bytes.
pub const ITEM_BYTES: usize = 32;

/// The rollback anchor: an 8-byte manifest version and a SHA-512 digest.
pub const ANCHOR_BYTES: usize = 72;

/// The fixed value of [`SecretItem::StorageProbe`]. It is not a secret.
const PROBE_VALUE: [u8; ITEM_BYTES] = *b"Pact/SecureStorageProbe/1\0\0\0\0\0\0\0";

/// The platform secure storage behind the checks of the core.
///
/// The vault receives and keeps this type, not the raw
/// [`PlatformSecureStorage`]. It has no
/// operation that skips the policy check, the item length check, or the check
/// of the reported protection level.
pub struct CheckedStorage(Arc<dyn PlatformSecureStorage>);

impl CheckedStorage {
    /// Wraps the provider of the platform.
    #[must_use]
    pub fn new(storage: Arc<dyn PlatformSecureStorage>) -> Self {
        Self(storage)
    }

    /// Returns `true` if `item` exists. It reads no secret and requests no
    /// user presence.
    ///
    /// # Errors
    ///
    /// Returns the error of the provider.
    pub fn contains(&self, item: SecretItem) -> ProviderResult<bool> {
        self.0.contains(item)
    }

    /// Protects `secret` as `item` with `policy`, and checks the reported
    /// protection.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::UnsupportedCapability`] for a policy that
    /// [`SecretItem::accepts`] rejects, and [`ErrorCategory::MalformedInput`]
    /// for a secret whose length is not [`SecretItem::value_len`], each without
    /// a provider call. Returns the error of the provider.
    /// Returns [`ErrorCategory::UnsupportedCapability`] if the provider
    /// reports a protection that [`ProtectionLevel::is_accepted`] rejects. If
    /// removal of that item fails, returns the cleanup error.
    pub fn protect(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        protect(self.0.as_ref(), item, policy, secret)
    }

    /// Opens `item` with `policy`. Returns `None` if the item does not exist.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::UnsupportedCapability`] for a policy that
    /// [`SecretItem::accepts`] rejects, without a provider call, and the error
    /// of the provider. Returns [`ErrorCategory::StorageFailure`] for an opened
    /// value whose length is not [`SecretItem::value_len`].
    pub fn open(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
    ) -> ProviderResult<Option<SecretBytes>> {
        open(self.0.as_ref(), item, policy)
    }

    /// Deletes `item`. A delete of an item that does not exist succeeds.
    ///
    /// # Errors
    ///
    /// Returns the error of the provider. The item can then still exist.
    pub fn delete(&self, item: SecretItem) -> ProviderResult<()> {
        self.0.delete(item)
    }
}

fn protect(
    storage: &dyn PlatformSecureStorage,
    item: SecretItem,
    policy: AccessPolicy,
    secret: &SecretBytes,
) -> ProviderResult<ProtectionLevel> {
    require_supported(item, policy)?;
    if secret.len() != item.value_len() {
        return Err(ErrorCategory::MalformedInput);
    }
    let level = storage.protect(item, policy, secret)?;
    if level.is_accepted() {
        Ok(level)
    } else {
        // A provider that reports success with a rejected level broke its contract.
        storage.delete(item)?;
        Err(ErrorCategory::UnsupportedCapability)
    }
}

fn open(
    storage: &dyn PlatformSecureStorage,
    item: SecretItem,
    policy: AccessPolicy,
) -> ProviderResult<Option<SecretBytes>> {
    require_supported(item, policy)?;
    let opened = storage.open(item, policy)?;
    if opened
        .as_ref()
        .is_some_and(|secret| secret.len() != item.value_len())
    {
        return Err(ErrorCategory::StorageFailure);
    }
    Ok(opened)
}

fn require_supported(item: SecretItem, policy: AccessPolicy) -> ProviderResult<()> {
    if item.accepts(policy) {
        Ok(())
    } else {
        Err(ErrorCategory::UnsupportedCapability)
    }
}

/// Checks that the platform secure storage works with `policy`
/// (`docs/CRYPTOGRAPHY.md` §4.2, `probe_exact_crypto_capabilities`).
///
/// The probe deletes a leftover probe item, protects a fixed value that is
/// not secret, opens it, compares it, deletes it, and checks that an open
/// finds no item. With [`AccessPolicy::UserPresence`], the protect and the
/// open can each show a system prompt.
///
/// # Errors
///
/// Returns the error of the provider, the error of
/// [`CheckedStorage::protect`], or
/// [`ErrorCategory::StorageFailure`] if a step gives a wrong result.
pub fn probe(
    storage: &dyn PlatformSecureStorage,
    policy: AccessPolicy,
) -> ProviderResult<ProtectionLevel> {
    let item = SecretItem::StorageProbe;
    require_supported(item, policy)?;
    storage.delete(item)?;
    let probe_value = SecretBytes::from_vec(PROBE_VALUE.to_vec())?;
    let level = protect(storage, item, policy, &probe_value)?;
    let opened = open(storage, item, policy);
    // The probe item is deleted also when the open failed.
    let deleted = storage.delete(item);
    let opened = opened?;
    deleted?;
    // The value is not secret, so the comparison does not need to be
    // constant time.
    let matches = opened.is_some_and(|value| value.expose_secret() == PROBE_VALUE);
    if !matches {
        return Err(ErrorCategory::StorageFailure);
    }
    if open(storage, item, policy)?.is_some() {
        return Err(ErrorCategory::StorageFailure);
    }
    Ok(level)
}

#[cfg(test)]
mod tests;
