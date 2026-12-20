// SPDX-License-Identifier: MPL-2.0

use super::{Directory, TestResult, vault};
use crate::controller::{PayloadHash, digest};
use crate::journal::{Access, Contact, Entry, Outcome, Pending, Phase, TrustChange};
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, RelationshipId, RequestId, TrustStateHash,
};
use rusqlite::Connection;
use zeroize::Zeroizing;

mod cleanup;
mod delivery;
mod timing;

const LABEL: &str = "private contact label";
fn peer() -> RelationshipId {
    RelationshipId::from_bytes([1; 32])
}
fn id() -> RequestId {
    RequestId::from_bytes([2; 32])
}
fn head(n: u8) -> TrustStateHash {
    TrustStateHash::from_bytes([n; 64])
}
fn pair() -> Entry {
    Entry::Pair(Contact {
        relationship: peer(),
        device: DeviceId::from_bytes([4; 32]),
        pin: KeyBundleHash::from_bytes([5; 64]),
        label: Zeroizing::new(LABEL.to_owned()),
        head: head(1),
    })
}
fn change(previous: u8, next: u8, access: Access) -> Entry {
    Entry::Change(TrustChange {
        relationship: peer(),
        previous: head(previous),
        head: head(next),
        access,
    })
}
fn begin(incoming: bool) -> Entry {
    begin_with_request(incoming, vec![17; 16_384])
}
fn begin_with_request(incoming: bool, request: Vec<u8>) -> Entry {
    Entry::Begin(Pending {
        relationship: peer(),
        head: head(1),
        id: id(),
        incoming,
        deadline: 200,
        request: Zeroizing::new(request),
    })
}
fn answer(approved: bool) -> Entry {
    Entry::Finish(
        id(),
        Outcome::Answer {
            approved,
            reply: Zeroizing::new(vec![42; 16_384]),
        },
    )
}
fn version(dir: &Directory) -> Result<Vec<u8>, rusqlite::Error> {
    Connection::open(dir.0.join("vault.sqlite3"))?.query_row(
        "SELECT version FROM bootstrap",
        [],
        |row| row.get(0),
    )
}

fn check_before_first_write(core: &super::Vault, dir: &Directory, explicit: bool) -> TestResult {
    let old = version(dir)?;
    assert!(core.read_journal()?.is_none());
    assert_eq!(version(dir)?, old);
    if explicit {
        assert!(
            core.migrate_journal()?
                .journal
                .is_some_and(|rows| rows.is_empty())
        );
        let migrated = version(dir)?;
        assert_ne!(old, migrated);
        core.migrate_journal()?;
        assert_eq!(version(dir)?, migrated);
    }
    Ok(())
}

#[test]
fn migration_is_explicit_or_on_first_write_and_survives_key_rotation() -> TestResult {
    for explicit in [true, false] {
        let dir = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("local name")?;
        check_before_first_write(&core, &dir, explicit)?;
        core.record(pair(), 1)?;
        core.record(change(1, 2, Access::Suspended), 2)?;
        core.rotate()?;
        core.lock()?;
        assert!(matches!(core.read_journal(), Err(ErrorCategory::Locked)));
        let reopened = vault(&dir.0, "")?;
        let status = reopened.unlock()?;
        assert_eq!(status.label, "local name");
        assert_eq!(status.key_generation, 2);
        let loaded = reopened.read_journal()?.ok_or("missing journal")?;
        let contact = loaded.contacts().next().ok_or("missing contact")?;
        assert_eq!(contact.contact.label.as_str(), LABEL);
        assert_eq!(contact.access, Access::Suspended);
        assert_eq!(contact.head, head(2));
        let bytes = std::fs::read(dir.0.join("vault.sqlite3"))?;
        assert!(
            !bytes
                .windows(LABEL.len())
                .any(|part| part == LABEL.as_bytes())
        );
    }
    Ok(())
}

fn reject_missing_page(kind: u64) -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.legacy_begin(begin(true), 2)?;
    let hash = PayloadHash::from_bytes(digest(b"test-journal-page-id"));
    let (_, page_id) = core.perform(hash, false, false, |op, lease| {
        let (_, snapshot, _) = op.authenticated(lease, false)?;
        let id = snapshot.record_id(kind)?;
        Ok((snapshot, id))
    })?;
    core.lock()?;
    let db = Connection::open(dir.0.join("vault.sqlite3"))?;
    assert_eq!(db.execute("DELETE FROM records WHERE id=?1", [page_id])?, 1);
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    Ok(())
}

