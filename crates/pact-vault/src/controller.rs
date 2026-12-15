// SPDX-License-Identifier: MPL-2.0

use std::path::{Component, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, MutexGuard};

use pact_crypto::provider::EntropyProvider;
use pact_crypto::secret::SecretBytes;
use pact_crypto::secure_storage::{AccessPolicy, CheckedStorage, SecretItem};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_types::{ErrorCategory, OperationToken, PayloadHash};
use rusqlite::{Connection, Transaction, TransactionBehavior};

use crate::database::VaultLease;
use crate::snapshot::{Bootstrap, Snapshot};

type Result<T> = std::result::Result<T, ErrorCategory>;
const STORAGE: ErrorCategory = ErrorCategory::StorageFailure;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;
const POLICY: AccessPolicy = AccessPolicy::UserPresence;
const ANCHOR: AccessPolicy = AccessPolicy::UnlockedDevice;

/// The authenticated values that the unlocked application can display.
pub struct VaultStatus {
    /// The DEK generation of the committed snapshot.
    pub key_generation: u64,
    /// The local name of the vault.
    pub label: String,
    /// Active X-Wing key generation.
    pub recipient_generation: u64,
    /// Previous generation retained for inbound traffic only.
    pub retiring_generation: Option<u64>,
}

#[derive(Default)]
struct Session {
    epoch: u64,
    active: Option<[u8; 32]>,
    recipient_generation: u64,
    operation: Option<OperationToken>,
    last_time: Option<crate::BootTime>,
    #[cfg(feature = "test-exchange")]
    command: Option<command::Command>,
}

/// Coordinates protected storage, SQLite and foreground session invalidation.
pub struct Vault {
    directory: PathBuf,
    storage: CheckedStorage,
    clock: Box<dyn Fn() -> Result<Option<crate::BootTime>> + Send + Sync>,
    protect_files: Box<dyn Fn() -> Result<()> + Send + Sync>,
    closed: AtomicBool,
    session: Mutex<Session>,
}

mod action;
#[cfg(feature = "test-exchange")]
mod command;
mod recipient;
use action::Action;

