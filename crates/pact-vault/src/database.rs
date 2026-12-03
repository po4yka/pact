// SPDX-License-Identifier: MPL-2.0

//! Exclusive access to the database and its two device-bound DEK slots.

use std::fs::{File, OpenOptions};
use std::path::{Path, PathBuf};

use pact_types::ErrorCategory;
use rusqlite::{Connection, OpenFlags};

/// The platform supplies a private directory excluded from backup and transfer.
/// All Pact processes acquire this lease before they use the device key slots.
/// The kernel releases it when the process exits, including after a crash.
pub(super) struct VaultLease {
    database_path: PathBuf,
    lease: File,
}

impl Drop for VaultLease {
    /// A child process can hold a copy of the descriptor until its exec, so
    /// closing the file alone does not release the lock in time.
    fn drop(&mut self) {
        let _unlocked = self.lease.unlock();
    }
}

/// The database connection cannot outlive the lock that guards its key slots.
pub(crate) struct VaultConnection<'a> {
    raw: Connection,
    _owner: &'a VaultLease,
}

impl std::ops::Deref for VaultConnection<'_> {
    type Target = Connection;

    fn deref(&self) -> &Self::Target {
        &self.raw
    }
}

impl VaultLease {
    /// Opens and locks the permanent lock file. Never unlink it while the vault exists.
    ///
    /// # Errors
    ///
    /// Returns a storage error if the directory is unavailable. A busy vault
    /// returns a stale-state error before any database or key operation.
    pub(super) fn acquire(directory: &Path) -> Result<Self, ErrorCategory> {
        let lease = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(false)
            .open(directory.join("vault.lock"))
            .map_err(|_| ErrorCategory::StorageFailure)?;
        lease.try_lock().map_err(|error| match error {
            std::fs::TryLockError::WouldBlock => ErrorCategory::StaleState,
            std::fs::TryLockError::Error(_) => ErrorCategory::StorageFailure,
        })?;
        Ok(Self {
            database_path: directory.join("vault.sqlite3"),
            lease,
        })
    }

    fn staged_path(&self) -> PathBuf {
        self.database_path.with_file_name("setup.sqlite3")
    }

    pub(super) fn exists(&self, staged: bool) -> Result<bool, ErrorCategory> {
        let path = if staged {
            self.staged_path()
        } else {
            self.database_path.clone()
        };
        path.try_exists().map_err(|_| ErrorCategory::StorageFailure)
    }

    pub(super) fn discard_unprotected_setup(&self) -> Result<(), ErrorCategory> {
        for name in [
            "setup.sqlite3-wal",
            "setup.sqlite3-shm",
            "setup.sqlite3-journal",
            "setup.sqlite3",
        ] {
            match std::fs::remove_file(self.database_path.with_file_name(name)) {
                Ok(()) => {}
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
                Err(_) => return Err(ErrorCategory::StorageFailure),
            }
        }
        self.sync_parent()
    }

    fn sync_parent(&self) -> Result<(), ErrorCategory> {
        File::open(
            self.database_path
                .parent()
                .ok_or(ErrorCategory::StorageFailure)?,
        )
        .and_then(|f| f.sync_all())
        .map_err(|_| ErrorCategory::StorageFailure)
    }

    pub(super) fn publish(&self) -> Result<(), ErrorCategory> {
        if self.exists(false)? {
            return Err(ErrorCategory::StaleState);
        }
        std::fs::rename(self.staged_path(), &self.database_path)
            .map_err(|_| ErrorCategory::StorageFailure)?;
        self.sync_parent()
    }