#[test]
fn missing_journal_data_page_fails_closed() -> TestResult {
    reject_missing_page(6)
}

#[test]
fn missing_journal_index_page_fails_closed() -> TestResult {
    reject_missing_page(306)
}

#[test]
fn committed_response_recovers_after_restart_without_another_write() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.legacy_begin(begin(true), 10)?;
    let saved = core.record(answer(false), 11)?;
    assert_eq!(saved.outgoing(id(), 12)?, vec![42; 16_384]);
    let committed = version(&dir)?;
    core.lock()?;
    let reopened = vault(&dir.0, "")?;
    reopened.unlock()?;
    reopened.record(pair(), 15)?;
    reopened.legacy_begin(begin(true), 15)?;
    let replay = reopened.record(answer(false), 15)?;
    assert_eq!(version(&dir)?, committed);
    assert_eq!(
        replay.operations().next().ok_or("no decision")?.phase,
        Phase::Declined
    );
    assert_eq!(replay.outgoing(id(), 199)?, vec![42; 16_384]);
    assert!(replay.outgoing(id(), 200).is_err());
    assert!(matches!(
        reopened.record(answer(true), 20),
        Err(ErrorCategory::StaleState)
    ));
    assert_eq!(version(&dir)?, committed);
    Ok(())
}

pub(super) fn write_in_child(core: &super::Vault, action: &str) -> TestResult {
    match action {
        "migrate" => {
            core.migrate_journal()?;
        }
        "answer" => {
            core.record(answer(true), 11)?;
        }
        _ => return Err("unexpected journal action".into()),
    }
    Ok(())
}

fn interrupt(dir: &Directory, action: &str, committed: bool) -> TestResult {
    let (fault, code) = if committed {
        ("before-anchor", 75)
    } else {
        ("mid-transaction", 74)
    };
    let status = super::Command::new(std::env::current_exe()?)
        .args(["--exact", "controller::tests::child_process"])
        .env("PACT_TEST_VAULT_DIR", &dir.0)
        .env("PACT_TEST_VAULT_FAULT", fault)
        .env("PACT_TEST_JOURNAL_ACTION", action)
        .status()?;
    assert_eq!(status.code(), Some(code));
    assert!(dir.0.join("test-anchor-b").try_exists()?);
    assert!(!dir.0.join("test-anchor-a").try_exists()?);
    Ok(())
}

#[test]
fn death_during_migration_never_replaces_the_vault_or_migrates_twice() -> TestResult {
    let _exclusive = super::SPAWN
        .write()
        .unwrap_or_else(super::PoisonError::into_inner);
    for committed in [false, true] {
        let dir = Directory::unshared()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("saved")?;
        let key = std::fs::read(dir.0.join("test-key-a"))?;
        let old = version(&dir)?;
        core.lock()?;
        interrupt(&dir, "migrate", committed)?;
        let restart = vault(&dir.0, "")?;
        let status = restart.unlock()?;
        assert_eq!(status.journal.is_some(), committed);
        assert_eq!(status.label, "saved");
        assert_eq!(std::fs::read(dir.0.join("test-key-a"))?, key);
        assert_eq!(version(&dir)? != old, committed);
        restart.migrate_journal()?;
        assert_eq!(version(&dir)?, 3_u64.to_be_bytes());
        assert!(
            restart
                .read_journal()?
                .ok_or("migration lost")?
                .entries()
                .is_empty()
        );
        restart.verify_seed()?;
    }
    Ok(())
}

#[test]
fn death_during_reply_releases_only_a_committed_result_after_anchor_recovery() -> TestResult {
    let _exclusive = super::SPAWN
        .write()
        .unwrap_or_else(super::PoisonError::into_inner);
    for committed in [false, true] {
        let dir = Directory::unshared()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("saved")?;
        core.record(pair(), 1)?;
        core.legacy_begin(begin(true), 10)?;
        core.lock()?;
        interrupt(&dir, "answer", committed)?;
        let restart = vault(&dir.0, "")?;
        restart.unlock()?;
        let recovered = restart.read_journal()?.ok_or("lost journal")?;
        let phase = recovered.operations().next().ok_or("lost operation")?.phase;
        if committed {
            assert_eq!(phase, Phase::Approved);
            assert_eq!(recovered.outgoing(id(), 12)?, vec![42; 16_384]);
        } else {
            assert_eq!(phase, Phase::AwaitingReview);
            assert!(recovered.outgoing(id(), 12).is_err());
        }
        restart.record(answer(true), 12)?;
        assert_eq!(version(&dir)?, 5_u64.to_be_bytes());
        assert!(matches!(
            restart.record(answer(false), 13),
            Err(ErrorCategory::StaleState)
        ));
        let final_state = vault(&dir.0, "")?;
        final_state.unlock()?;
        let journal = final_state.read_journal()?.ok_or("lost result")?;
        assert_eq!(journal.entries().len(), 3);
        assert_eq!(journal.outgoing(id(), 14)?, vec![42; 16_384]);
    }
    Ok(())
}