impl Vault {
    /// Creates a locked controller. The platform supplies a private, non-backup directory.
    ///
    /// # Errors
    ///
    /// Rejects a directory that is not absolute or that has a `..` component. The check is lexical and does not read the file system.
    pub fn new(
        clock: Box<dyn Fn() -> Result<Option<crate::BootTime>> + Send + Sync>,
        directory: PathBuf,
        storage: CheckedStorage,
        protect_files: Box<dyn Fn() -> Result<()> + Send + Sync>,
    ) -> Result<Self> {
        let clean = directory
            .components()
            .all(|c| matches!(c, Component::RootDir | Component::Normal(_)));
        if !directory.is_absolute() || !clean {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self {
            clock,
            directory,
            storage,
            protect_files,
            closed: AtomicBool::new(false),
            session: Mutex::default(),
        })
    }
    fn state(&self) -> Result<MutexGuard<'_, Session>> {
        self.session
            .lock()
            .map_err(|_| ErrorCategory::InternalFailure)
    }

    /// Cancels all operations and invalidates the unlocked session.
    ///
    /// # Errors
    ///
    /// Returns an internal error if the session state is unavailable.
    pub fn lock(&self) -> Result<()> {
        self.closed.store(true, Ordering::Release);
        let mut s = self.state()?;
        s.active = None;
        s.operation = None;
        #[cfg(feature = "test-exchange")]
        s.command.take();
        s.epoch = s
            .epoch
            .checked_add(1)
            .ok_or(ErrorCategory::InternalFailure)?;
        Ok(())
    }
    /// Creates a new vault or resumes an interrupted first setup.
    ///
    /// # Errors
    ///
    /// Refuses existing state, unavailable protection and incomplete storage writes.
    /// Reports an unknown outcome if confirmation fails after publication.
    pub fn create(&self) -> Result<VaultStatus> {
        self.run(Action::Create)
    }
    /// Opens the committed generation with user presence.
    ///
    /// # Errors
    ///
    /// Refuses a denied prompt, stale handle or inconsistent snapshot.
    pub fn unlock(&self) -> Result<VaultStatus> {
        self.run(Action::Unlock)
    }
    /// Changes the DEK and authenticates the committed successor before cleanup.
    ///
    /// # Errors
    ///
    /// Refuses an inactive session, an unsuccessful prompt or a failed transaction.
    pub fn rotate(&self) -> Result<VaultStatus> {
        self.run(Action::Rotate)
    }
    /// Checks that the device-bound seed still matches the authenticated record.
    ///
    /// # Errors
    ///
    /// Refuses an inactive session, a denied prompt or a seed that fails verification.
    pub fn verify_seed(&self) -> Result<VaultStatus> {
        self.run(Action::VerifySeed)
    }
    /// Writes the local vault name in an authenticated transaction.
    ///
    /// # Errors
    ///
    /// Refuses an oversize name, an inactive session or a failed transaction.
    pub fn set_label(&self, label: &str) -> Result<VaultStatus> {
        if label.len() > 128 {
            return Err(ErrorCategory::MalformedInput);
        }
        self.run(Action::Label(label))
    }

    fn run(&self, action: Action<'_>) -> Result<VaultStatus> {
        self.perform(
            action.payload_hash()?,
            matches!(action, Action::Create | Action::Unlock),
            matches!(action, Action::Create | Action::Rotate | Action::Label(_)),
            |op, lease| {
                let snapshot = if matches!(action, Action::Create) {
                    op.setup(lease)?
                } else {
                    op.use_vault(lease, action)?
                };
                Ok((snapshot, ()))
            },
        )
        .map(|(status, ())| status)
    }

    fn perform<T>(
        &self,
        hash: PayloadHash,
        opens: bool,
        commits: bool,
        operation: impl FnOnce(&Operation<'_>, &VaultLease) -> Result<(Snapshot, T)>,
    ) -> Result<(VaultStatus, T)> {
        if self.closed.load(Ordering::Acquire) {
            return Err(ErrorCategory::Locked);
        }
        let epoch = self.state()?.epoch;
        let lease = VaultLease::acquire(&self.directory)?;
        let token = action::token(epoch, hash)?;
        {
            let mut s = self.state()?;
            if self.closed.load(Ordering::Acquire) || s.epoch != epoch {
                return Err(ErrorCategory::Cancelled);
            }
            if !opens && s.active.is_none() {
                return Err(ErrorCategory::Locked);
            }
            s.operation = Some(token);
        }
        let op = Operation {
            vault: self,
            token,
            index_committed: std::cell::Cell::new(false),
        };
        let result = operation(&op, &lease);
        let mut s = self.state()?;
        if self.closed.load(Ordering::Acquire) || s.operation != Some(token) {
            let changed = op.index_committed.get()
                || matches!(result, Err(ErrorCategory::OutcomeUnknown))
                || (commits && result.is_ok());
            return Err(if changed {
                ErrorCategory::OutcomeUnknown
            } else {
                ErrorCategory::Cancelled
            });
        }
        s.operation = None;
        match result {
            Ok((snapshot, output)) => {
                let status = action::status(&snapshot)?;
                s.recipient_generation = status.recipient_generation;
                s.active = Some(snapshot.boot.vault);
                Ok((status, output))
            }
            Err(e) => {
                s.active = None;
                #[cfg(feature = "test-exchange")]
                if let Some(command) = &mut s.command {
                    command.invalidate();
                }
                Err(e)
            }
        }
    }
}

struct Operation<'a> {
    vault: &'a Vault,
    token: OperationToken,
    index_committed: std::cell::Cell<bool>,
}

fn slot(generation: u64) -> SecretItem {
    if generation.is_multiple_of(2) {
        SecretItem::VaultDekB
    } else {
        SecretItem::VaultDekA
    }
}
fn other(item: SecretItem) -> SecretItem {
    if item == SecretItem::VaultDekA {
        SecretItem::VaultDekB
    } else {
        SecretItem::VaultDekA
    }
}
/// The anchor slot of `version` and the other anchor slot.
fn anchor_slots(version: u64) -> (SecretItem, SecretItem) {
    if version.is_multiple_of(2) {
        (SecretItem::VaultAnchorB, SecretItem::VaultAnchorA)
    } else {
        (SecretItem::VaultAnchorA, SecretItem::VaultAnchorB)
    }
}
fn tx(db: &Connection) -> Result<Transaction<'_>> {
    Transaction::new_unchecked(db, TransactionBehavior::Immediate).map_err(|_| STORAGE)
}

