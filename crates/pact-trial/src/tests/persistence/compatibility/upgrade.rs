// SPDX-License-Identifier: MPL-2.0

//! The upgrade of a journal whose cards have random device IDs.

use super::{Format, Phone, TrialStore, age_to, draft, reject_without_repair};
use crate::{
    identity::Card,
    journal::Journal,
    meeting::{Former, signing_keys},
};
use pact_crypto::vault::digest;
use pact_types::RoutingReference;
use zeroize::Zeroizing;

/// Puts a random device ID on each card, as the build before layout 33 did.
fn randomize(bytes: &mut [u8], cards: &[Vec<u8>]) {
    for (card, fill) in cards.iter().zip(0xe0..) {
        let id = &card[3..35];
        let places: Vec<_> = (0..bytes.len().saturating_sub(31))
            .filter(|at| bytes[*at..].starts_with(id))
            .collect();
        assert_ne!(places.len(), 0);
        for at in places {
            bytes[at..][..32].fill(fill);
        }
    }
}

#[test]
fn upgrade_from_random_device_ids_keeps_a_block_and_the_used_relationships() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let blocked = a.link(&c).unwrap();
    a.open().revoke(blocked).unwrap();
    a.open()
        .set_contact_alias(id, Some("Private".into()))
        .unwrap();
    let mut old = a.store.load().unwrap();
    let before = Journal::read(Zeroizing::new(old.clone())).unwrap();
    let blocked = before.pins[1].device;
    let mut cards = vec![before.profile.as_ref().unwrap().card.clone()];
    cards.extend(before.pins.iter().map(|pin| pin.peer.clone()));
    randomize(&mut old, &cards);
    reject_without_repair(&a, &old);
    assert_eq!(old[2], 40);
    old[2] = 32;
    *a.store.bytes.lock().unwrap() = old;

    assert_eq!(a.open().contacts().unwrap().len(), 0);
    assert_eq!(a.open().recovered_data().unwrap().contacts.len(), 2);
    let after = Journal::read(Zeroizing::new(a.store.load().unwrap())).unwrap();
    assert!(!after.outdated);
    assert_eq!(after.used, before.used);
    assert_eq!(after.pins.len(), 1);
    assert!(after.pins[0].revoked && after.pins[0].device == blocked);
    age_to(&b, Format::BiometricBundle);
    age_to(&c, Format::BiometricBundle);
    assert!(a.link(&c).is_err());
    a.link(&b).unwrap();
}

#[test]
fn archive_with_a_random_device_id_keeps_its_records_without_a_guide() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    a.link(&b).unwrap();
    let archive = a.open().export_archive(false).unwrap();
    let key = archive.take_recovery_key().unwrap();
    c.open()
        .restore_archive(archive.file().unwrap(), key, "C".into())
        .unwrap();
    assert!(c.open().replacement_plan().unwrap().is_some());
    let card = |phone: &Phone| {
        let journal = Journal::read(Zeroizing::new(phone.store.load().unwrap())).unwrap();
        journal.profile.unwrap().card
    };
    let mut bytes = c.store.load().unwrap();
    randomize(&mut bytes, &[card(&a)]);
    *c.store.bytes.lock().unwrap() = bytes;
    let opened = c.open();
    assert!(opened.replacement_plan().unwrap().is_none());
    assert_eq!(opened.recovered_data().unwrap().contacts.len(), 1);
}

/// A journal that the upgrade cannot write would lock the user out.
#[test]
fn upgrade_of_full_lists_with_the_largest_blocked_contacts_fits_the_limit() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    e.request_payment(draft()).unwrap();
    e.cancel_pending().unwrap();
    let bytes = Zeroizing::new(a.store.load().unwrap());
    let mut old = Journal::read(bytes.clone()).unwrap();
    let mut row = old.rows[0].clone();
    row.payment.as_mut().unwrap().purpose = "x".repeat(1_000);
    old.rows = vec![row; 4_095];
    let card = Card::read(&old.profile.as_ref().unwrap().card).unwrap();
    let keys = signing_keys(&card.management).unwrap();
    for number in 1..64 {
        let mut pin = Journal::read(bytes.clone()).unwrap().pins.remove(0);
        pin.id = [number; 32];
        old.pins.push(pin);
    }
    for pin in &mut old.pins {
        pin.revoked = true;
        pin.biometric.own = Some(keys.clone());
        pin.biometric.peer = Some(keys.clone());
        let route = RoutingReference::from_bytes([7; 32]);
        pin.met.as_mut().unwrap().former = (0..16)
            .map(|number| Former {
                id: [number; 32],
                routes: [route; 2],
            })
            .collect();
    }
    old.used = (0..4_096_u64)
        .map(|number| *digest(&number.to_be_bytes()).first_chunk().unwrap())
        .collect();
    let new = crate::archive::retire(old, card.approval_keys(), &card.management).unwrap();
    assert!(new.restored.len() > 2_000_000);
    assert_eq!((new.pins.len(), new.used.len()), (64, 4_096));
    new.encode().unwrap();
}
