// SPDX-License-Identifier: MPL-2.0

//! The rollback anchor (`docs/VAULT-AND-ARCHIVE.md`, Rollback anchor): an older
//! database with its matching keys does not open, and a process stop on either
//! side of a commit or an anchor write recovers.

use std::fs;
use std::path::Path;
use std::process::Command;
use std::sync::PoisonError;

use pact_types::ErrorCategory;

use super::{Directory, SPAWN, TestResult, vault};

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
    // One and two later commits put the newer anchor in the other slot and in the same slot.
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
    // One and two later commits put the newer anchor in the other slot and in the same slot.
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
