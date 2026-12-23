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
        Box::new(|| Ok(0)),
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

#[test]
fn publication_rejects_a_wal_from_an_earlier_snapshot() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    let live = dir.0.join("vault.sqlite3");
    let wal = dir.0.join("vault.sqlite3-wal");
    let db = Connection::open(&live)?;
    let _: i64 = db.query_row("SELECT count(*) FROM records", [], |r| r.get(0))?;
    core.set_label("before")?;
    let old = fs::read(&wal)?;
    drop(db);
    core.set_label("after")?;
    core.lock()?;
    fs::rename(&live, dir.0.join("setup.sqlite3"))?;
    fs::write(&wal, &old)?;
    assert_eq!(
        vault(&dir.0, "")?.create().err(),
        Some(ErrorCategory::StaleState)
    );
    assert!(!live.try_exists()?);
    assert_eq!(fs::read(&wal)?, old);
    fs::remove_file(wal)?;
    assert_eq!(vault(&dir.0, "")?.create()?.label, "after");
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "after");
    Ok(())
}

#[test]
fn setup_rechecks_the_destination_at_publication() -> TestResult {
    for suffix in ["wal", "shm", "journal"] {
        let dir = Directory::new()?;
        let sidecar = dir.0.join(format!("vault.sqlite3-{suffix}"));
        let core = hooked(&dir.0, {
            let file = sidecar.clone();
            move |item| {
                if item == SecretItem::RecipientSeedA {
                    fs::write(&file, b"other").map_err(|_| ErrorCategory::StorageFailure)?;
                }
                Ok(())
            }
        })?;
        assert_eq!(core.create().err(), Some(ErrorCategory::StaleState));
        assert_eq!(fs::read(&sidecar)?, b"other");
        assert!(!dir.0.join("vault.sqlite3").try_exists()?);
        fs::remove_file(sidecar)?;
        vault(&dir.0, "")?.create()?;
        assert_vault_opens(&dir.0)?;
    }
    Ok(())
}

#[test]
fn a_missing_anchor_after_publication_prevents_release() -> TestResult {
    let dir = Directory::new()?;
    let live = dir.0.join("vault.sqlite3");
    let anchor = dir.0.join("test-anchor-a");
    let core = with_file_hook(&dir.0, move || {
        if live.exists() && anchor.exists() {
            fs::remove_file(&anchor).map_err(|_| ErrorCategory::StorageFailure)?;
        }
        Ok(())
    })?;
    assert_eq!(core.create().err(), Some(ErrorCategory::OutcomeUnknown));
    assert_eq!(core.unlock().err(), Some(ErrorCategory::StorageFailure));
    Ok(())
}

#[cfg(feature = "test-exchange")]
#[test]
fn interrupted_trial_reset_has_no_overlap_and_reports_the_commit() -> TestResult {
    let dir = Directory::new()?;
    let first = vault(&dir.0, "")?;
    first.create()?;
    first.lock()?;
    let second_anchor = dir.0.join("test-anchor-b");
    let mut resetting = with_file_hook(&dir.0, move || {
        if second_anchor.exists() {
            return Err(ErrorCategory::StorageFailure);
        }
        Ok(())
    })?;
    resetting.clock = Box::new(|| {
        Ok(Some(crate::BootTime {
            boot: [1; 32],
            millis: 300,
        }))
    });
    let result = resetting.start_trial().err();
    let mut check = vault(&dir.0, "")?;
    check.clock = Box::new(|| {
        Ok(Some(crate::BootTime {
            boot: [1; 32],
            millis: 301,
        }))
    });
    let status = check.unlock()?;
    assert_eq!(status.recipient_generation, 2);
    assert_eq!(status.retiring_generation, None);
    assert!(!dir.0.join("test-seed-a").try_exists()?);
    assert_eq!(result, Some(ErrorCategory::OutcomeUnknown));
    check.verify_seed()?;
    Ok(())
}

