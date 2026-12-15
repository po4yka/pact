// SPDX-License-Identifier: MPL-2.0

use std::fs;
use std::path::Path;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use pact_crypto::secure_storage::{CheckedStorage, SecretItem};
use pact_types::ErrorCategory;
use rusqlite::Connection;

use super::{
    Directory, TestResult, TestSlots, Vault, anchor::hooked, assert_vault_opens, create_with_lost,
    vault,
};

fn with_file_hook(
    dir: &Path,
    protect_files: impl Fn() -> Result<(), ErrorCategory> + Send + Sync + 'static,
) -> Result<Vault, ErrorCategory> {
    Vault::new(
        Box::new(|| Ok(None)),
        dir.to_owned(),
        CheckedStorage::new(Arc::new(TestSlots {
            root: dir.to_owned(),
            fault: String::new(),
            on_open: None,
            on_protect: None,
        })),
        Box::new(protect_files),
    )
}

#[test]
fn setup_recovers_after_a_stop_before_the_dek_then_before_the_schema() -> TestResult {
    let dir = Directory::new()?;
    let first = hooked(&dir.0, |item| {
        if item == SecretItem::VaultDekA {
            return Err(ErrorCategory::Cancelled);
        }
        Ok(())
    })?;
    assert_eq!(first.create().err(), Some(ErrorCategory::Cancelled));
    assert!(dir.0.join("test-anchor-a").try_exists()?);
    assert!(!dir.0.join("test-key-a").try_exists()?);

    let checked = AtomicBool::new(false);
    let second = with_file_hook(&dir.0, move || {
        if checked.swap(true, Ordering::AcqRel) {
            return Err(ErrorCategory::Cancelled);
        }
        Ok(())
    })?;
    assert_eq!(second.create().err(), Some(ErrorCategory::Cancelled));
    let staged = dir.0.join("setup.sqlite3");
    assert!(staged.try_exists()?);
    let rows: i64 =
        Connection::open(staged)?
            .query_row("SELECT count(*) FROM sqlite_schema", [], |row| row.get(0))?;
    assert_eq!(rows, 0);
    assert_eq!(vault(&dir.0, "")?.create()?.key_generation, 1);
    assert_vault_opens(&dir.0)
}

#[test]
fn an_empty_stage_never_authorizes_key_cleanup() -> TestResult {
    for (slot, file) in [
        (SecretItem::VaultDekA, "test-key-a"),
        (SecretItem::RecipientSeedA, "test-seed-a"),
        (SecretItem::VaultDekB, "test-key-b"),
        (SecretItem::RecipientSeedB, "test-seed-b"),
    ] {
        let dir = Directory::new()?;
        fs::write(dir.0.join("setup.sqlite3"), [])?;
        fs::write(dir.0.join("test-anchor-a"), [5; 72])?;
        let (created, deleted) = create_with_lost(&dir.0, &[slot])?;
        assert_eq!(created, Err(ErrorCategory::StorageFailure));
        assert_eq!(deleted, []);
        fs::write(dir.0.join(file), [7; 32])?;
        assert_eq!(
            vault(&dir.0, "")?.create().err(),
            Some(ErrorCategory::StorageFailure)
        );
        assert_eq!(fs::read(dir.0.join(file))?, [7; 32]);
        assert_eq!(fs::read(dir.0.join("test-anchor-a"))?, [5; 72]);
    }
    Ok(())
}

#[test]
fn a_file_protection_failure_after_publication_has_an_unknown_outcome() -> TestResult {
    let dir = Directory::new()?;
    let live = dir.0.join("vault.sqlite3");
    let core = with_file_hook(&dir.0, move || {
        if live.exists() {
            return Err(ErrorCategory::StorageFailure);
        }
        Ok(())
    })?;
    assert_eq!(core.create().err(), Some(ErrorCategory::OutcomeUnknown));
    assert_eq!(core.create().err(), Some(ErrorCategory::StaleState));
    assert_vault_opens(&dir.0)
}

#[test]
fn a_session_lock_after_publication_has_an_unknown_outcome() -> TestResult {
    use std::sync::{OnceLock, Weak};

    let dir = Directory::new()?;
    let live = dir.0.join("vault.sqlite3");
    let created = Arc::new(OnceLock::<Weak<Vault>>::new());
    let core = Arc::new(with_file_hook(&dir.0, {
        let created = Arc::clone(&created);
        move || {
            if live.exists() {
                created.get().unwrap().upgrade().unwrap().lock()?;
            }
            Ok(())
        }
    })?);
    assert!(created.set(Arc::downgrade(&core)).is_ok());
    assert_eq!(core.create().err(), Some(ErrorCategory::OutcomeUnknown));
    assert_vault_opens(&dir.0)
}
