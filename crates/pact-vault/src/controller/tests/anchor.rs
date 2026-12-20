// SPDX-License-Identifier: MPL-2.0

//! The rollback anchor (`docs/VAULT-AND-ARCHIVE.md`, Rollback anchor): an older
//! database with its matching keys does not open, and a process stop on either
//! side of a commit or an anchor write recovers.

use std::fs;
use std::path::Path;
use std::process::Command;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Barrier, PoisonError};

use pact_crypto::secure_storage::{CheckedStorage, SecretItem};
use pact_types::ErrorCategory;

use super::{Directory, SPAWN, TestResult, TestSlots, Vault, vault};

/// Copies the live database and its WAL, as an attacker with write access to the sandbox can.
fn copy_database(from: &Path, to: &Path) -> TestResult {
    copy_database_as(from, to, "vault.sqlite3")
}

fn copy_database_as(from: &Path, to: &Path, target: &str) -> TestResult {
    for suffix in ["", "-wal", "-shm"] {
        let _absent = fs::remove_file(to.join(format!("{target}{suffix}")));
        let source = from.join(format!("vault.sqlite3{suffix}"));
        if source.try_exists()? {
            fs::copy(source, to.join(format!("{target}{suffix}")))?;
        }
    }
    Ok(())
}

#[test]
fn an_older_live_database_as_the_setup_database_is_rejected() -> TestResult {
    for (later, delete_anchors) in [(1, false), (2, false), (1, true)] {
        let dir = Directory::new()?;
        let saved = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("old")?;
        core.lock()?;
        copy_database(&dir.0, &saved.0)?;
        let core = vault(&dir.0, "")?;
        core.unlock()?;
        for _ in 0..later {
            core.set_label("new")?;
        }
        core.lock()?;
        for suffix in ["", "-wal", "-shm"] {
            let _absent = fs::remove_file(dir.0.join(format!("vault.sqlite3{suffix}")));
        }
        if delete_anchors {
            for name in ["test-anchor-a", "test-anchor-b"] {
                let _absent = fs::remove_file(dir.0.join(name));
            }
        }
        copy_database_as(&saved.0, &dir.0, "setup.sqlite3")?;
        assert!(dir.0.join("setup.sqlite3").try_exists()?);
        let anchors = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        let expected = if delete_anchors {
            ErrorCategory::StorageFailure
        } else {
            ErrorCategory::InvalidEvidence
        };
        assert_eq!(
            vault(&dir.0, "")?.create().err(),
            Some(expected),
            "{later} {delete_anchors}"
        );
        assert!(!dir.0.join("vault.sqlite3").try_exists()?);
        let after = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        assert_eq!(format!("{anchors:?}"), format!("{after:?}"));
    }
    Ok(())
}

#[test]
fn an_anchor_with_the_same_version_and_another_digest_is_rejected() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.set_label("two")?;
    core.lock()?;
    let path = dir.0.join("test-anchor-b");
    let mut anchor = fs::read(&path)?;
    assert_eq!(anchor.get(..8), Some(&2_u64.to_be_bytes()[..]));
    if let Some(last) = anchor.last_mut() {
        *last ^= 1;
    }
    fs::write(&path, anchor)?;
    fs::write(dir.0.join("test-key-b"), [17; 32])?;
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    assert!(dir.0.join("test-key-b").try_exists()?);
    Ok(())
}

#[test]
fn an_older_complete_database_is_rejected_without_slot_cleanup() -> TestResult {
    for later in 1..=2 {
        let dir = Directory::new()?;
        let saved = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("old")?;
        core.lock()?;
        copy_database(&dir.0, &saved.0)?;
        let core = vault(&dir.0, "")?;
        core.unlock()?;
        for _ in 0..later {
            core.set_label("new")?;
        }
        core.lock()?;
        let anchors = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        fs::write(dir.0.join("test-key-b"), [17; 32])?;
        copy_database(&saved.0, &dir.0)?;
        assert!(
            matches!(
                vault(&dir.0, "")?.unlock(),
                Err(ErrorCategory::InvalidEvidence)
            ),
            "{later}"
        );
        assert!(dir.0.join("test-key-b").try_exists()?);
        let after = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        assert_eq!(format!("{anchors:?}"), format!("{after:?}"));
    }
    Ok(())
}

#[test]
fn a_vault_without_its_anchor_does_not_open() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    for name in ["test-anchor-a", "test-anchor-b"] {
        let _absent = fs::remove_file(dir.0.join(name));
    }
    fs::write(dir.0.join("test-key-b"), [17; 32])?;
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::StorageFailure)
    ));
    assert!(dir.0.join("test-key-b").try_exists()?);
    Ok(())
}

#[test]
fn an_anchor_of_an_earlier_vault_is_replaced_at_setup() -> TestResult {
    let dir = Directory::new()?;
    fs::write(dir.0.join("test-anchor-a"), [5; 72])?;
    fs::write(dir.0.join("test-anchor-b"), [6; 72])?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.set_label("fresh")?;
    core.lock()?;
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "fresh");
    Ok(())
}

