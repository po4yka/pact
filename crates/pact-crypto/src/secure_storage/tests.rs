// SPDX-License-Identifier: MPL-2.0

use std::sync::{Arc, Mutex};

use pact_types::ErrorCategory;

use super::*;

/// A storage in memory with the contract of [`PlatformSecureStorage`] and
/// injected faults.
struct FakeStorage {
    items: Mutex<Vec<(SecretItem, AccessPolicy, Vec<u8>)>>,
    level: ProtectionLevel,
    /// Each open returns this value in place of the stored one.
    open_override: Option<Vec<u8>>,
    delete_error: Option<ErrorCategory>,
    /// The delete does nothing and succeeds.
    delete_is_ignored: bool,
}

impl FakeStorage {
    fn new(level: ProtectionLevel) -> Self {
        Self {
            items: Mutex::new(Vec::new()),
            level,
            open_override: None,
            delete_error: None,
            delete_is_ignored: false,
        }
    }

    fn contains(&self, item: SecretItem) -> bool {
        self.items
            .lock()
            .unwrap()
            .iter()
            .any(|entry| entry.0 == item)
    }
}

impl PlatformSecureStorage for FakeStorage {
    fn contains(&self, item: SecretItem) -> ProviderResult<bool> {
        Ok(self.items.lock().unwrap().iter().any(|e| e.0 == item))
    }
    fn protect(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        let mut items = self.items.lock().unwrap();
        if items.iter().any(|entry| entry.0 == item) {
            return Err(ErrorCategory::StorageFailure);
        }
        items.push((item, policy, secret.expose_secret().to_vec()));
        Ok(self.level)
    }

    fn open(&self, item: SecretItem, policy: AccessPolicy) -> ProviderResult<Option<SecretBytes>> {
        let items = self.items.lock().unwrap();
        let Some((_, stored_policy, bytes)) = items.iter().find(|entry| entry.0 == item) else {
            return Ok(None);
        };
        if *stored_policy != policy {
            return Err(ErrorCategory::StorageFailure);
        }
        let bytes = self.open_override.clone().unwrap_or_else(|| bytes.clone());
        SecretBytes::from_vec(bytes).map(Some)
    }

    fn delete(&self, item: SecretItem) -> ProviderResult<()> {
        if let Some(error) = self.delete_error {
            return Err(error);
        }
        if !self.delete_is_ignored {
            self.items.lock().unwrap().retain(|entry| entry.0 != item);
        }
        Ok(())
    }
}

const POLICY: AccessPolicy = AccessPolicy::UserPresence;

#[test]
fn only_software_protection_is_rejected() {
    assert!(ProtectionLevel::StrongBox.is_accepted());
    assert!(ProtectionLevel::TrustedEnvironment.is_accepted());
    assert!(ProtectionLevel::Keychain.is_accepted());
    assert!(!ProtectionLevel::Software.is_accepted());
}

#[test]
fn protect_returns_an_accepted_level() {
    let storage = FakeStorage::new(ProtectionLevel::TrustedEnvironment);
    let secret = SecretBytes::from_vec(vec![3; 32]).unwrap();
    assert_eq!(
        protect(&storage, SecretItem::VaultDekA, POLICY, &secret),
        Ok(ProtectionLevel::TrustedEnvironment)
    );
    let opened = storage
        .open(SecretItem::VaultDekA, POLICY)
        .unwrap()
        .unwrap();
    assert_eq!(opened.expose_secret(), secret.expose_secret());
}

#[test]
fn protect_rejects_software_protection_and_deletes_the_item() {
    let storage = FakeStorage::new(ProtectionLevel::Software);
    let secret = SecretBytes::from_vec(vec![3; 32]).unwrap();
    assert_eq!(
        protect(&storage, SecretItem::VaultDekA, POLICY, &secret),
        Err(ErrorCategory::UnsupportedCapability)
    );
    assert!(!storage.contains(SecretItem::VaultDekA));
}

#[test]
fn protect_reports_a_failed_cleanup_of_a_rejected_item() {
    let mut storage = FakeStorage::new(ProtectionLevel::Software);
    storage.delete_error = Some(ErrorCategory::StorageFailure);
    let secret = SecretBytes::from_vec(vec![3; 32]).unwrap();
    assert_eq!(
        protect(&storage, SecretItem::VaultDekA, POLICY, &secret),
        Err(ErrorCategory::StorageFailure)
    );
    assert!(storage.contains(SecretItem::VaultDekA));
}

