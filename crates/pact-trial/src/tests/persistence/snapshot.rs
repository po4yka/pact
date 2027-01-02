// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialError, TrialIntent};
use crate::TrialRecoveryKind;

/// The number of reads and writes of the store in one call.
fn cost<T>(phone: &Phone, call: impl FnOnce() -> T) -> (T, [u64; 2]) {
    let count = || [&phone.store.loads, &phone.store.commits].map(|n| n.load(Ordering::SeqCst));
    let before = count();
    let value = call();
    let after = count();
    (value, [0, 1].map(|i| after[i].saturating_sub(before[i])))
}

#[test]
fn one_transaction_gives_every_field_of_a_screen() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    a.link(&c).unwrap();
    let packet = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let e = a.open();
    let (_, single) = cost(&a, || e.has_identity().unwrap());
    let (screen, all) = cost(&a, || e.snapshot(Some(id.clone())).unwrap());
    assert_eq!(all, single);

    assert!(screen.has_identity && !screen.paused);
    assert!(
        screen
            .contacts
            .iter()
            .map(|c| &c.contact)
            .eq(&e.contacts().unwrap())
    );
    for saved in &screen.contacts {
        let id = saved.contact.relationship_id.clone();
        assert_eq!(saved.access, e.request_access(id).unwrap());
    }
    assert_eq!(screen.contacts.len(), 2);
    assert_eq!(screen.history.len(), e.history().unwrap().len());
    assert_eq!(screen.tasks.len(), 1);
    assert_eq!(screen.tasks[0].kind, TrialRecoveryKind::ResendRequest);
    assert_eq!(screen.remote_stage, e.remote_stage().unwrap());
    assert_eq!(screen.devices.len(), 2);
    assert_eq!(screen.selected.unwrap().outgoing, Some(packet.clone()));
    assert!(e.snapshot(None).unwrap().selected.is_none());
}

#[test]
fn a_key_change_pauses_the_contact_and_an_unknown_contact_fails() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    a.open().start_rotation(id.clone(), a.native()).unwrap();
    let e = a.open();
    let screen = e.snapshot(Some(id)).unwrap();
    assert!(screen.paused && screen.selected.is_none());
    assert!(e.contact().unwrap().is_none());
    assert_eq!(e.snapshot(Some(vec![7; 32])).err(), Some(TrialError::Stale));
}
