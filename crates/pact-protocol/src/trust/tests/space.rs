// SPDX-License-Identifier: MPL-2.0

//! A journal without space, and a record that is not valid.

use pact_trust::{ApprovalPermission, EventKind, TrustEvent, endorsement_input};
use pact_types::TrustStateVersion;

use super::{
    revocations::{forged, of_the_new_device, pair_stranger},
    *,
};
use crate::admission::tests as vectors;

/// A valid event of device A for another device over a state.
fn signed(before: &TrustState, device: &str, kind: EventKind, management: bool) -> Vec<u8> {
    let previous = before.hash(DOMAIN).unwrap();
    let event = TrustEvent {
        kind,
        previous,
        version: TrustStateVersion::new(before.version.get().saturating_add(1)).unwrap(),
        id: [0x91; 32],
        affected: hash_of(device),
        management,
        approval: ApprovalPermission::None,
        policy: before.policy,
        evidence: None,
    };
    let hash = event.hash(DOMAIN).unwrap();
    let message = endorsement_input(DOMAIN, &core(A), (before.version, previous), &hash).unwrap();
    let envelope = Envelope {
        event,
        endorsements: vec![vectors::sign(vectors::A, &message)],
        evidence: None,
    };
    envelope.encode().unwrap()
}

fn other(n: u8) -> RelationshipId {
    let mut id = [0xff; 32];
    id[0] = n;
    RelationshipId::from_bytes(id)
}

/// This phone is device C. It does not have the core of device B, so a self-revocation of B waits.
fn own_device_c() -> Pin {
    Pin {
        cores: [A, C].map(core).to_vec(),
        ..own_vector_identity(C)
    }
}

impl Phone {
    fn update(&self, entries: Vec<Entry>) {
        let update = |_: &Journal| Ok(vec![(entries, ())]);
        self.vault.update_trust(&[], NOW, update).unwrap();
    }

    /// The free events and bytes of the journal.
    fn free(&self) -> (u32, u32) {
        let used = self.vault.unlock().unwrap().journal_capacity.unwrap();
        (
            used.event_limit
                .saturating_sub(used.events.saturating_add(used.reserved_events)),
            used.byte_limit
                .saturating_sub(used.bytes.saturating_add(used.reserved_bytes)),
        )
    }

    /// Uses each free event of the journal with contacts that have no trust record.
    fn fill_events(&self) {
        let contact = |n| {
            Entry::Pair(Contact {
                relationship: other(n),
                device: DeviceId::from_bytes([n; 32]),
                pin: KeyBundleHash::from_bytes([n; 64]),
                label: Zeroizing::new("other".to_owned()),
                head: state("state").hash(DOMAIN).unwrap(),
            })
        };
        let count = u8::try_from(self.free().0 / 4).unwrap();
        self.update((1..=count).map(contact).collect());
        self.fill_waiting_list();
    }

    /// Ends the relationship with some of these contacts, which frees their reserve.
    fn free_events(&self) {
        let head = state("state").hash(DOMAIN).unwrap();
        let end = |n| change(&(other(n), head, Access::Revoked));
        self.update((1..=4).map(end).collect());
    }

    /// Uses the free bytes of the journal with self-revocations that arrived and that the user deleted.
    fn fill_bytes(&self) {
        let record = |kind| {
            let mut w = Writer::default();
            w.array(2).unwrap();
            w.uint(kind).unwrap();
            w.bytes(&forged(1)).unwrap();
            Entry::Trust(Zeroizing::new(w.finish()))
        };
        let length = u32::try_from(forged(1).len().saturating_add(16)).unwrap();
        let count = self.free().1.checked_div(length.saturating_mul(2)).unwrap();
        self.update((0..count).flat_map(|_| [record(3), record(4)]).collect());
        self.fill_waiting_list();
    }

    fn fill_waiting_list(&self) {
        let last = (1..=16).find_map(|n| match self.receive(&forged(n)).unwrap() {
            Received::Waiting => None,
            result => Some(result),
        });
        assert_eq!(last, Some(Received::NoSpace));
    }

