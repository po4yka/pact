// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use std::sync::{Arc, Mutex};

use pact_crypto::secret::SecretBytes;

use super::*;

type Stored = (SecretItem, AccessPolicy, Vec<u8>);

/// A native provider in memory.
struct FakeProvider {
    items: Arc<Mutex<Vec<Stored>>>,
    level: ProtectionLevel,
    error: Option<PactError>,
    /// Each open returns these bytes in place of the stored item.
    open_override: Option<Vec<u8>>,
    panics: bool,
}

impl FakeProvider {
    fn new(level: ProtectionLevel) -> Self {
        Self {
            items: Arc::default(),
            level,
            error: None,
            open_override: None,
            panics: false,
        }
    }

    fn check(&self) -> Result<(), PactError> {
        assert!(!self.panics, "the fake provider panics");
        self.error.map_or(Ok(()), Err)
    }
}

impl SecureStorageProvider for FakeProvider {
    fn contains_item(&self, item: SecretItem) -> Result<bool, PactError> {
        self.check()?;
        Ok(self.items.lock().unwrap().iter().any(|e| e.0 == item))
    }
    fn protect_item(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        transfer: u64,
    ) -> Result<ProtectionLevel, PactError> {
        self.check()?;
        let mut items = self.items.lock().unwrap();
        if items.iter().any(|entry| entry.0 == item) {
            return Err(PactError::StorageFailure);
        }
        let mut bytes = vec![0; 32];
        transfer::tests::take(transfer, &mut bytes)?;
        items.push((item, policy, bytes));
        Ok(self.level)
    }

    fn open_item(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        transfer: u64,
    ) -> Result<bool, PactError> {
        self.check()?;
        if let Some(bytes) = &self.open_override {
            return transfer::tests::supply(transfer, bytes).map(|()| true);
        }
        let items = self.items.lock().unwrap();
        match items.iter().find(|entry| entry.0 == item) {
            None => Ok(false),
            Some((_, stored, _)) if *stored != policy => Err(PactError::StorageFailure),
            Some((_, _, bytes)) => transfer::tests::supply(transfer, bytes).map(|()| true),
        }
    }

    fn delete_item(&self, item: SecretItem) -> Result<(), PactError> {
        self.check()?;
        self.items.lock().unwrap().retain(|entry| entry.0 != item);
        Ok(())
    }
}

const POLICY: AccessPolicy = AccessPolicy::UserPresence;

#[test]
fn the_probe_reports_the_level_of_a_working_provider() {
    let provider = Box::new(FakeProvider::new(ProtectionLevel::StrongBox));
    let items = provider.items.clone();
    assert_eq!(
        probe_secure_storage(provider, POLICY),
        Ok(ProtectionLevel::StrongBox)
    );
    assert!(items.lock().unwrap().is_empty());
}

#[test]
fn the_probe_rejects_software_protection() {
    let provider = Box::new(FakeProvider::new(ProtectionLevel::Software));
    let items = provider.items.clone();
    assert_eq!(
        probe_secure_storage(provider, POLICY),
        Err(PactError::UnsupportedCapability)
    );
    assert!(items.lock().unwrap().is_empty());
}

#[test]
fn the_probe_passes_a_typed_native_error_through() {
    let mut provider = FakeProvider::new(ProtectionLevel::Keychain);
    provider.error = Some(PactError::Cancelled);
    assert_eq!(
        probe_secure_storage(Box::new(provider), POLICY),
        Err(PactError::Cancelled)
    );
}

#[test]
fn a_panic_in_a_provider_is_an_internal_failure() {
    let mut provider = FakeProvider::new(ProtectionLevel::Keychain);
    provider.panics = true;
    assert_eq!(
        probe_secure_storage(Box::new(provider), POLICY),
        Err(PactError::InternalFailure)
    );
}

#[test]
fn an_unexpected_native_error_is_an_internal_failure() {
    let error = uniffi::UnexpectedUniFFICallbackError::new("reason");
    assert_eq!(PactError::from(error), PactError::InternalFailure);
}

#[test]
fn the_adapter_moves_the_secret_and_the_policy() {
    let storage = ForeignSecureStorage::new(Box::new(FakeProvider::new(
        ProtectionLevel::TrustedEnvironment,
    )));
    let secret = SecretBytes::from_vec(vec![9; 32]).unwrap();
    let item = secure_storage::SecretItem::VaultDekA;
    let policy = secure_storage::AccessPolicy::UserPresence;
    assert_eq!(
        storage.protect(item, policy, &secret),
        Ok(secure_storage::ProtectionLevel::TrustedEnvironment)
    );
    let opened = storage.open(item, policy).unwrap().unwrap();
    assert_eq!(opened.expose_secret(), secret.expose_secret());
    assert_eq!(
        storage
            .open(item, secure_storage::AccessPolicy::CurrentBiometry)
            .err(),
        Some(pact_types::ErrorCategory::StorageFailure)
    );
    storage.delete(item).unwrap();
    assert!(storage.open(item, policy).unwrap().is_none());
}

#[test]
fn the_adapter_rejects_a_result_over_the_limit() {
    let mut provider = FakeProvider::new(ProtectionLevel::Keychain);
    provider.open_override = Some(vec![0; SecretBytes::MAX_LEN + 1]);
    let storage = ForeignSecureStorage::new(Box::new(provider));
    assert_eq!(
        storage
            .open(
                secure_storage::SecretItem::VaultDekA,
                secure_storage::AccessPolicy::UserPresence
            )
            .err(),
        Some(pact_types::ErrorCategory::StorageFailure)
    );
}

#[test]
fn the_adapter_rejects_an_empty_result() {
    let mut provider = FakeProvider::new(ProtectionLevel::Keychain);
    provider.open_override = Some(Vec::new());
    let storage = ForeignSecureStorage::new(Box::new(provider));
    assert_eq!(
        storage
            .open(
                secure_storage::SecretItem::VaultDekA,
                secure_storage::AccessPolicy::UserPresence
            )
            .err(),
        Some(pact_types::ErrorCategory::StorageFailure)
    );
}

#[test]
fn the_conversions_are_inverse() {
    for level in [
        ProtectionLevel::StrongBox,
        ProtectionLevel::TrustedEnvironment,
        ProtectionLevel::Keychain,
        ProtectionLevel::Software,
    ] {
        assert_eq!(
            ProtectionLevel::from(secure_storage::ProtectionLevel::from(level)),
            level
        );
    }
    for policy in [
        AccessPolicy::UserPresence,
        AccessPolicy::CurrentBiometry,
        AccessPolicy::UnlockedDevice,
    ] {
        assert_eq!(
            AccessPolicy::from(secure_storage::AccessPolicy::from(policy)),
            policy
        );
    }
}

#[test]
fn each_item_has_one_length_from_the_core() -> Result<(), PactError> {
    let lengths = secret_item_lengths()?;
    assert_eq!(lengths.len(), 7);
    for (index, length) in lengths.iter().enumerate() {
        assert!(
            lengths[index + 1..]
                .iter()
                .all(|other| other.item != length.item)
        );
        let expected = match length.item {
            SecretItem::VaultAnchorA | SecretItem::VaultAnchorB => 72,
            _ => 32,
        };
        assert_eq!(length.byte_count, expected, "{:?}", length.item);
    }
    Ok(())
}
