// SPDX-License-Identifier: MPL-2.0

//! Trust events from their bytes to the committed journal.

use super::*;

/// Each signed event row in both forms that the registry permits.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn each_event_row_has_its_outcome_in_the_vault() {
    let applied = Ok(Received::Applied);
    let revoked = [Access::Active, Access::Active, Access::Revoked];
    let cases = [
        ("revocation", applied, revoked),
        ("permission change", applied, TRUSTED),
        (
            "revocation of B",
            applied,
            [Access::Active, Access::Revoked, Access::Active],
        ),
        ("revocation endorsed by B", applied, revoked),
        ("admission", applied, TRUSTED),
        (
            "endorsement without management permission",
            Err(INVALID),
            TRUSTED,
        ),
        ("endorsement of another event", Err(INVALID), TRUSTED),
        ("skipped version", Err(STALE), TRUSTED),
        ("permissions after a revocation", Err(STALE), TRUSTED),
        ("admission with other permissions", Err(INVALID), TRUSTED),
        ("reserved scope", Err(MALFORMED), TRUSTED),
    ];
    for (name, expected, access) in cases {
        for input in [item(name), capsule(&item(name))] {
            let mut phone = Phone::paired();
            let before = phone.records();
            assert_eq!(phone.receive(&input), expected, "{name}");
            phone.restart();
            assert_eq!(phone.accesses(), access, "{name}");
            let added = usize::from(expected == applied);
            assert_eq!(phone.records(), before + added, "{name}");
        }
    }
}

/// A revoked device is not a device of the relationship again, and another device stays usable with the new head.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_revocation_closes_the_requests_of_the_contact_after_a_restart() {
    let mut phone = Phone::paired();
    phone.begin(C).unwrap();
    phone.begin(A).unwrap();
    phone.approve(A).unwrap();
    let id = phone.pending(A).id;
    let reply = packet(reply_route(A).capsule);
    assert_eq!(*phone.vault.saved_output(id, NOW).unwrap(), reply);

    assert_eq!(
        phone.receive(&capsule(&item("revocation"))),
        Ok(Received::Applied)
    );
    phone.restart();
    assert_eq!(phone.phase(C), Phase::Invalidated);
    assert_eq!(phone.approve(C), Err(STALE));
    phone.restart();
    assert_eq!(phone.vault.saved_output(id, NOW).err(), Some(STALE));
    phone.restart();
    assert_eq!(phone.begin(C), Err(INVALID));
    phone.restart();
    let book = phone.book();
    let contact = book.contact(hash_of(C)).unwrap();
    assert_eq!(contact.state(), &state("state after the revocation"));
    assert!(contact.trusted(hash_of(C)).is_none());
    assert!(contact.trusted(hash_of(A)).is_some());

    let mut next = phone.pending(A);
    next.id = RequestId::from_bytes([1; 32]);
    phone.vault.record(Entry::Begin(next), NOW).unwrap();
}

#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_repeated_event_changes_nothing() {
    let mut phone = Phone::paired();
    phone.receive(&item("revocation")).unwrap();
    phone.begin(A).unwrap();
    let records = phone.records();
    for name in ["revocation", "revocation endorsed by B"] {
        phone.restart();
        assert_eq!(phone.receive(&item(name)), Ok(Received::Duplicate));
    }
    assert_eq!(phone.records(), records);
    assert_eq!(phone.phase(A), Phase::AwaitingReview);
    assert_eq!(
        phone.receive(&item("permissions after a revocation")),
        Err(INVALID)
    );
}

