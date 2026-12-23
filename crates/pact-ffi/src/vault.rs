// SPDX-License-Identifier: MPL-2.0

//! Typed foreground operations for the encrypted local vault.

use std::panic::AssertUnwindSafe;
use std::path::PathBuf;
use std::sync::Arc;

use pact_crypto::secure_storage::CheckedStorage;

use crate::boundary::guard;
use crate::storage::ForeignSecureStorage;
use crate::{PactError, SecureStorageProvider};

/// Protects the private database and the sidecars created by SQLite.
#[uniffi::export(callback_interface)]
pub trait VaultFilesProvider: Send + Sync {
    /// Applies and checks native protection on the fixed vault directory and its open files.
    ///
    /// # Errors
    ///
    /// Fails closed if a file is accessible with a weaker policy.
    fn protect_files(&self) -> Result<(), PactError>;
}

/// A local boot marker and monotonic reading that includes sleep.
#[derive(uniffi::Record)]
pub struct VaultBootTime {
    /// Platform evidence that changes at reboot. Never transmitted to a peer.
    pub boot_id: String,
    /// Milliseconds from the boot origin.
    pub elapsed_millis: u64,
}

/// Supplies deadline and previous recipient key time readings.
#[uniffi::export(callback_interface)]
pub trait VaultClockProvider: Send + Sync {
    /// Returns no evidence when the boot identity cannot be established.
    ///
    /// # Errors
    ///
    /// A provider error aborts the operation.
    fn read_boot_time(&self) -> Result<Option<VaultBootTime>, PactError>;

    /// Reads the current Unix second after authorization.
    ///
    /// # Errors
    ///
    /// Refuses a missing or invalid clock reading.
    fn read_unix_seconds(&self) -> Result<u64, PactError>;
}

fn clock(
    provider: &dyn VaultClockProvider,
) -> Result<Option<pact_vault::BootTime>, pact_types::ErrorCategory> {
    let Some(time) = provider
        .read_boot_time()
        .map_err(PactError::provider_category)?
    else {
        return Ok(None);
    };
    if time.boot_id.is_empty() || time.boot_id.len() > 64 {
        return Ok(None);
    }
    let hash = pact_crypto::vault::digest(time.boot_id.as_bytes());
    Ok(Some(pact_vault::BootTime {
        boot: *hash
            .first_chunk()
            .ok_or(pact_types::ErrorCategory::InternalFailure)?,
        millis: time.elapsed_millis,
    }))
}

/// The authenticated projection of the open vault.
#[derive(uniffi::Record)]
pub struct VaultStatus {
    /// Private contact states. Absent until the manifest upgrade.
    pub journal: Option<Vec<crate::JournalContact>>,
    /// Absent until the journal has been prepared.
    pub journal_capacity: Option<crate::JournalCapacity>,
    /// The data encryption key generation.
    pub key_generation: u64,
    /// The local vault name.
    pub label: String,
    /// Active X-Wing generation.
    pub recipient_generation: u64,
    /// Stored previous generation, subject to the receive deadline.
    pub retiring_generation: Option<u64>,
}
impl From<pact_vault::VaultStatus> for VaultStatus {
    fn from(status: pact_vault::VaultStatus) -> Self {
        Self {
            journal: status
                .journal
                .map(|rows| rows.into_iter().map(Into::into).collect()),
            journal_capacity: status.journal_capacity.map(Into::into),
            key_generation: status.key_generation,
            label: status.label,
            recipient_generation: status.recipient_generation,
            retiring_generation: status.retiring_generation,
        }
    }
}

/// The available action before authentication.
#[derive(uniffi::Enum)]
pub enum VaultEntry {
    /// Start initial setup.
    Create,
    /// Continue interrupted setup.
    Resume,
    /// Authenticate the existing vault.
    Unlock,
    /// Keys exist without a vault. The user can only confirm their deletion.
    Orphaned,
}

/// A controller for one foreground application session.
#[derive(uniffi::Object)]
pub struct VaultController(Arc<pact_vault::Vault>);