impl Operation<'_> {
    fn guard(&self) -> Result<MutexGuard<'_, Session>> {
        let state = self.vault.state()?;
        if self.vault.closed.load(Ordering::Acquire) || state.operation != Some(self.token) {
            return Err(ErrorCategory::Cancelled);
        }
        Ok(state)
    }
    fn callback<T>(&self, call: impl FnOnce() -> Result<T>) -> Result<T> {
        drop(self.guard()?);
        let result = call();
        drop(self.guard()?);
        result
    }
    fn files(&self) -> Result<()> {
        self.callback(|| (self.vault.protect_files)())
    }
    fn key(&self, item: SecretItem) -> Result<Option<SecretBytes>> {
        self.callback(|| self.vault.storage.open(item, POLICY))
    }
    fn required(&self, item: SecretItem) -> Result<SecretBytes> {
        self.key(item)?.ok_or(STORAGE)
    }
    fn protect(&self, item: SecretItem, key: &SecretBytes) -> Result<()> {
        self.callback(|| self.vault.storage.protect(item, POLICY, key).map(|_| ()))
    }
    fn delete(&self, item: SecretItem) -> Result<()> {
        self.callback(|| self.vault.storage.delete(item))
    }
    fn open_anchor(&self, item: SecretItem) -> Result<Option<SecretBytes>> {
        self.callback(|| self.vault.storage.open(item, ANCHOR))
    }
    /// Records `boot` as the newest committed snapshot. The caller releases the commit only
    /// after this returns, so a crash leaves at most one unreleased commit without an anchor.
    fn write_anchor(&self, boot: &Bootstrap) -> Result<()> {
        self.delete(self.protect_anchor(boot)?)
    }
    /// Protects the new anchor and returns the slot that can now be deleted.
    fn protect_anchor(&self, boot: &Bootstrap) -> Result<SecretItem> {
        let (current, other) = anchor_slots(boot.version);
        let anchor = SecretBytes::from_vec(boot.anchor()?)?;
        self.delete(current)?;
        self.callback(|| {
            self.vault
                .storage
                .protect(current, ANCHOR, &anchor)
                .map(|_| ())
        })?;
        Ok(other)
    }
    /// Rejects an authenticated snapshot that is older than the anchor, before any slot change.
    fn check_anchor(&self, boot: &Bootstrap) -> Result<()> {
        let (current, other) = anchor_slots(boot.version);
        if let Some(found) = self.open_anchor(current)? {
            if found.expose_secret() != boot.anchor()?.as_slice() {
                return Err(INVALID);
            }
            return self.delete(other);
        }
        let previous = boot.version.checked_sub(1).ok_or(STORAGE)?.to_be_bytes();
        let found = self.open_anchor(other)?.ok_or(STORAGE)?;
        if found.expose_secret().get(..previous.len()) != Some(previous.as_slice()) {
            return Err(INVALID);
        }
        self.write_anchor(boot)
    }
    fn fresh() -> Result<SecretBytes> {
        let mut key = SecretBytes::zeroed(32)?;
        SystemEntropy.fill(key.expose_secret_mut())?;
        Ok(key)
    }
    fn commit(&self, t: Transaction<'_>) -> Result<()> {
        let _session = self.guard()?;
        t.commit().map_err(|_| STORAGE)
    }
    fn read(&self, db: &Connection, key: &SecretBytes) -> Result<Snapshot> {
        let read = db.unchecked_transaction().map_err(|_| STORAGE)?;
        self.files()?;
        let snapshot = Snapshot::read(&read, Bootstrap::read(&read)?, key)?;
        read.commit().map_err(|_| STORAGE)?;
        Ok(snapshot)
    }

    fn authenticated<'l>(
        &self,
        lease: &'l VaultLease,
        unlock: bool,
    ) -> Result<(crate::database::VaultConnection<'l>, Snapshot, SecretBytes)> {
        self.authenticated_with(lease, unlock, |boot| self.required(slot(boot.generation)))
    }

    fn authenticated_with<'l, K: std::borrow::Borrow<SecretBytes>>(
        &self,
        lease: &'l VaultLease,
        unlock: bool,
        open: impl FnOnce(&Bootstrap) -> Result<K>,
    ) -> Result<(crate::database::VaultConnection<'l>, Snapshot, K)> {
        let db = lease.connect(false)?;
        self.files()?;
        let bootstrap = Bootstrap::read(&db)?;
        let current = slot(bootstrap.generation);
        let key = open(&bootstrap)?;
        let snapshot = self.read(&db, key.borrow())?;
        if current != slot(snapshot.boot.generation) {
            return Err(INVALID);
        }
        self.check_anchor(&snapshot.boot)?;
        if !unlock && self.guard()?.active != Some(snapshot.boot.vault) {
            return Err(ErrorCategory::StaleState);
        }
        let snapshot = self.maintain(lease, key.borrow(), snapshot)?;
        Ok((db, snapshot, key))
    }

    fn use_vault(&self, lease: &VaultLease, action: Action<'_>) -> Result<Snapshot> {
        let (db, snapshot, key) = self.authenticated(lease, matches!(action, Action::Unlock))?;
        let current = slot(snapshot.boot.generation);
        match action {
            Action::Unlock => {
                self.delete(other(current))?;
                Ok(snapshot)
            }
            Action::VerifySeed => {
                let active = snapshot.index()?.current;
                active.verify(&self.required(active.slot())?)?;
                Ok(snapshot)
            }
            Action::Rotate | Action::Label(_) => self.update(lease, db, snapshot, &key, action),
            Action::Create => Err(ErrorCategory::InternalFailure),
        }
    }
    fn update(
        &self,
        lease: &VaultLease,
        db: crate::database::VaultConnection<'_>,
        mut snapshot: Snapshot,
        key: &SecretBytes,
        action: Action<'_>,
    ) -> Result<Snapshot> {
        let current = slot(snapshot.boot.generation);
        let successor_version = snapshot.boot.version.checked_add(1).ok_or(STORAGE)?;
        let rotate = matches!(action, Action::Rotate);
        let successor = if rotate {
            let generation = snapshot.boot.generation.checked_add(1).ok_or(STORAGE)?;
            self.delete(other(current))?;
            let fresh = Self::fresh()?;
            self.protect(other(current), &fresh)?;
            let opened = self.required(other(current))?;
            Some((generation, SystemEntropy::public_bytes()?, fresh, opened))
        } else {
            None
        };
        let t = tx(&db)?;
        self.files()?;
        let found = Bootstrap::read(&t)?;
        if !snapshot.boot.matches(&found) {
            return Err(ErrorCategory::StaleState);
        }
        snapshot = Snapshot::read(&t, found, key)?;
        snapshot.boot.version = successor_version;
        let (encrypt, verify) = if let Some((generation, salt, ref fresh, ref opened)) = successor {
            snapshot.boot.generation = generation;
            snapshot.boot.salt = salt;
            (fresh, opened)
        } else {
            if let Action::Label(label) = action {
                snapshot.set_label(label)?;
            }
            (key, key)
        };
        snapshot.write(&t, encrypt)?;
        Snapshot::read(&t, Bootstrap::read(&t)?, verify)?;
        self.commit(t)?;
        drop(db);
        self.release(lease, &snapshot.boot, verify, rotate.then_some(current))
            .map_err(|_| ErrorCategory::OutcomeUnknown)
    }
    /// Confirms and anchors a committed snapshot, then deletes the retired DEK slot.
    fn release(
        &self,
        lease: &VaultLease,
        expected: &Bootstrap,
        key: &SecretBytes,
        retired: Option<SecretItem>,
    ) -> Result<Snapshot> {
        let committed = lease.connect(false)?;
        self.files()?;
        let confirmed = self.read(&committed, key)?;
        if !confirmed.boot.matches(expected) {
            return Err(INVALID);
        }
        let previous = self
            .protect_anchor(&confirmed.boot)
            .or_else(|_| self.protect_anchor(&confirmed.boot))?;
        self.delete(previous).or_else(|_| self.delete(previous))?;
        if let Some(item) = retired {
            self.delete(item)?;
        }
        Ok(confirmed)
    }
}

mod setup;

#[cfg(test)]
mod tests;
