// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialError, TrialIntent, TrialStore, compatibility::age, draft};
use crate::TrialRemoval;

#[test]
fn a_blocked_device_returns_only_after_removal_on_both_phones_and_a_new_pairing() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let old = a.link(&b).unwrap();
    let packet = b.selected(&old).request(TrialIntent::ContactCheck).unwrap();
    a.open().revoke(old.clone()).unwrap();
    let saved = a.open().saved_devices().unwrap().remove(0);
    assert!(saved.blocked);
    assert_eq!(saved.removal, TrialRemoval::Allowed);
    assert!(a.link(&b).is_err());
    a.open().remove_device(old.clone()).unwrap();
    assert_eq!(a.open().contacts().unwrap().len(), 0);
    assert_eq!(a.open().saved_devices().unwrap().len(), 0);
    assert!(a.open().select(old.clone()).is_err());
    b.open().remove_device(old.clone()).unwrap();
    let new = a.link(&b).unwrap();
    assert_ne!(old, new);
    assert!(a.selected(&new).review(packet).is_err());
    let fresh = b.selected(&new).request(TrialIntent::ContactCheck).unwrap();
    a.selected(&new).review(fresh).unwrap();
}

#[test]
fn removal_deletes_only_the_data_of_the_selected_contact() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    for id in [&ab, &ac] {
        a.open()
            .set_contact_alias(id.clone(), Some("Label".into()))
            .unwrap();
        a.open().set_circle_member(id.clone(), true).unwrap();
        a.selected(id).request_payment(draft()).unwrap();
    }
    let e = a.selected(&ab);
    e.remove_device(ab.clone()).unwrap();
    assert!(e.contact().unwrap().is_none());
    let reopened = a.open();
    let contacts = reopened.contacts().unwrap();
    assert_eq!(contacts.len(), 1);
    assert_eq!(contacts[0].relationship_id, ac);
    assert_eq!(contacts[0].local_alias.as_deref(), Some("Label"));
    let history = reopened.history().unwrap();
    assert_eq!(history.len(), 1);
    assert_eq!(history[0].relationship_id, ac);
    assert!(reopened.select(ac).unwrap().outgoing.is_some());
}

#[test]
fn a_signed_revocation_cannot_be_removed() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let event = b.open().self_revocation(b.native()).unwrap();
    a.apply_revocation(event).unwrap();
    let before = a.store.load().unwrap();
    assert_eq!(
        a.open().saved_devices().unwrap()[0].removal,
        TrialRemoval::Revoked
    );
    assert!(matches!(
        a.open().remove_device(id),
        Err(TrialError::Rejected)
    ));
    assert_eq!(a.store.load().unwrap(), before);
    assert!(a.link(&b).is_err());
}

#[test]
fn a_linked_device_stays_even_after_a_local_block() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let proof = b.open().device_proof(id.clone(), b.native()).unwrap();
    a.open()
        .admit_device(id.clone(), proof, a.native())
        .unwrap();
    assert!(a.open().remove_device(id.clone()).is_err());
    a.open().revoke(id.clone()).unwrap();
    assert_eq!(
        a.open().saved_devices().unwrap()[0].removal,
        TrialRemoval::Linked
    );
    assert!(a.open().remove_device(id).is_err());
    assert_eq!(a.open().trust_history().unwrap().len(), 1);
}

#[test]
fn a_block_from_before_an_upgrade_cannot_be_removed() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    a.link(&c).unwrap();
    let event = b.open().self_revocation(b.native()).unwrap();
    a.apply_revocation(event).unwrap();
    age(&a);
    let saved = a.open().saved_devices().unwrap();
    assert_eq!(saved.len(), 1);
    assert_eq!(saved[0].removal, TrialRemoval::Retired);
    assert!(a.open().remove_device(id).is_err());
    assert_eq!(a.open().saved_devices().unwrap().len(), 1);

    age(&c);
    let new = a.link(&c).unwrap();
    a.open().revoke(new.clone()).unwrap();
    a.open().remove_device(new).unwrap();
    assert_eq!(a.open().saved_devices().unwrap().len(), 1);
}

#[test]
fn an_unknown_device_and_a_failed_commit_change_nothing() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let before = a.store.load().unwrap();
    assert!(a.open().remove_device(vec![0; 32]).is_err());
    let e = a.open();
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(e.remove_device(id).is_err());
    a.store.fail.store(false, Ordering::SeqCst);
    assert_eq!(a.store.load().unwrap(), before);
    assert_eq!(a.open().contacts().unwrap().len(), 1);
}