#[test]
fn the_probe_passes_and_leaves_no_item() {
    let storage = FakeStorage::new(ProtectionLevel::StrongBox);
    assert_eq!(probe(&storage, POLICY), Ok(ProtectionLevel::StrongBox));
    assert!(!storage.contains(SecretItem::StorageProbe));
}

#[test]
fn the_probe_removes_a_leftover_probe_item() {
    let storage = FakeStorage::new(ProtectionLevel::Keychain);
    let leftover = SecretBytes::from_vec(vec![1]).unwrap();
    storage
        .protect(
            SecretItem::StorageProbe,
            AccessPolicy::CurrentBiometry,
            &leftover,
        )
        .unwrap();
    assert_eq!(probe(&storage, POLICY), Ok(ProtectionLevel::Keychain));
}

#[test]
fn the_probe_preserves_each_protected_slot() {
    let storage = FakeStorage::new(ProtectionLevel::Keychain);
    let slots = [
        SecretItem::VaultDekA,
        SecretItem::VaultDekB,
        SecretItem::RecipientSeedA,
        SecretItem::RecipientSeedB,
    ];
    for (index, item) in (1_u8..).zip(slots) {
        let key = SecretBytes::from_vec(vec![index; 32]).unwrap();
        protect(&storage, item, POLICY, &key).unwrap();
    }
    assert_eq!(probe(&storage, POLICY), Ok(ProtectionLevel::Keychain));
    for (index, item) in (1_u8..).zip(slots) {
        let key = open(&storage, item, POLICY).unwrap().unwrap();
        assert_eq!(key.expose_secret(), &[index; 32]);
    }
}

#[test]
fn a_seed_with_an_invalid_length_is_never_stored_or_released() {
    let mut storage = FakeStorage::new(ProtectionLevel::Keychain);
    let item = SecretItem::RecipientSeedB;
    let short = SecretBytes::from_vec(vec![3; 31]).unwrap();
    assert_eq!(
        protect(&storage, item, POLICY, &short),
        Err(ErrorCategory::MalformedInput)
    );
    assert!(!storage.contains(item));
    storage.protect(item, POLICY, &short).unwrap();
    storage.open_override = Some(vec![3; 33]);
    assert_eq!(
        open(&storage, item, POLICY).err(),
        Some(ErrorCategory::StorageFailure)
    );
}

#[test]
fn the_probe_rejects_a_wrong_value() {
    let mut storage = FakeStorage::new(ProtectionLevel::Keychain);
    storage.open_override = Some(vec![0; 32]);
    assert_eq!(probe(&storage, POLICY), Err(ErrorCategory::StorageFailure));
    assert!(!storage.contains(SecretItem::StorageProbe));
}

#[test]
fn the_probe_rejects_a_delete_that_did_not_delete() {
    let mut storage = FakeStorage::new(ProtectionLevel::Keychain);
    storage.delete_is_ignored = true;
    // The leftover delete is ignored too, so no item may exist at the start.
    assert_eq!(probe(&storage, POLICY), Err(ErrorCategory::StorageFailure));
}

#[test]
fn the_probe_rejects_software_protection() {
    let storage = FakeStorage::new(ProtectionLevel::Software);
    assert_eq!(
        probe(&storage, POLICY),
        Err(ErrorCategory::UnsupportedCapability)
    );
    assert!(!storage.contains(SecretItem::StorageProbe));
}

#[test]
fn the_probe_passes_a_provider_error_through() {
    let storage = crate::provider::Unsupported;
    assert_eq!(
        probe(&storage, POLICY),
        Err(ErrorCategory::UnsupportedCapability)
    );
}

#[test]
fn current_biometry_is_not_supported() {
    assert!(AccessPolicy::UserPresence.is_supported());
    assert!(AccessPolicy::UnlockedDevice.is_supported());
    assert!(!AccessPolicy::CurrentBiometry.is_supported());
}