    /// The access of the contacts without a trust record.
    fn others(&self) -> Vec<Access> {
        let journal = self.journal();
        let contacts = journal.contacts();
        contacts
            .filter(|state| state.contact.relationship.as_bytes()[1] == 0xff)
            .map(|state| state.access)
            .collect()
    }
}

/// The device refuses an event that takes no trust away, and it accepts the same bytes later. Until then, a later event of this person is stale.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_refuses_an_event_without_an_effect() {
    let event = item("permission change");
    let known = Phone::paired();
    known.receive(&event).unwrap();
    let after = known.book().contact(hash_of(A)).unwrap().state().clone();
    let revocation = signed(&after, C, EventKind::Revocation, false);

    let mut phone = Phone::empty();
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    phone.pair(C);
    phone.fill_events();
    let records = phone.records();
    assert_eq!(phone.receive(&event), Ok(Received::NoSpace));
    assert_eq!(phone.receive(&revocation), Err(STALE));
    phone.restart();
    assert_eq!(phone.access(C), Access::Active);
    assert_eq!(phone.records(), records);
    phone.free_events();
    for event in [event, revocation] {
        assert_eq!(phone.receive(&event), Ok(Received::Applied));
    }
    assert_eq!(phone.access(C), Access::Revoked);
}

/// The revoked device C has no relationship yet. The contact stops, and device C gets no active relationship later. The same bytes then complete the revocation.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_still_ends_the_trust_in_a_contact() {
    let mut phone = Phone::empty();
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    phone.begin(A).unwrap();
    phone.fill_events();
    let records = phone.records();
    for _ in 0..2 {
        assert_eq!(phone.receive(&item("revocation")), Ok(Received::NoSpace));
        phone.restart();
        assert_eq!(phone.access(A), Access::Suspended);
        assert_eq!(phone.records(), records + 1);
    }
    assert!(phone.book().contact(hash_of(A)).unwrap().is_behind());
    assert!(phone.others().iter().all(|other| *other == Access::Active));
    assert_eq!(phone.phase(A), Phase::Invalidated);
    assert_eq!(phone.approve(A), Err(STALE));
    phone.restart();

    phone.free_events();
    phone.pair(C);
    assert_eq!(phone.access(C), Access::Suspended);
    assert_eq!(phone.receive(&item("revocation")), Ok(Received::Applied));
    phone.restart();
    assert_eq!(phone.access(A), Access::Suspended);
    assert_eq!(phone.access(C), Access::Revoked);
}

/// An event of the own identity concerns each relationship, also one without a trust record. With many contacts, their reserve has space for the record of the revocation.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_still_ends_the_trust_in_this_phone() {
    for many in [true, false] {
        let mut phone = Phone::empty();
        store_own(&phone.vault, own_device_c(), NOW).unwrap();
        store_contact(&phone.vault, &boris(), relationship("b"), "b", NOW).unwrap();
        let received = if many {
            phone.fill_events();
            assert!(phone.others().len() > 100);
            Received::Applied
        } else {
            phone.fill_bytes();
            Received::NoSpace
        };
        let harmless = phone.receive(&item("permission change"));
        assert_eq!(harmless, Ok(Received::NoSpace));
        assert_eq!(phone.access("b"), Access::Active);
        assert!(responder(&phone.book(), &Intent::ContactCheck).is_ok());

        assert_eq!(phone.receive(&item("revocation")), Ok(received));
        phone.restart();
        assert_eq!(phone.access("b"), Access::Revoked);
        assert!(phone.others().iter().all(|other| *other == Access::Revoked));
        let own = responder(&phone.book(), &Intent::ContactCheck);
        assert_eq!(own, Err(INVALID));
    }
}

/// The new device is revoked already, so its self-revocation takes no trust away. It must not stop the other device of the contact.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_ignores_the_mark_of_a_revoked_device() {
    let mut phone = Phone::empty();
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    phone.receive(&item("admission")).unwrap();
    let admitted = phone.book().contact(hash_of(A)).unwrap().state().clone();
    let revocation = signed(&admitted, NEW, EventKind::Revocation, false);
    assert_eq!(phone.receive(&revocation), Ok(Received::Applied));
    phone.fill_events();
    let records = phone.records();
    assert_eq!(phone.receive(&of_the_new_device()), Ok(Received::NoSpace));
    phone.restart();
    assert_eq!(phone.records(), records);
    assert_eq!(phone.access(A), Access::Active);
}

