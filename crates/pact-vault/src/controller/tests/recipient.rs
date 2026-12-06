// SPDX-License-Identifier: MPL-2.0

use super::{Arc, Connection, Directory, ErrorCategory, Mutex, TestResult, Vault, fs, vault};
use crate::BootTime;

#[test]
fn replaced_seed_does_not_match_its_vault_binding() -> TestResult {
    let dir = Directory::new()?;
    let reopened = vault(&dir.0, "")?;
    reopened.create()?;
    fs::write(dir.0.join("test-seed-a"), [23; 32])?;
    assert!(matches!(
        reopened.verify_seed(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    Ok(())
}

fn at(millis: u64) -> BootTime {
    BootTime {
        boot: [7; 32],
        millis,
    }
}

fn timed(dir: &Directory, time: &Arc<Mutex<BootTime>>) -> Result<Vault, ErrorCategory> {
    let mut v = vault(&dir.0, "")?;
    let time = time.clone();
    v.clock = Box::new(move || Ok(time.lock().ok().map(|t| *t)));
    Ok(v)
}

#[test]
fn rotation_and_restart_preserve_the_exclusive_cutoff() -> TestResult {
    let dir = Directory::new()?;
    let time = Arc::new(Mutex::new(at(100)));
    let v = timed(&dir, &time)?;
    v.create()?;
    let (_, first) = v.recipient_public()?;
    let state = v.rotate_recipient()?;
    assert_eq!(state.key_generation, 1);
    assert_eq!(state.recipient_generation, 2);
    assert_eq!(state.retiring_generation, Some(1));
    let (_, second) = v.recipient_public()?;
    assert_ne!(first, second);
    for name in ["test-seed-a", "test-seed-b"] {
        let bytes = fs::read(dir.0.join(name))?;
        super::assert_database_omits(&dir.0, &[&bytes])?;
    }
    v.rotate()?;
    v.lock()?;
    *time.lock().map_err(|_| "clock")? = at(86_400_099);
    let restarted = timed(&dir, &time)?;
    assert_eq!(restarted.unlock()?.retiring_generation, Some(1));
    *time.lock().map_err(|_| "clock")? = at(86_400_100);
    assert_eq!(restarted.verify_seed()?.retiring_generation, None);
    assert!(!dir.0.join("test-seed-a").exists());
    assert_eq!(restarted.recipient_public()?, (2, second));
    Ok(())
}

#[test]
fn second_rotation_and_stale_review_cannot_restore_a_closed_generation() -> TestResult {
    let dir = Directory::new()?;
    let time = Arc::new(Mutex::new(at(100)));
    let v = timed(&dir, &time)?;
    v.create()?;
    let other = timed(&dir, &time)?;
    other.unlock()?;
    let first = v.recipient_public()?.1;
    v.rotate_recipient()?;
    assert!(matches!(
        other.rotate_recipient(),
        Err(ErrorCategory::StaleState)
    ));
    assert_eq!(v.rotate_recipient()?.retiring_generation, Some(2));
    let (generation, third) = v.recipient_public()?;
    assert_ne!(first, third);
    assert_eq!(generation, 3);
    Ok(())
}

#[test]
fn a_failed_delete_stays_closed_even_after_restart_and_clock_rollback() -> TestResult {
    let dir = Directory::new()?;
    let time = Arc::new(Mutex::new(at(1)));
    let v = timed(&dir, &time)?;
    v.create()?;
    v.rotate_recipient()?;
    let slot = dir.0.join("test-seed-a");
    let parked = dir.0.join("test-interrupted-delete");
    fs::rename(&slot, &parked)?;
    fs::create_dir(&slot)?;
    *time.lock().map_err(|_| "clock")? = at(86_400_001);
    assert!(v.verify_seed().is_err());
    assert!(v.rotate_recipient().is_err());
    fs::remove_dir(&slot)?;
    fs::rename(parked, &slot)?;
    *time.lock().map_err(|_| "clock")? = at(2);
    let restarted = timed(&dir, &time)?;
    assert_eq!(restarted.unlock()?.retiring_generation, None);
    assert!(!slot.exists());
    assert_eq!(restarted.rotate_recipient()?.recipient_generation, 3);
    Ok(())
}

#[test]
fn refuses_an_old_schema_before_opening_or_cleaning_any_slot() -> TestResult {
    let dir = Directory::new()?;
    let v = vault(&dir.0, "")?;
    v.create()?;
    v.lock()?;
    let path = dir.0.join("vault.sqlite3");
    Connection::open(&path)?.pragma_update(None, "user_version", 0)?;
    let original = fs::read(dir.0.join("test-seed-a"))?;
    let check = vault(&dir.0, "must-not-open")?;
    assert!(matches!(
        check.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    assert!(check.create().is_err());
    fs::rename(path, dir.0.join("setup.sqlite3"))?;
    assert!(check.create().is_err());
    assert_eq!(fs::read(dir.0.join("test-seed-a"))?, original);
    Ok(())
}

#[test]
fn a_crash_before_the_first_schema_commit_can_resume_only_without_slots() -> TestResult {
    let dir = Directory::new()?;
    fs::write(dir.0.join("setup.sqlite3"), [])?;
    let slot = dir.0.join("test-seed-a");
    fs::write(&slot, [17; 32])?;
    let v = vault(&dir.0, "")?;
    assert!(v.create().is_err());
    assert_eq!(fs::read(&slot)?, [17; 32]);
    fs::remove_file(slot)?;
    v.create()?;
    Ok(())
}

#[test]
fn death_on_either_side_of_recipient_commit_preserves_one_verified_key() -> TestResult {
    let _exclusive = super::SPAWN
        .write()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    for (fault, code, generation) in [("seed-staged", 78, 1), ("seed-closed", 79, 2)] {
        let dir = Directory::unshared()?;
        vault(&dir.0, "")?.create()?;
        let status = std::process::Command::new(std::env::current_exe()?)
            .args(["--exact", "controller::tests::child_process"])
            .env("PACT_TEST_VAULT_DIR", &dir.0)
            .env("PACT_TEST_VAULT_FAULT", fault)
            .status()?;
        assert_eq!(status.code(), Some(code));
        assert!(dir.0.join("test-seed-a").try_exists()?);
        assert!(dir.0.join("test-seed-b").try_exists()?);
        let live = vault(&dir.0, "")?;
        assert_eq!(live.unlock()?.recipient_generation, generation);
        live.verify_seed()?;
        assert_eq!(dir.0.join("test-seed-a").try_exists()?, generation == 1);
        assert_eq!(dir.0.join("test-seed-b").try_exists()?, generation == 2);
    }
    Ok(())
}

#[test]
fn a_cancelled_clock_cannot_activate_a_successor() -> TestResult {
    let dir = Directory::new()?;
    let mut v = vault(&dir.0, "")?;
    v.create()?;
    v.clock = Box::new(|| Err(ErrorCategory::Cancelled));
    assert!(matches!(
        v.rotate_recipient(),
        Err(ErrorCategory::Cancelled)
    ));
    assert_eq!(v.unlock()?.recipient_generation, 1);
    assert!(!dir.0.join("test-seed-b").try_exists()?);
    Ok(())
}

#[test]
fn setup_inventory_does_not_open_an_orphan_seed() -> TestResult {
    let dir = Directory::new()?;
    let seed_path = dir.0.join("test-seed-a");
    fs::write(&seed_path, [7; 32])?;
    assert!(matches!(
        vault(&dir.0, "must-not-open")?.create(),
        Err(ErrorCategory::StorageFailure)
    ));
    assert!(seed_path.try_exists()?);
    Ok(())
}