#[test]
fn the_policy_of_each_item_is_fixed() {
    let storage = FakeStorage::new(ProtectionLevel::StrongBox);
    let key = SecretBytes::from_vec(vec![3; 32]).unwrap();
    let anchor = SecretBytes::from_vec(vec![4; ANCHOR_BYTES]).unwrap();
    for item in [SecretItem::VaultDekA, SecretItem::RecipientSeedB] {
        assert_eq!(
            protect(&storage, item, AccessPolicy::UnlockedDevice, &key),
            Err(ErrorCategory::UnsupportedCapability)
        );
    }
    for item in [SecretItem::VaultAnchorA, SecretItem::VaultAnchorB] {
        assert_eq!(
            protect(&storage, item, AccessPolicy::UserPresence, &anchor),
            Err(ErrorCategory::UnsupportedCapability)
        );
        assert_eq!(
            protect(&storage, item, AccessPolicy::UnlockedDevice, &key),
            Err(ErrorCategory::MalformedInput)
        );
        assert_eq!(
            protect(&storage, item, AccessPolicy::UnlockedDevice, &anchor),
            Ok(ProtectionLevel::StrongBox)
        );
        let opened = open(&storage, item, AccessPolicy::UnlockedDevice)
            .unwrap()
            .unwrap();
        assert_eq!(opened.expose_secret(), &[4; ANCHOR_BYTES]);
    }
    assert!(!storage.contains(SecretItem::VaultDekA));
    assert!(!storage.contains(SecretItem::RecipientSeedB));
}

#[test]
fn an_unsupported_policy_is_rejected_before_the_provider() {
    let storage = FakeStorage::new(ProtectionLevel::StrongBox);
    let secret = SecretBytes::from_vec(vec![3; 32]).unwrap();
    let policy = AccessPolicy::CurrentBiometry;
    assert_eq!(
        protect(&storage, SecretItem::VaultDekA, policy, &secret),
        Err(ErrorCategory::UnsupportedCapability)
    );
    assert!(!storage.contains(SecretItem::VaultDekA));
    // A stored item with that policy would open in the fake; the core does not
    // ask the provider.
    storage
        .protect(SecretItem::VaultDekA, policy, &secret)
        .unwrap();
    assert_eq!(
        open(&storage, SecretItem::VaultDekA, policy).err(),
        Some(ErrorCategory::UnsupportedCapability)
    );
    assert_eq!(
        probe(&storage, policy),
        Err(ErrorCategory::UnsupportedCapability)
    );
}

#[test]
fn open_passes_a_supported_policy_to_the_provider() {
    let storage = FakeStorage::new(ProtectionLevel::StrongBox);
    assert!(
        open(&storage, SecretItem::VaultDekA, POLICY)
            .unwrap()
            .is_none()
    );
}

fn checked(level: ProtectionLevel) -> (Arc<FakeStorage>, CheckedStorage) {
    let fake = Arc::new(FakeStorage::new(level));
    let storage = CheckedStorage::new(fake.clone());
    (fake, storage)
}

#[test]
fn the_checked_storage_rejects_software_protection() {
    let (fake, storage) = checked(ProtectionLevel::Software);
    let secret = SecretBytes::from_vec(vec![3; 32]).unwrap();
    assert_eq!(
        storage.protect(SecretItem::VaultDekA, POLICY, &secret),
        Err(ErrorCategory::UnsupportedCapability)
    );
    assert!(!fake.contains(SecretItem::VaultDekA));
}

#[test]
fn the_checked_storage_rejects_a_secret_with_the_wrong_length() {
    let (fake, storage) = checked(ProtectionLevel::Keychain);
    let item = SecretItem::VaultDekB;
    let short = SecretBytes::from_vec(vec![3; 31]).unwrap();
    assert_eq!(
        storage.protect(item, POLICY, &short),
        Err(ErrorCategory::MalformedInput)
    );
    assert!(!fake.contains(item));
    // The wrapper rejects a short secret that the provider returns.
    PlatformSecureStorage::protect(fake.as_ref(), item, POLICY, &short).unwrap();
    assert_eq!(
        storage.open(item, POLICY).err(),
        Some(ErrorCategory::StorageFailure)
    );
}

#[test]
fn the_checked_storage_rejects_an_unsupported_policy() {
    let (fake, storage) = checked(ProtectionLevel::StrongBox);
    let item = SecretItem::RecipientSeedA;
    let policy = AccessPolicy::CurrentBiometry;
    let secret = SecretBytes::from_vec(vec![3; 32]).unwrap();
    assert_eq!(
        storage.protect(item, policy, &secret),
        Err(ErrorCategory::UnsupportedCapability)
    );
    assert!(!fake.contains(item));
    PlatformSecureStorage::protect(fake.as_ref(), item, policy, &secret).unwrap();
    assert_eq!(
        storage.open(item, policy).err(),
        Some(ErrorCategory::UnsupportedCapability)
    );
}
