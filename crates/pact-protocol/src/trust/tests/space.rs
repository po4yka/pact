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

    /// Uses each free event of the journal: first with contacts that have no trust record, and then with self-revocations of an unknown device.
    fn fill(&self) {
        let used = self.vault.unlock().unwrap().journal_capacity.unwrap();
        let free = used.event_limit - used.events - used.reserved_events;
        let contact = |n| {
            Entry::Pair(Contact {
                relationship: other(n),
                device: DeviceId::from_bytes([n; 32]),
                pin: KeyBundleHash::from_bytes([n; 64]),
                label: Zeroizing::new("other".to_owned()),
                head: state("state").hash(DOMAIN).unwrap(),
            })
        };
        self.update((1..=u8::try_from(free / 3).unwrap()).map(contact).collect());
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

/// The record of the event has no space. Each device of the person stops, and each other contact stays active. When the journal has space again, the same bytes complete the change.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_still_ends_the_trust_in_a_contact() {
    for (event, access, open) in [
        ("revocation", Access::Revoked, false),
        ("permission change", Access::Suspended, true),
    ] {
        let mut phone = Phone::empty();
        store_own(&phone.vault, own(), NOW).unwrap();
        phone.pair(A);
        phone.pair(C);
        if open {
            phone.begin(C).unwrap();
        }
        phone.fill();
        let records = phone.records();
        let accesses = |phone: &Phone| [A, C].map(|name| phone.access(name));

        assert_eq!(phone.receive(&item(event)), Ok(Received::NoSpace));
        phone.restart();
        let stopped = [Access::Suspended, access];
        assert_eq!(accesses(&phone), stopped, "{event}");
        assert!(phone.others().iter().all(|other| *other == Access::Active));
        assert_eq!(phone.records(), records);
        if open {
            assert_eq!(phone.phase(C), Phase::Invalidated);
            assert_eq!(phone.approve(C), Err(STALE));
            phone.restart();
        }
        assert_eq!(phone.receive(&item(event)), Ok(Received::NoSpace));

        let head = state("state").hash(DOMAIN).unwrap();
        let end = |n| {
            Entry::Change(TrustChange {
                relationship: other(n),
                previous: head,
                head,
                access: Access::Revoked,
            })
        };
        phone.update((1..=4).map(end).collect());
        assert_eq!(phone.receive(&item(event)), Ok(Received::Applied));
        phone.restart();
        assert_eq!(accesses(&phone), stopped, "{event}");
        assert_eq!(phone.records(), records + 1);
    }
}

/// An event of the own identity concerns each relationship, also one without a trust record. A revocation of this phone frees the reserve of each contact, so its record has space.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_journal_still_ends_the_trust_in_this_phone() {
    for (event, received, access) in [
        ("permission change", Received::NoSpace, Access::Suspended),
        ("revocation", Received::Applied, Access::Revoked),
    ] {
        let mut phone = Phone::empty();
        let own = Pin {
            cores: [A, C].map(core).to_vec(),
            ..own_vector_identity(C)
        };
        store_own(&phone.vault, own, NOW).unwrap();
        store_contact(&phone.vault, &boris(), relationship("b"), "b", NOW).unwrap();
        phone.fill();
        assert_eq!(phone.receive(&item(event)), Ok(received));
        phone.restart();
        assert_eq!(phone.access("b"), access);
        let others = phone.others();
        assert!(others.len() > 100);
        assert!(others.iter().all(|other| *other == access));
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