#[test]
fn interrupted_setup_and_both_sides_of_commit_recover() -> TestResult {
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    for (fault, code, generation) in [
        ("setup", 73, 1),
        ("before-commit", 71, 1),
        ("mid-transaction", 74, 1),
        ("after-commit", 72, 2),
        ("before-anchor", 75, 2),
        ("after-anchor", 76, 2),
    ] {
        let dir = Directory::unshared()?;
        if fault != "setup" {
            let core = vault(&dir.0, "")?;
            core.create()?;
            core.set_label("survives process death")?;
        }
        let status = Command::new(std::env::current_exe()?)
            .args(["--exact", "controller::tests::child_process"])
            .env("PACT_TEST_VAULT_DIR", &dir.0)
            .env("PACT_TEST_VAULT_FAULT", fault)
            .status()?;
        assert_eq!(status.code(), Some(code));
        let restarted = vault(&dir.0, "")?;
        let status = if fault == "setup" {
            restarted.create()?
        } else {
            restarted.unlock()?
        };
        assert_eq!(status.key_generation, generation);
        if fault != "setup" {
            assert_eq!(status.label, "survives process death");
        }
        restarted.verify_seed()?;
        assert_eq!(dir.0.join("test-key-b").try_exists()?, generation == 2);
        assert_eq!(dir.0.join("test-key-a").try_exists()?, generation == 1);
    }
    Ok(())
}

/// The child commits the next version, writes its anchor, and stops before it
/// deletes the previous anchor.
#[test]
fn an_older_database_is_rejected_while_both_anchors_exist() -> TestResult {
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    let dir = Directory::unshared()?;
    let saved = Directory::unshared()?;
    {
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("old")?;
        core.lock()?;
    }
    copy_database(&dir.0, &saved.0)?;
    let status = Command::new(std::env::current_exe()?)
        .args(["--exact", "controller::tests::child_process"])
        .env("PACT_TEST_VAULT_DIR", &dir.0)
        .env("PACT_TEST_VAULT_FAULT", "after-anchor")
        .status()?;
    assert_eq!(status.code(), Some(76));
    let anchors = [
        fs::read(dir.0.join("test-anchor-a"))?,
        fs::read(dir.0.join("test-anchor-b"))?,
    ];
    copy_database(&saved.0, &dir.0)?;
    assert_eq!(
        vault(&dir.0, "")?.unlock().map(|status| status.label).err(),
        Some(ErrorCategory::InvalidEvidence)
    );
    assert!(dir.0.join("test-key-b").try_exists()?);
    let after = [
        fs::read(dir.0.join("test-anchor-a"))?,
        fs::read(dir.0.join("test-anchor-b"))?,
    ];
    assert_eq!(anchors, after);
    Ok(())
}

/// A vault whose storage runs `on_protect` before each protect.
pub(super) fn hooked(
    dir: &Path,
    on_protect: impl Fn(SecretItem) -> Result<(), ErrorCategory> + Send + Sync + 'static,
) -> Result<Vault, ErrorCategory> {
    let slots = TestSlots {
        root: dir.to_owned(),
        fault: String::new(),
        on_open: None,
        on_protect: Some(Box::new(on_protect)),
    };
    Vault::new(
        Box::new(|| Ok(0)),
        Box::new(|| Ok(None)),
        dir.to_owned(),
        CheckedStorage::new(Arc::new(slots)),
        Box::new(|| Ok(())),
    )
}

fn is_anchor(item: SecretItem) -> bool {
    matches!(item, SecretItem::VaultAnchorA | SecretItem::VaultAnchorB)
}

#[test]
fn an_anchor_failure_after_a_commit_is_an_unknown_outcome() -> TestResult {
    for rotate in [false, true] {
        let dir = Directory::new()?;
        vault(&dir.0, "")?.create()?;
        let failing = hooked(&dir.0, |item| {
            if is_anchor(item) {
                Err(ErrorCategory::Locked)
            } else {
                Ok(())
            }
        })?;
        assert_eq!(failing.unlock()?.label, "");
        let result = if rotate {
            failing.rotate()
        } else {
            failing.set_label("committed")
        };
        assert_eq!(
            result.err(),
            Some(ErrorCategory::OutcomeUnknown),
            "{rotate}"
        );
        assert!(dir.0.join("test-key-a").try_exists()?);
        drop(failing);
        let reopened = vault(&dir.0, "")?.unlock()?;
        assert_eq!(reopened.key_generation, if rotate { 2 } else { 1 });
        assert_eq!(reopened.label, if rotate { "" } else { "committed" });
        assert_eq!(dir.0.join("test-key-a").try_exists()?, !rotate);
    }
    Ok(())
}

