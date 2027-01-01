// SPDX-License-Identifier: MPL-2.0

use super::*;

fn peer() -> RelationshipId {
    RelationshipId::from_bytes([1; 32])
}
fn head(index: u64) -> TrustStateHash {
    let mut bytes = [0; 64];
    if let Some(prefix) = bytes.first_chunk_mut() {
        *prefix = index.to_be_bytes();
    }
    TrustStateHash::from_bytes(bytes)
}
fn pair() -> Entry {
    Entry::Pair(Contact {
        relationship: peer(),
        device: DeviceId::from_bytes([2; 32]),
        pin: KeyBundleHash::from_bytes([3; 64]),
        label: Zeroizing::new("Peer".to_owned()),
        head: head(0),
    })
}
fn change(n: u64, access: Access) -> Entry {
    Entry::Change(TrustChange {
        relationship: peer(),
        previous: head(n.saturating_sub(1)),
        head: head(n),
        access,
    })
}

#[test]
fn a_full_event_log_can_still_revoke_the_contact() -> Result<()> {
    let mut journal = Journal::default();
    journal.apply(pair(), 1)?;
    for n in 1..=508 {
        journal.apply(change(n, Access::Active), n)?;
    }
    assert!(journal.capacity()?.near_limit);
    let encoded = journal.encode()?;
    assert_eq!(
        journal.apply(change(509, Access::Active), 509),
        Err(ErrorCategory::StorageFailure)
    );
    assert_eq!(journal.encode()?, encoded);
    let mut saved = Journal::decode(&encoded)?;
    assert!(saved.update(vec![trust(40), change(509, Access::Suspended)])?);
    assert!(saved.apply(change(510, Access::Revoked), 510)?);
    assert_eq!(saved.contact(peer())?.access, Access::Revoked);
    assert!(!saved.apply(change(510, Access::Revoked), 510)?);
    Ok(())
}

#[test]
fn malformed_history_cannot_install_a_new_head() -> Result<()> {
    let mut state = Journal::default();
    state.apply(pair(), 0)?;
    assert_eq!(state.apply(change(2, Access::Active), 1), Err(STALE));
    state.apply(change(1, Access::Suspended), 1)?;
    assert_eq!(
        state.apply(
            Entry::Change(TrustChange {
                relationship: peer(),
                previous: head(1),
                head: head(0),
                access: Access::Active
            }),
            2
        ),
        Err(STALE)
    );
    let mut bytes = state.encode()?;
    bytes.push(0);
    assert!(Journal::decode(&bytes).is_err());
    assert!(Journal::decode(&[0x82, 2, 0x80]).is_err());
    assert!(Journal::decode(&[0x82, 1, 0x9f, 0xff]).is_err());
    Ok(())
}

#[test]
fn a_delivery_cutoff_must_name_a_saved_reply_and_close_all_due_requests() -> Result<()> {
    let mut state = Journal::default();
    state.apply(pair(), 1)?;
    let begin = |n| {
        Entry::Begin(Pending {
            relationship: peer(),
            head: head(0),
            id: RequestId::from_bytes([n; 32]),
            incoming: true,
            deadline: 100,
            request: Zeroizing::new(vec![n]),
        })
    };
    state.apply(begin(1), 2)?;
    state.apply(
        Entry::Finish(
            RequestId::from_bytes([1; 32]),
            Outcome::Answer {
                approved: true,
                reply: Zeroizing::new(vec![42]),
            },
        ),
        3,
    )?;
    let original = state.encode()?;
    assert_eq!(Journal::decode(&original)?.encode()?, original);
    state.closed_through = 99;
    assert_eq!(Journal::decode(&state.encode()?).err(), Some(INVALID));
    state.closed_through = 0;
    state.apply(begin(2), 4)?;
    state.closed_through = 100;
    assert_eq!(Journal::decode(&state.encode()?).err(), Some(INVALID));
    state.closed_through = 0;
    assert!(state.expire(100)?);
    let closed = state.encode()?;
    let mut recovered = Journal::decode(&closed)?;
    assert_eq!(recovered.encode()?, closed);
    assert_eq!(recovered.apply(begin(3), 5), Err(STALE));
    Ok(())
}

