// SPDX-License-Identifier: MPL-2.0

//! A journal without space, and a record that is not valid.

use super::{revocations::forged, *};

fn other(n: u8) -> RelationshipId {
    let mut id = [0xff; 32];
    id[0] = n;
    RelationshipId::from_bytes(id)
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
            used.event_limit - used.events - used.reserved_events,
            used.byte_limit - used.bytes - used.reserved_bytes,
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
        let length = u32::try_from(forged(1).len() + 16).unwrap();
        let count = self.free().1 / (2 * length);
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

/// The device refuses an event that takes no trust away, and it accepts the same bytes later.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_refuses_an_event_without_an_effect() {
    let event = item("permission change");
    let mut phone = Phone::empty();
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    phone.fill_events();
    let records = phone.records();
    assert_eq!(phone.receive(&event), Ok(Received::NoSpace));
    phone.restart();
    assert_eq!(phone.access(A), Access::Active);
    assert_eq!(phone.records(), records);
    phone.free_events();
    assert_eq!(phone.receive(&event), Ok(Received::Applied));
    assert_eq!(phone.access(A), Access::Active);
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
        let own = Pin {
            cores: [A, C].map(core).to_vec(),
            ..own_vector_identity(C)
        };
        store_own(&phone.vault, own, NOW).unwrap();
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

/// One contact cannot use the space of the others. The share does not stop a loss of trust.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_contact_has_a_share_of_the_journal() {
    let phone = Phone::paired();
    let receive = |event: &[u8], share| receive_within(&phone.vault, event, NOW, share);
    let event = item("revocation of B");
    let records = phone.records();
    let harmless = item("permission change");
    let share = harmless.len() - 1;
    assert_eq!(receive(&harmless, share), Ok(Received::NoSpace));
    assert_eq!(phone.accesses(), TRUSTED);
    assert_eq!(phone.records(), records);
    assert_eq!(receive(&event, event.len()), Ok(Received::Applied));
    assert_eq!(phone.records(), records + 1);
    assert_eq!(receive(&harmless, event.len()), Ok(Received::NoSpace));
    let stopped = [Access::Suspended, Access::Revoked, Access::Suspended];
    assert_eq!(phone.accesses(), stopped);
    assert_eq!(phone.records(), records + 2);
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