#[test]
fn a_transient_anchor_failure_is_retried_before_the_release() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    let failed = Arc::new(AtomicBool::new(false));
    let core = hooked(&dir.0, {
        let failed = Arc::clone(&failed);
        move |item| {
            let first = is_anchor(item) && !failed.swap(true, Ordering::AcqRel);
            if first {
                Err(ErrorCategory::StorageFailure)
            } else {
                Ok(())
            }
        }
    })?;
    core.unlock()?;
    assert_eq!(core.set_label("retried")?.label, "retried");
    assert!(failed.load(Ordering::Acquire));
    core.lock()?;
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "retried");
    Ok(())
}

#[test]
fn a_lock_after_a_commit_is_an_unknown_outcome_not_a_cancellation() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    let armed = Arc::new(AtomicBool::new(false));
    let started = Arc::new(Barrier::new(2));
    let resume = Arc::new(Barrier::new(2));
    let core = Arc::new(hooked(&dir.0, {
        let (armed, started, resume) = (
            Arc::clone(&armed),
            Arc::clone(&started),
            Arc::clone(&resume),
        );
        move |item| {
            if is_anchor(item) && armed.swap(false, Ordering::AcqRel) {
                started.wait();
                resume.wait();
            }
            Ok(())
        }
    })?);
    core.unlock()?;
    armed.store(true, Ordering::Release);
    let task = {
        let core = Arc::clone(&core);
        std::thread::spawn(move || core.set_label("committed"))
    };
    started.wait();
    core.lock()?;
    resume.wait();
    let result = task.join().map_err(|_| "the task panicked")?;
    assert_eq!(result.err(), Some(ErrorCategory::OutcomeUnknown));
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "committed");
    Ok(())
}

#[test]
fn a_late_delete_error_retries_only_the_retired_anchor() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    let writer = vault(&dir.0, "late-delete")?;
    writer.unlock()?;
    assert_eq!(writer.set_label("committed")?.label, "committed");
    assert!(!dir.0.join("test-anchor-a").try_exists()?);
    assert!(dir.0.join("test-anchor-b").try_exists()?);
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "committed");
    Ok(())
}

#[test]
fn staged_files_never_authorize_cleanup_of_published_keys() -> TestResult {
    for stale in [true, false] {
        let dir = Directory::new()?;
        let saved = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        copy_database(&dir.0, &saved.0)?;
        if stale {
            core.set_label("after")?;
        }
        core.lock()?;
        let key = fs::read(dir.0.join("test-key-a"))?;
        let seed = fs::read(dir.0.join("test-seed-a"))?;
        fs::rename(dir.0.join("vault.sqlite3"), dir.0.join("restore.sqlite3"))?;
        copy_database_as(&saved.0, &dir.0, "setup.sqlite3")?;
        for slot in [SecretItem::VaultDekA, SecretItem::RecipientSeedA] {
            let (result, deleted) = super::create_with_lost(&dir.0, &[slot])?;
            assert_eq!(result, Err(ErrorCategory::StorageFailure));
            assert_eq!(deleted, []);
            assert_eq!(fs::read(dir.0.join("test-key-a"))?, key);
            assert_eq!(fs::read(dir.0.join("test-seed-a"))?, seed);
        }
        fs::remove_file(dir.0.join("test-key-a"))?;
        let (result, deleted) = super::create_with_lost(&dir.0, &[])?;
        assert_eq!(result, Err(ErrorCategory::StorageFailure));
        assert_eq!(deleted, []);
        assert_eq!(fs::read(dir.0.join("test-seed-a"))?, seed);
    }
    Ok(())
}

#[test]
fn setup_with_a_single_matching_anchor_and_both_keys_can_resume() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.lock()?;
    assert!(!dir.0.join("test-anchor-b").try_exists()?);
    fs::rename(dir.0.join("vault.sqlite3"), dir.0.join("setup.sqlite3"))?;
    let (result, deleted) = super::create_with_lost(&dir.0, &[])?;
    assert_eq!(result, Ok(1));
    assert_eq!(deleted, []);
    super::assert_vault_opens(&dir.0)
}

#[test]
fn incomplete_setup_markers_survive_repeated_stops_without_authorizing_cleanup() -> TestResult {
    let dir = Directory::new()?;
    let stop_at = |target| {
        hooked(&dir.0, move |item| {
            if item == target {
                return Err(ErrorCategory::Cancelled);
            }
            Ok(())
        })
    };
    for target in [
        SecretItem::VaultAnchorB,
        SecretItem::RecipientSeedA,
        SecretItem::VaultAnchorA,
    ] {
        assert_eq!(
            stop_at(target)?.create().err(),
            Some(ErrorCategory::Cancelled)
        );
    }
    let dek = fs::read(dir.0.join("test-key-a"))?;
    let (result, deleted) = super::create_with_lost(&dir.0, &[SecretItem::VaultDekA])?;
    assert_eq!(result, Err(ErrorCategory::StorageFailure));
    assert_eq!(deleted, []);
    assert_eq!(vault(&dir.0, "")?.create()?.key_generation, 1);
    assert_eq!(fs::read(dir.0.join("test-key-a"))?, dek);
    super::assert_vault_opens(&dir.0)
}