#[test]
fn entry_does_not_create_open_or_overwrite_a_vault() -> TestResult {
    use crate::VaultEntry;
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    assert_eq!(core.entry()?, VaultEntry::Create);
    assert!(!dir.0.join("setup.sqlite3").try_exists()?);
    assert!(!dir.0.join("vault.sqlite3").try_exists()?);
    fs::write(dir.0.join("setup.sqlite3"), [])?;
    assert_eq!(core.entry()?, VaultEntry::Resume);
    core.create()?;
    let next = vault(&dir.0, "")?;
    assert_eq!(next.entry()?, VaultEntry::Unlock);
    assert_eq!(next.rotate().err(), Some(ErrorCategory::Locked));
    next.lock()?;
    assert_eq!(next.entry(), Err(ErrorCategory::Locked));
    assert_vault_opens(&dir.0)
}

#[test]
fn ambiguous_or_inaccessible_storage_never_offers_initial_setup() -> TestResult {
    for name in ["vault.sqlite3-wal", "setup.sqlite3-shm"] {
        let dir = Directory::new()?;
        fs::write(dir.0.join(name), [1])?;
        fs::write(dir.0.join("test-key-a"), [1])?;
        let core = vault(&dir.0, "")?;
        assert_eq!(core.entry(), Err(ErrorCategory::StaleState));
        assert_eq!(core.reset(), Err(ErrorCategory::StaleState));
        assert_eq!(fs::read(dir.0.join(name))?, [1]);
        assert!(dir.0.join("test-key-a").try_exists()?);
    }
    let dir = Directory::new()?;
    fs::write(dir.0.join("test-key-a"), [1])?;
    let core = with_file_hook(&dir.0, || Err(ErrorCategory::StorageFailure))?;
    assert_eq!(core.entry(), Err(ErrorCategory::StorageFailure));
    assert_eq!(core.reset(), Err(ErrorCategory::StorageFailure));
    assert!(dir.0.join("test-key-a").try_exists()?);
    Ok(())
}

#[test]
fn keys_without_a_database_stay_until_an_explicit_reset() -> TestResult {
    use crate::VaultEntry;
    for name in ["test-key-a", "test-seed-b", "test-anchor-a"] {
        let dir = Directory::new()?;
        fs::write(dir.0.join(name), [1])?;
        let core = vault(&dir.0, "")?;
        assert_eq!(core.entry()?, VaultEntry::Orphaned);
        assert_eq!(fs::read(dir.0.join(name))?, [1]);
        core.reset()?;
        assert!(!dir.0.join(name).try_exists()?);
        assert_eq!(core.entry()?, VaultEntry::Create);
    }
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    fs::remove_file(dir.0.join("vault.sqlite3"))?;
    let core = vault(&dir.0, "")?;
    assert_eq!(core.entry()?, VaultEntry::Orphaned);
    assert!(core.create().is_err());
    core.reset()?;
    core.create()?;
    assert_vault_opens(&dir.0)
}

#[test]
fn a_reset_refuses_each_state_that_has_a_database_or_a_closed_handle() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    assert_eq!(core.reset(), Err(ErrorCategory::StaleState));
    fs::write(dir.0.join("setup.sqlite3"), [])?;
    assert_eq!(core.reset(), Err(ErrorCategory::StaleState));
    core.create()?;
    let next = vault(&dir.0, "")?;
    assert_eq!(next.reset(), Err(ErrorCategory::StaleState));
    next.lock()?;
    assert_eq!(next.reset(), Err(ErrorCategory::Locked));
    assert_vault_opens(&dir.0)
}

#[test]
fn an_interrupted_reset_completes_on_the_next_call() -> TestResult {
    use crate::VaultEntry;
    let dir = Directory::new()?;
    for name in ["test-key-a", "test-anchor-a", "test-anchor-b"] {
        fs::write(dir.0.join(name), [1])?;
    }
    let failing = vault(&dir.0, "late-delete")?;
    assert_eq!(failing.reset(), Err(ErrorCategory::StorageFailure));
    assert!(dir.0.join("test-anchor-b").try_exists()?);
    let core = vault(&dir.0, "")?;
    assert_eq!(core.entry()?, VaultEntry::Orphaned);
    core.reset()?;
    core.create()?;
    assert_vault_opens(&dir.0)
}