#[uniffi::export]
impl VaultController {
    /// Creates a locked controller from the trusted platform adapters and their private path.
    ///
    /// # Errors
    ///
    /// Rejects an invalid path.
    #[uniffi::constructor]
    pub fn new(
        directory: String,
        storage: Box<dyn SecureStorageProvider>,
        files: Box<dyn VaultFilesProvider>,
        clock: Box<dyn VaultClockProvider>,
    ) -> Result<Arc<Self>, PactError> {
        guard(AssertUnwindSafe(move || {
            let wall: Arc<dyn VaultClockProvider> = Arc::from(clock);
            let boot = wall.clone();
            let vault = pact_vault::Vault::new(
                Box::new(move || {
                    wall.read_unix_seconds()
                        .map_err(PactError::provider_category)
                }),
                Box::new(move || self::clock(boot.as_ref())),
                PathBuf::from(directory),
                CheckedStorage::new(Arc::new(ForeignSecureStorage::new(storage))),
                Box::new(move || files.protect_files().map_err(PactError::provider_category)),
            )?;
            Ok(Arc::new(Self(Arc::new(vault))))
        }))
    }
    /// Checks local metadata without requesting user presence.
    ///
    /// # Errors
    ///
    /// Refuses inaccessible or ambiguous state.
    pub fn vault_entry(&self) -> Result<VaultEntry, PactError> {
        guard(AssertUnwindSafe(|| {
            Ok(match self.0.entry()? {
                pact_vault::VaultEntry::Create => VaultEntry::Create,
                pact_vault::VaultEntry::Resume => VaultEntry::Resume,
                pact_vault::VaultEntry::Unlock => VaultEntry::Unlock,
                pact_vault::VaultEntry::Orphaned => VaultEntry::Orphaned,
            })
        }))
    }

    /// Deletes the keys that have no vault, after the user confirms this.
    ///
    /// # Errors
    ///
    /// Refuses each state other than orphaned keys without a deletion.
    pub fn reset_vault(&self) -> Result<(), PactError> {
        guard(AssertUnwindSafe(|| Ok(self.0.reset()?)))
    }

    /// Creates the first vault or completes authenticated initial setup after interruption.
    ///
    /// # Errors
    ///
    /// Refuses to replace an existing vault or reuse unverified keys.
    pub fn create_vault(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::create)
    }
    /// Opens the snapshot and closes requests due after authorization.
    ///
    /// # Errors
    ///
    /// Returns the typed authorization, cancellation or integrity failure.
    pub fn unlock_vault(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::unlock)
    }
    /// Rotates the DEK of an unlocked vault.
    ///
    /// # Errors
    ///
    /// Rejects a locked session, an incomplete write or an unverified successor.
    pub fn rotate_dek(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::rotate)
    }
    /// Rotates the recipient key of the unlocked vault.
    ///
    /// # Errors
    ///
    /// Rejects a denied prompt, invalid binding or failed transaction.
    pub fn rotate_recipient_seed(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::rotate_recipient)
    }
    /// Confirms possession of the protected seed without exporting it.
    ///
    /// # Errors
    ///
    /// Refuses an inactive session, denied prompt, missing slot or incorrect seed.
    pub fn verify_recipient_seed(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::verify_seed)
    }
    /// Commits the local name to the encrypted settings record.
    ///
    /// # Errors
    ///
    /// Rejects an oversize name, an inactive session or a failed commit.
    pub fn set_vault_label(&self, label: &str) -> Result<VaultStatus, PactError> {
        self.call(|v| v.set_label(label))
    }
    /// Upgrades the local manifest. No trial data enters the vault.
    ///
    /// # Errors
    ///
    /// Rejects an inactive session, invalid snapshot or failed write.
    pub fn prepare_journal(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::migrate_journal)
    }
    /// Remove closed packet bodies. Keep decisions and replay protection.
    ///
    /// # Errors
    /// Rejects a locked vault, absent journal or failed commit.
    pub fn clean_journal(&self) -> Result<VaultStatus, PactError> {
        self.call(pact_vault::Vault::clean_journal)
    }
    /// Permanently invalidates this foreground handle.
    ///
    /// # Errors
    ///
    /// Returns a typed error on an internal failure.
    pub fn lock_vault(&self) -> Result<(), PactError> {
        guard(AssertUnwindSafe(|| self.0.lock().map_err(Into::into)))
    }
}

impl VaultController {
    /// Shares the foreground lock and storage adapters with the isolated Rust exchange.
    /// This method is absent from the native interface.
    #[must_use]
    pub fn foreground(&self) -> Arc<pact_vault::Vault> {
        self.0.clone()
    }

    fn call(
        &self,
        f: impl FnOnce(&pact_vault::Vault) -> Result<pact_vault::VaultStatus, pact_types::ErrorCategory>,
    ) -> Result<VaultStatus, PactError> {
        guard(AssertUnwindSafe(|| {
            f(&self.0).map(Into::into).map_err(Into::into)
        }))
    }
}