/// This phone keeps a permission, so its standing is the same. The phone must not continue with the permission that it lost.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_still_ends_a_permission_of_this_phone() {
    let mut phone = Phone::empty();
    store_own(&phone.vault, own_device_c(), NOW).unwrap();
    store_contact(&phone.vault, &boris(), relationship("b"), "b", NOW).unwrap();
    phone.fill_events();
    let event = signed(&state("state"), C, EventKind::PermissionChange, true);
    assert_eq!(phone.receive(&event), Ok(Received::NoSpace));
    phone.restart();
    assert_eq!(phone.access("b"), Access::Suspended);
    assert!(phone.book().own().unwrap().0.is_behind());
    let own = responder(&phone.book(), &Intent::ContactCheck);
    assert_eq!(own, Err(INVALID));
}

/// One self-revocation marks two persons, and only one has an active relationship. The mark of this person has a reserve, and the other mark does not remove it.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_mark_without_a_reserve_does_not_stop_a_mark_with_one() {
    let mut phone = Phone::empty();
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    phone.receive(&item("admission")).unwrap();
    pair_stranger(&phone, true).unwrap();
    let head = phone.pending("s").head;
    phone.update(vec![change(&(relationship("s"), head, Access::Revoked))]);
    phone.fill_events();
    let records = phone.records();
    assert_eq!(phone.receive(&of_the_new_device()), Ok(Received::NoSpace));
    phone.restart();
    assert_eq!(phone.records(), records + 1);
    assert_eq!(phone.access(A), Access::Suspended);
    let behind = |name| phone.book().contact(hash_of(name)).unwrap().is_behind();
    assert!(behind(A));
    assert!(!behind(NEW));
}

/// One contact cannot use the space of the others. An event above the share stops the contact, also if it takes no trust away: the store never has this event, so it could not accept a later revocation.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_contact_has_a_share_of_the_journal() {
    let event = item("permission change");
    let revocation = item("revocation of B");
    let bytes = event.len();
    for share in [
        Share {
            bytes: bytes - 1,
            entries: 4,
        },
        Share { bytes, entries: 3 },
    ] {
        let mut phone = Phone::paired();
        let receive = |phone: &Phone, event: &[u8], share| {
            receive_within(&phone.vault, event, NOW, share).unwrap()
        };
        let records = phone.records();
        assert_eq!(receive(&phone, &event, share), Received::NoSpace);
        phone.restart();
        assert_eq!(phone.accesses(), [Access::Suspended; 3]);
        assert_eq!(phone.records(), records + 1);
        assert_eq!(receive(&phone, &revocation, share), Received::NoSpace);
        let stopped = [Access::Suspended, Access::Revoked, Access::Suspended];
        assert_eq!(phone.accesses(), stopped);
        assert_eq!(phone.records(), records + 1);

        let phone = Phone::paired();
        let exact = Share { bytes, entries: 4 };
        assert_eq!(receive(&phone, &event, exact), Received::Applied);
        let used = Share {
            bytes: 0,
            entries: 0,
        };
        let revocation = item("self-revocation");
        assert_eq!(receive(&phone, &revocation, used), Received::Applied);
        let accesses = [Access::Active, Access::Revoked, Access::Active];
        assert_eq!(phone.accesses(), accesses);
    }
}

/// A record that gives no trust stops each change, and the vault stays open.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_record_that_is_not_valid_is_a_storage_failure() {
    let phone = Phone::paired();
    let record = Entry::Trust(Zeroizing::new(vec![7]));
    phone.update(vec![record]);
    assert_eq!(read(&phone.journal()).err(), Some(STORAGE));
    assert_eq!(phone.receive(&item("revocation")), Err(STORAGE));
    assert_eq!(phone.accesses(), TRUSTED);
}