#[test]
fn multiple_index_pages_survive_rotation_and_detect_schema_downgrade() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    for n in 1..=4 {
        let Entry::Begin(mut op) = begin(false) else {
            return Err("missing request".into());
        };
        op.id = RequestId::from_bytes([n; 32]);
        let key = op.id;
        core.legacy_begin(Entry::Begin(op), 10)?;
        let Entry::Finish(_, result) = answer(true) else {
            return Err("missing reply".into());
        };
        core.record(Entry::Finish(key, result), 11)?;
    }
    let status = core.rotate()?;
    let contacts = status.journal.ok_or("missing projection")?;
    let contact = contacts.first().ok_or("missing contact")?;
    assert_eq!(contact.operations.len(), 4);
    assert!(
        contact
            .operations
            .iter()
            .all(|op| op.phase == Phase::Approved && !op.incoming)
    );
    core.lock()?;
    let db = Connection::open(dir.0.join("vault.sqlite3"))?;
    let rows: i64 = db.query_row("SELECT count(*) FROM records", [], |r| r.get(0))?;
    assert!(rows > 26);
    db.pragma_update(None, "user_version", 2)?;
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    db.pragma_update(None, "user_version", 3)?;
    let restored = vault(&dir.0, "")?;
    restored.unlock()?;
    assert_eq!(
        restored
            .read_journal()?
            .ok_or("missing restored history")?
            .operations()
            .count(),
        4
    );
    Ok(())
}

#[test]
fn resend_checks_current_trust_after_another_session_commits() -> TestResult {
    let dir = Directory::new()?;
    let first = vault(&dir.0, "")?;
    first.create()?;
    first.record(pair(), 1)?;
    let packet = delivery::save_request(&first)?;
    assert_eq!(first.saved_output(id(), 3)?.as_slice(), packet);
    let second = vault(&dir.0, "")?;
    second.unlock()?;
    let revoked = second.record(change(1, 2, Access::Revoked), 4)?;
    assert_eq!(
        revoked.operations().next().ok_or("missing")?.phase,
        Phase::Invalidated
    );
    assert!(matches!(
        first.saved_output(id(), 5),
        Err(ErrorCategory::StaleState)
    ));
    assert!(matches!(
        second.record(change(2, 3, Access::Active), 6),
        Err(ErrorCategory::StaleState)
    ));
    Ok(())
}

#[test]
fn recovery_expires_once_and_cannot_resume_an_authorization() -> TestResult {
    let dir = Directory::new()?;
    let first = vault(&dir.0, "")?;
    first.create()?;
    first.record(pair(), 1)?;
    first.legacy_begin(begin(true), 2)?;
    first.lock()?;
    let next = vault(&dir.0, "")?;
    next.unlock()?;
    let original = version(&dir)?;
    let live = next.recover_journal(199)?;
    assert_eq!(
        live.operations().next().ok_or("missing")?.phase,
        Phase::AwaitingReview
    );
    assert_eq!(original, version(&dir)?);
    let expired = next.recover_journal(200)?;
    assert_eq!(
        expired.operations().next().ok_or("missing")?.phase,
        Phase::Expired
    );
    let final_version = version(&dir)?;
    assert_ne!(original, final_version);
    next.recover_journal(201)?;
    next.legacy_begin(begin(true), 203)?;
    assert_eq!(version(&dir)?, final_version);
    assert!(matches!(
        next.record(answer(true), 199),
        Err(ErrorCategory::StaleState)
    ));
    Ok(())
}