/// The conflict is permanent. A later envelope is not verified, so its bytes are not stored. A self-revocation is still accepted.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_conflict_suspends_each_device_of_the_contact() {
    let mut phone = Phone::paired();
    phone.receive(&item("revocation of B")).unwrap();
    phone.begin(A).unwrap();
    let records = phone.records();
    assert_eq!(
        phone.receive(&item("permission change")),
        Ok(Received::Conflict)
    );
    phone.restart();
    let after = [Access::Suspended, Access::Revoked, Access::Suspended];
    assert_eq!(phone.accesses(), after);
    assert_eq!(phone.records(), records + 1);
    assert_eq!(phone.phase(A), Phase::Invalidated);
    assert_eq!(phone.approve(A), Err(STALE));
    phone.restart();
    assert_eq!(phone.begin(C), Err(INVALID));
    phone.restart();
    for name in ["admission", "endorsement of another event"] {
        assert_eq!(phone.receive(&item(name)), Ok(Received::Conflict));
    }
    assert_eq!(phone.records(), records + 1);
    assert_eq!(phone.accesses(), after);

    let mut phone = Phone::paired();
    phone.receive(&item("revocation")).unwrap();
    phone.receive(&item("permission change")).unwrap();
    assert_eq!(
        phone.receive(&item("self-revocation")),
        Ok(Received::Applied)
    );
    phone.restart();
    assert_eq!(
        phone.accesses(),
        [Access::Suspended, Access::Revoked, Access::Revoked]
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn an_event_without_a_known_state_or_signer_applies_only_after_the_pairing() {
    let phone = Phone::empty();
    store_own(&phone.vault, own(), NOW).unwrap();
    assert_eq!(phone.receive(&item("revocation")), Err(STALE));
    phone.pair(A);
    let by_b = item("revocation endorsed by B");
    assert_eq!(phone.receive(&by_b), Ok(Received::Unverifiable));
    assert_eq!(phone.access(A), Access::Active);
    assert_eq!(phone.records(), 2);
    phone.pair(B);
    assert_eq!(phone.receive(&by_b), Ok(Received::Applied));
}

/// The record of this conflict has the core of the device that the event would admit.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn an_admission_can_cause_the_conflict() {
    let mut phone = Phone::paired();
    phone.receive(&item("permission change")).unwrap();
    assert_eq!(phone.receive(&item("admission")), Ok(Received::Conflict));
    phone.restart();
    assert_eq!(phone.accesses(), [Access::Suspended; 3]);
    let book = phone.book();
    let contact = book.contact(hash_of(A)).unwrap();
    assert!(contact.is_conflicted());
    assert_eq!(contact.state().devices.len(), 3);
}

/// The contact can then pair with the admitted device. The same core of another person is refused, also after a restart.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn an_admission_gives_the_core_but_no_relationship() {
    let mut phone = Phone::paired();
    assert_eq!(phone.receive(&item("admission")), Ok(Received::Applied));
    phone.restart();
    let book = phone.book();
    assert!(book.contact(hash_of(NEW)).is_none());
    let contact = book.contact(hash_of(A)).unwrap();
    assert!(contact.trusted(hash_of(NEW)).is_some());
    let second = party(member(), core(NEW), contact.state().clone(), policy());
    store_contact(&phone.vault, &second, relationship(NEW), NEW, NOW).unwrap();
    assert_eq!(phone.access(NEW), Access::Active);
    assert!(phone.book().contact(hash_of(NEW)).is_some());

    let phone = Phone::empty();
    store_own(&phone.vault, own_with(core(NEW)), NOW).unwrap();
    phone.pair(A);
    assert_eq!(phone.receive(&item("admission")), Err(INVALID));
    assert_eq!(phone.access(A), Access::Active);
}

/// A failure at each platform call leaves the state before or after the event, and the same bytes then complete the change.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_stop_at_each_step_keeps_one_complete_state() {
    let mut failures = 0;
    for step in 1.. {
        let mut phone = Phone::empty();
        store_own(&phone.vault, own(), NOW).unwrap();
        phone.pair(A);
        phone.pair(C);
        phone.keys.fault.0.store(step, Ordering::SeqCst);
        let result = phone.receive(&item("revocation"));
        phone.restart();
        let applied = match phone.access(C) {
            Access::Active => false,
            Access::Revoked => true,
            Access::Suspended => panic!("no conflict"),
        };
        let contact = phone.book();
        let version = contact.contact(hash_of(C)).unwrap().state().version.get();
        assert_eq!(version, 1 + u64::from(applied), "step {step}");
        if result.is_ok() {
            assert!(applied);
            break;
        }
        failures += 1;
        let again = if applied {
            Received::Duplicate
        } else {
            Received::Applied
        };
        assert_eq!(phone.receive(&item("revocation")), Ok(again), "step {step}");
        assert_eq!(phone.access(C), Access::Revoked);
    }
    assert!(failures > 3);
}