    // Setup must first establish that all protected slots are empty.
    // Reserve the file with create_new so that setup cannot reopen or replace a vault.
    pub(crate) fn create(&self) -> Result<VaultConnection<'_>, ErrorCategory> {
        File::create_new(self.staged_path()).map_err(|_| ErrorCategory::StorageFailure)?;
        self.sync_parent()?;
        self.connect(true)
    }

    pub(crate) fn connect(&self, staged: bool) -> Result<VaultConnection<'_>, ErrorCategory> {
        let connection = Connection::open_with_flags(
            if staged {
                self.staged_path()
            } else {
                self.database_path.clone()
            },
            OpenFlags::SQLITE_OPEN_READ_WRITE | OpenFlags::SQLITE_OPEN_NO_MUTEX,
        )
        .map_err(|_| ErrorCategory::StorageFailure)?;
        connection
            .set_limit(rusqlite::limits::Limit::SQLITE_LIMIT_LENGTH, 8192)
            .map_err(|_| ErrorCategory::StorageFailure)?;
        connection
            .execute_batch(
                "PRAGMA trusted_schema=OFF;
                 PRAGMA temp_store=MEMORY;
                 PRAGMA synchronous=FULL;
                 PRAGMA fullfsync=ON;",
            )
            .map_err(|_| ErrorCategory::StorageFailure)?;
        let mode: String = connection
            .query_row("PRAGMA journal_mode=WAL", [], |row| row.get(0))
            .map_err(|_| ErrorCategory::StorageFailure)?;
        if !mode.eq_ignore_ascii_case("wal") {
            return Err(ErrorCategory::StorageFailure);
        }
        // Enter WAL mode as a reader before the platform applies per-file attributes.
        // The connection keeps its opened sidecars until it closes.
        let _: i64 = connection
            .query_row("PRAGMA schema_version", [], |row| row.get(0))
            .map_err(|_| ErrorCategory::StorageFailure)?;
        Ok(VaultConnection {
            raw: connection,
            _owner: self,
        })
    }
}

#[cfg(test)]
mod tests {
    use std::error::Error;
    use std::fs;

    use super::*;

    #[test]
    fn opening_never_creates_a_database_and_setup_never_replaces_one() -> Result<(), Box<dyn Error>>
    {
        let directory =
            std::env::temp_dir().join(format!("pact-vault-lease-{}", std::process::id()));
        fs::create_dir(&directory)?;
        let result = check_lease(&directory);
        fs::remove_dir_all(directory)?;
        result
    }

    #[test]
    fn dropping_the_lease_unlocks_it_while_another_descriptor_is_open() -> Result<(), Box<dyn Error>>
    {
        let directory =
            std::env::temp_dir().join(format!("pact-vault-lease-copy-{}", std::process::id()));
        fs::create_dir(&directory)?;
        // A child process holds a copy like this one between its fork and exec.
        let result = VaultLease::acquire(&directory)
            .map_err(Box::<dyn Error>::from)
            .and_then(|lease| {
                let copy = lease.lease.try_clone()?;
                drop(lease);
                let again = VaultLease::acquire(&directory);
                drop(copy);
                assert!(again.is_ok());
                Ok(())
            });
        fs::remove_dir_all(directory)?;
        result
    }

    fn check_lease(directory: &Path) -> Result<(), Box<dyn Error>> {
        let lease = VaultLease::acquire(directory)?;
        assert!(matches!(
            VaultLease::acquire(directory),
            Err(ErrorCategory::StaleState)
        ));
        assert!(lease.connect(false).is_err());
        assert!(!lease.database_path.try_exists()?);
        let connection = lease.create()?;
        let sync: u8 = connection.query_row("PRAGMA synchronous", [], |row| row.get(0))?;
        assert_eq!(sync, 2);
        connection
            .execute_batch("CREATE TABLE sample (a INTEGER); INSERT INTO sample VALUES(7);")?;
        assert!(lease.create().is_err());
        drop(connection);
        lease.publish()?;
        drop(lease);
        let lease = VaultLease::acquire(directory)?;
        let connection = lease.connect(false)?;
        assert!(matches!(
            VaultLease::acquire(directory),
            Err(ErrorCategory::StaleState)
        ));
        let value: i64 = connection.query_row("SELECT a FROM sample", [], |row| row.get(0))?;
        assert_eq!(value, 7);
        Ok(())
    }
}
