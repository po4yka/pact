// SPDX-License-Identifier: MPL-2.0

use super::{
    Command, Directory, ErrorCategory, PoisonError, SPAWN, TestResult, Vault, fs, stop_child, vault,
};
use crate::controller::{Action, STORAGE, tx};
use rusqlite::{Connection, ErrorCode};

fn exhaust_pages(db: &Connection) -> Result<(), ErrorCategory> {
    let pages: i64 = db
        .query_row("PRAGMA page_count", [], |r| r.get(0))
        .map_err(|_| STORAGE)?;
    let cap: i64 = db
        .query_row("PRAGMA max_page_count=1", [], |r| r.get(0))
        .map_err(|_| STORAGE)?;
    assert_eq!(pages, cap);
    db.execute_batch(
        "CREATE TEMP TRIGGER exhaust AFTER INSERT ON main.bootstrap
         BEGIN
             INSERT INTO records(id, sealed)
             SELECT randomblob(32), zeroblob(4096) FROM records;
         END;",
    )
    .map_err(|_| STORAGE)?;
    let error = db
        .execute(
            "INSERT OR REPLACE INTO bootstrap SELECT * FROM bootstrap",
            [],
        )
        .err()
        .ok_or(STORAGE)?;
    assert_eq!(error.sqlite_error_code(), Some(ErrorCode::DiskFull));
    assert!(db.is_autocommit());
    Ok(())
}

#[test]
fn full_database_during_manifest_write_keeps_the_last_anchored_generation() -> TestResult {
    for action in [Action::Label("lost"), Action::Rotate] {
        let dir = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("saved")?;
        let anchor = fs::read(dir.0.join("test-anchor-b"))?;
        let mut injected = false;
        let result = core.perform(action.payload_hash()?, false, true, |op, lease| {
            let (db, snapshot, key) = op.authenticated(lease, false)?;
            exhaust_pages(&db)?;
            injected = true;
            op.update(lease, db, snapshot, &key, action)
                .map(|state| (state, ()))
        });
        assert!(injected);
        assert_eq!(result.err(), Some(STORAGE));
        assert_eq!(core.verify_seed().err(), Some(ErrorCategory::Locked));
        assert_eq!(fs::read(dir.0.join("test-anchor-b"))?, anchor);
        assert_eq!(
            dir.0.join("test-key-b").try_exists()?,
            matches!(action, Action::Rotate)
        );
        let reopened = vault(&dir.0, "")?;
        assert_eq!(reopened.unlock()?.label, "saved");
        assert_eq!(reopened.verify_seed()?.key_generation, 1);
        assert!(!dir.0.join("test-key-b").try_exists()?);
        assert_eq!(reopened.rotate()?.key_generation, 2);
        assert_eq!(vault(&dir.0, "")?.unlock()?.label, "saved");
    }
    Ok(())
}

#[test]
fn inaccessible_wal_does_not_create_a_second_vault_or_replace_keys() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.set_label("saved")?;
    let original = fs::read(dir.0.join("test-key-a"))?;
    let wal = dir.0.join("vault.sqlite3-wal");
    fs::create_dir(&wal)?;
    assert_eq!(core.set_label("lost").err(), Some(STORAGE));
    assert_eq!(core.rotate().err(), Some(ErrorCategory::Locked));
    let next = vault(&dir.0, "must-not-open")?;
    assert!(next.create().is_err());
    assert_eq!(next.unlock().err(), Some(STORAGE));
    assert_eq!(fs::read(dir.0.join("test-key-a"))?, original);
    fs::remove_dir(wal)?;
    let reopened = vault(&dir.0, "")?;
    assert_eq!(reopened.unlock()?.label, "saved");
    assert_eq!(reopened.set_label("retry")?.label, "retry");
    Ok(())
}

fn flush_and_stop(core: &Vault) -> TestResult {
    core.perform::<()>(
        Action::Label("lost").payload_hash()?,
        false,
        true,
        |op, lease| {
            let (db, mut snapshot, key) = op.authenticated(lease, false)?;
            let transaction = tx(&db)?;
            snapshot.boot.version = snapshot.boot.version.checked_add(1).ok_or(STORAGE)?;
            snapshot.set_label("lost")?;
            snapshot.write(&transaction, &key)?;
            transaction.cache_flush().map_err(|_| STORAGE)?;
            stop_child(80)
        },
    )?;
    Ok(())
}

#[test]
fn death_with_flushed_uncommitted_wal_frames_recovers_only_the_previous_label() -> TestResult {
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    let dir = Directory::unshared()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.set_label("saved")?;
    core.lock()?;
    let status = Command::new(std::env::current_exe()?)
        .args(["--exact", "controller::tests::child_process"])
        .env("PACT_TEST_VAULT_DIR", &dir.0)
        .env("PACT_TEST_VAULT_FAULT", "uncommitted-wal")
        .status()?;
    assert_eq!(status.code(), Some(80));
    assert!(fs::metadata(dir.0.join("vault.sqlite3-wal"))?.len() > 32);
    let reopened = vault(&dir.0, "")?;
    assert_eq!(reopened.unlock()?.label, "saved");
    assert_eq!(reopened.set_label("retry")?.label, "retry");
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "retry");
    Ok(())
}

pub(super) fn run_child(core: &Vault, fault: &str, action: Option<&std::ffi::OsStr>) -> TestResult {
    if let Some(action) = action {
        core.unlock()?;
        super::journal::write_in_child(core, action.to_str().ok_or("invalid action")?)?;
    } else if fault == "setup" {
        core.create()?;
    } else if fault == "uncommitted-wal" {
        core.unlock()?;
        flush_and_stop(core)?;
    } else if fault.starts_with("seed-") {
        core.unlock()?;
        core.rotate_recipient()?;
    } else {
        core.unlock()?;
        core.rotate()?;
    }
    Err("the process did not reach its injection point".into())
}
