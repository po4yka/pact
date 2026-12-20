// SPDX-License-Identifier: MPL-2.0

use super::{Directory, TestResult, vault};
use crate::journal::{Access, Contact, Entry, Outcome, Pending, Phase, TrustChange};
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, RelationshipId, RequestId, TrustStateHash,
};
use rusqlite::Connection;
use zeroize::Zeroizing;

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
    Entry::Begin(Pending {
        relationship: peer(),
        head: head(1),
        id: id(),
        incoming,
        deadline: 200,
        request: Zeroizing::new(vec![17; 16_384]),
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

#[test]
fn migration_is_explicit_or_on_first_write_and_survives_key_rotation() -> TestResult {
    for explicit in [true, false] {
        let dir = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("local name")?;
        let old = version(&dir)?;
        assert!(core.read_journal()?.is_none());
        assert_eq!(version(&dir)?, old);
        if explicit {
            assert!(core.migrate_journal()?.entries().is_empty());
            let migrated = version(&dir)?;
            assert_ne!(old, migrated);
            core.migrate_journal()?;
            assert_eq!(version(&dir)?, migrated);
        }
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

#[test]
fn missing_authenticated_page_fails_closed() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.record(begin(true), 2)?;
    core.lock()?;
    let db = Connection::open(dir.0.join("vault.sqlite3"))?;
    assert_eq!(db.execute("DELETE FROM records WHERE id=(SELECT id FROM records ORDER BY length(sealed) DESC LIMIT 1)",[])?,1);
    assert!(vault(&dir.0, "")?.unlock().is_err());
    Ok(())
}

#[test]
fn committed_response_recovers_after_restart_without_another_write() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    core.record(begin(true), 10)?;
    let saved = core.record(answer(false), 11)?;
    assert_eq!(saved.outgoing(id(), 12)?, vec![42; 16_384]);
    let committed = version(&dir)?;
    core.lock()?;
    let reopened = vault(&dir.0, "")?;
    reopened.unlock()?;
    reopened.record(pair(), 15)?;
    reopened.record(begin(true), 15)?;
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