#[test]
fn compacted_records_require_a_terminal_phase_and_no_partial_payload() -> Result<()> {
    let mut journal = Journal::default();
    journal.apply(pair(), 1)?;
    let id = RequestId::from_bytes([1; 32]);
    journal.apply(
        Entry::Begin(Pending {
            relationship: peer(),
            head: head(0),
            id,
            incoming: true,
            deadline: 100,
            request: Zeroizing::new(vec![1]),
        }),
        2,
    )?;
    let Some(Entry::Begin(op)) = journal.events.last_mut() else {
        return Err(INVALID);
    };
    op.request.clear();
    assert!(Journal::decode(&journal.encode()?).is_err());
    journal.append(Entry::Finish(
        id,
        Outcome::Answer {
            approved: true,
            reply: Zeroizing::new(vec![2]),
        },
    ))?;
    assert!(Journal::decode(&journal.encode()?).is_err());
    Ok(())
}

fn trust(length: usize) -> Entry {
    Entry::Trust(Zeroizing::new(vec![7; length]))
}

#[test]
fn a_trust_update_is_complete_or_absent() -> Result<()> {
    let mut journal = Journal::default();
    assert!(journal.update(vec![trust(1), pair(), change(1, Access::Active)])?);
    let encoded = journal.encode()?;
    assert!(!journal.update(Vec::new())?);
    for refused in [
        vec![trust(1), change(3, Access::Active)],
        vec![trust(1), trust(0)],
        vec![trust(1), trust(MAX_TRUST + 1)],
        vec![
            trust(1),
            Entry::Finish(RequestId::from_bytes([1; 32]), Outcome::Cancelled),
        ],
    ] {
        assert!(journal.update(refused).is_err());
        assert_eq!(journal.encode()?, encoded);
    }
    assert_eq!(journal.apply(trust(1), 1), Err(INVALID));

    let saved = Journal::decode(&encoded)?;
    assert_eq!(saved.encode()?, encoded);
    assert_eq!(saved.trust_records().collect::<Vec<_>>(), [[7]]);
    assert!(journal.update(vec![trust(1)])?);
    assert_eq!(journal.trust_records().count(), 2);
    Ok(())
}

#[test]
fn the_same_head_permits_only_a_stricter_access() -> Result<()> {
    let same = |access| {
        Entry::Change(TrustChange {
            relationship: peer(),
            previous: head(0),
            head: head(0),
            access,
        })
    };
    let mut journal = Journal::default();
    journal.apply(pair(), 0)?;
    assert_eq!(journal.update(vec![same(Access::Active)]), Err(STALE));
    journal.update(vec![same(Access::Suspended)])?;
    for access in [Access::Active, Access::Suspended] {
        assert_eq!(journal.update(vec![same(access)]), Err(STALE));
    }
    journal.update(vec![same(Access::Revoked)])?;
    assert_eq!(journal.contact(peer())?.access, Access::Revoked);
    Ok(())
}

/// The journal is full by its bytes or by its number of events.
#[test]
fn a_full_journal_can_record_suspend_and_then_revoke_each_contact() -> Result<()> {
    for filler in [20_000, 1] {
        let mut journal = Journal::default();
        for n in 1..=3 {
            journal.apply(
                Entry::Pair(Contact {
                    relationship: RelationshipId::from_bytes([n; 32]),
                    device: DeviceId::from_bytes([n; 32]),
                    pin: KeyBundleHash::from_bytes([n; 64]),
                    label: Zeroizing::new("a".to_owned()),
                    head: head(0),
                }),
                0,
            )?;
        }
        let full = Err(ErrorCategory::StorageFailure);
        for length in [filler, 1_000, 1] {
            while journal.update(vec![trust(length)]).is_ok() {}
        }
        assert_eq!(journal.update(vec![trust(1)]), full);
        for access in [Access::Suspended, Access::Revoked] {
            for n in 1..=3 {
                let change = Entry::Change(TrustChange {
                    relationship: RelationshipId::from_bytes([n; 32]),
                    previous: head(0),
                    head: head(0),
                    access,
                });
                let record = (access == Access::Suspended).then(|| trust(40));
                journal.update(record.into_iter().chain([change]).collect())?;
            }
        }
        let encoded = journal.encode()?;
        assert_eq!(Journal::decode(&encoded)?.encode()?, encoded);
    }
    Ok(())
}