#[test]
fn request_id_collision_never_replaces_the_first_packet() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    let packet = delivery::save_request(&core)?;
    let before = version(&dir)?;
    let mut changed = packet.clone();
    *changed.last_mut().ok_or("empty packet")? ^= 1;
    assert!(matches!(
        core.legacy_begin(begin_with_request(false, changed), 3),
        Err(ErrorCategory::StaleState)
    ));
    assert_eq!(version(&dir)?, before);
    core.unlock()?;
    assert_eq!(core.saved_output(id(), 4)?.as_slice(), packet);
    Ok(())
}

#[test]
fn native_unlock_commits_due_operations_without_upgrading_legacy_data() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    let old = version(&dir)?;
    assert!(core.unlock_at(10)?.journal.is_none());
    assert_eq!(old, version(&dir)?);
    core.record(pair(), 10)?;
    core.legacy_begin(begin(false), 11)?;
    core.lock()?;
    let reopened = vault(&dir.0, "")?;
    let states = reopened.unlock_at(200)?.journal.ok_or("journal")?;
    let op = states
        .first()
        .and_then(|s| s.operations.first())
        .ok_or("missing")?;
    assert_eq!(op.phase, Phase::Expired);
    let saved = version(&dir)?;
    reopened.lock()?;
    let next = vault(&dir.0, "")?;
    next.unlock_at(199)?;
    assert_eq!(version(&dir)?, saved);
    assert!(next.saved_output(id(), 199).is_err());
    Ok(())
}

#[test]
fn the_deadline_can_pass_while_the_key_prompt_is_open() -> TestResult {
    use super::{Arc, CheckedStorage, SecretItem, TestSlots, Vault};
    use std::sync::atomic::{AtomicU64, Ordering};

    let dir = Directory::new()?;
    let first = vault(&dir.0, "")?;
    first.create()?;
    first.record(pair(), 1)?;
    first.legacy_begin(begin(true), 2)?;
    first.lock()?;

    let clock = Arc::new(AtomicU64::new(199));
    let prompt = clock.clone();
    let read = clock.clone();
    let slots = TestSlots {
        root: dir.0.clone(),
        fault: String::new(),
        on_open: Some(Box::new(move |item| {
            if item == SecretItem::VaultDekA {
                prompt.fetch_add(1, Ordering::SeqCst);
            }
        })),
        on_protect: None,
    };
    let core = Vault::new(
        Box::new(move || Ok(read.load(Ordering::SeqCst))),
        Box::new(|| Ok(None)),
        dir.0.clone(),
        CheckedStorage::new(Arc::new(slots)),
        Box::new(|| Ok(())),
    )?;
    clock.store(198, Ordering::SeqCst);
    core.unlock()?;
    assert_eq!(clock.load(Ordering::SeqCst), 199);
    assert_eq!(
        core.record(answer(true), 199).err(),
        Some(ErrorCategory::StaleState)
    );
    assert_eq!(clock.load(Ordering::SeqCst), 200);

    let restarted = vault(&dir.0, "")?;
    let rows = restarted.unlock_at(199)?.journal.ok_or("journal")?;
    let state = rows
        .first()
        .and_then(|row| row.operations.first())
        .ok_or("missing")?;
    assert_eq!(state.phase, Phase::Expired);
    Ok(())
}

#[test]
fn failure_to_read_the_clock_refuses_recovery_without_a_write() -> TestResult {
    let dir = Directory::new()?;
    let mut core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.legacy_begin(begin(false), 2)?;
    let before = version(&dir)?;
    core.unix_time = Box::new(|| Err(ErrorCategory::UnsupportedCapability));
    assert_eq!(
        core.unlock().err(),
        Some(ErrorCategory::UnsupportedCapability)
    );
    assert_eq!(version(&dir)?, before);
    assert_eq!(core.read_journal().err(), Some(ErrorCategory::Locked));
    Ok(())
}

#[test]
fn projection_preserves_restrictions_and_checks_the_outbound_route() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.legacy_begin(begin(true), 2)?;
    core.record(answer(true), 3)?;
    core.record(change(1, 2, Access::Suspended), 4)?;
    core.record(change(2, 3, Access::Active), 5)?;
    let rows = core.unlock()?.journal.ok_or("no journal")?;
    let row = rows.first().ok_or("no contact")?;
    assert_eq!(
        row.trust_history,
        [Access::Active, Access::Suspended, Access::Active]
    );
    let op = row.operations.first().ok_or("no operation")?;
    assert_eq!(op.phase, Phase::Approved);
    assert!(!op.saved_reply);
    Ok(())
}
