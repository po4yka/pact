// SPDX-License-Identifier: MPL-2.0

use super::{Directory, TestResult, answer, begin, id, pair, vault, version};
use crate::journal::{Entry, Phase, RETENTION_DAYS};
use pact_types::{ErrorCategory, RequestId};

#[test]
fn manual_cleanup_shrinks_multiple_indexes_and_keeps_replay_protection() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    save_large_history(&core)?;
    let before = core.unlock()?.journal_capacity.ok_or("no capacity")?;
    assert_eq!(before.events, 9);
    assert_eq!(before.removable_bytes, 131_072);
    assert_eq!(before.reserved_events, 1);
    assert!(!before.near_limit);
    let after = core
        .clean_journal()?
        .journal_capacity
        .ok_or("no capacity")?;
    assert_eq!(after.events, before.events);
    assert!(after.bytes < before.bytes);
    assert_eq!(after.removable_bytes, 0);
    let current = version(&dir)?;
    core.clean_journal()?;
    assert_eq!(version(&dir)?, current);
    core.lock()?;
    let next = vault(&dir.0, "")?;
    let rows = next.unlock()?.journal.ok_or("no journal")?;
    let row = rows.first().ok_or("no contact")?;
    assert_eq!(row.operations.len(), 4);
    assert!(
        row.operations
            .iter()
            .all(|op| op.bodies_removed && op.phase == Phase::Approved)
    );
    assert_eq!(
        next.legacy_begin(begin(false), 5).err(),
        Some(ErrorCategory::StaleState)
    );
    next.unlock()?;
    assert_eq!(
        next.record(answer(false), 6).err(),
        Some(ErrorCategory::StaleState)
    );
    Ok(())
}

fn sealed_records(dir: &Directory) -> Result<Vec<Vec<u8>>, rusqlite::Error> {
    let db = rusqlite::Connection::open(dir.0.join("vault.sqlite3"))?;
    let mut rows = db.prepare("SELECT sealed FROM records")?;
    rows.query_map([], |row| row.get(0))?.collect()
}

#[test]
fn manual_cleanup_leaves_no_removed_ciphertext_in_the_vault_files() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    save_large_history(&core)?;
    let before = sealed_records(&dir)?;
    let main = std::fs::read(dir.0.join("vault.sqlite3"))?;
    for row in &before {
        let mark = row.get(..64).unwrap_or(row);
        assert!(main.windows(mark.len()).any(|part| part == mark));
    }
    core.clean_journal()?;
    core.lock()?;
    let after = sealed_records(&dir)?;
    let removed: Vec<_> = before.iter().filter(|row| !after.contains(row)).collect();
    assert!(!removed.is_empty());
    for suffix in ["", "-wal"] {
        let Ok(file) = std::fs::read(dir.0.join(format!("vault.sqlite3{suffix}"))) else {
            continue;
        };
        for row in &removed {
            let mark = row.get(..64).unwrap_or(row);
            assert!(!file.windows(mark.len()).any(|part| part == mark));
        }
    }
    Ok(())
}

#[test]
fn cleanup_cannot_close_a_live_request_or_prevent_a_reply() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.legacy_begin(begin(true), 2)?;
    let open = core
        .clean_journal()?
        .journal_capacity
        .ok_or("no capacity")?;
    assert_eq!(open.reserved_events, 2);
    assert_eq!(open.removable_bytes, 0);
    core.record(answer(true), 3)?;
    assert_eq!(
        core.clean_journal()?
            .journal_capacity
            .ok_or("no journal")?
            .removable_bytes,
        0
    );
    let journal = core.read_journal()?.ok_or("no journal")?;
    assert_eq!(journal.outgoing(id(), 4)?.len(), 16_384);
    core.recover_journal(200)?;
    let cleaned = core.clean_journal()?;
    assert_eq!(
        cleaned
            .journal_capacity
            .ok_or("no journal")?
            .removable_bytes,
        0
    );
    let journal = core.read_journal()?.ok_or("no journal")?;
    assert!(journal.outgoing(id(), 4).is_err());
    assert!(journal.operations().all(|op| op.pending.request.is_empty()));
    Ok(())
}

#[test]
fn automatic_retention_runs_at_the_exact_boundary_after_restart() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.legacy_begin(begin(true), 2)?;
    core.record(answer(false), 3)?;
    core.lock()?;
    let next = vault(&dir.0, "")?;
    let deadline = 200 + u64::from(RETENTION_DAYS) * 86_400;
    let before = next
        .unlock_at(deadline - 1)?
        .journal_capacity
        .ok_or("no capacity")?;
    assert_eq!(before.removable_bytes, 32_768);
    let after = next
        .unlock_at(deadline)?
        .journal_capacity
        .ok_or("no capacity")?;
    assert_eq!(after.removable_bytes, 0);
    let reopened = vault(&dir.0, "")?;
    let contacts = reopened.unlock()?.journal.ok_or("missing journal")?;
    let op = contacts
        .first()
        .and_then(|c| c.operations.first())
        .ok_or("missing decision")?;
    assert_eq!(op.phase, Phase::Declined);
    assert!(op.bodies_removed);
    Ok(())
}

fn save_large_history(core: &crate::Vault) -> TestResult {
    for n in 1..=4 {
        let Entry::Begin(mut request) = begin(false) else {
            return Err("no request".into());
        };
        request.id = RequestId::from_bytes([n; 32]);
        let key = request.id;
        core.legacy_begin(Entry::Begin(request), 2)?;
        let Entry::Finish(_, result) = answer(true) else {
            return Err("no reply".into());
        };
        core.record(Entry::Finish(key, result), 3)?;
    }
    Ok(())
}
