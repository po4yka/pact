// SPDX-License-Identifier: MPL-2.0

use super::{Phone, TrialStore};

fn admission(primary: &Phone, secondary: &Phone, id: &[u8]) -> Vec<u8> {
    let proof = secondary
        .open()
        .device_proof(id.to_vec(), secondary.native())
        .unwrap();
    primary
        .open()
        .admit_device(id.to_vec(), proof, primary.native())
        .unwrap()
}

#[test]
fn admission_survives_restart_without_importing_routes() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    c.open().offer(super::name("Carol")).unwrap();
    a.link(&c).unwrap();
    let initial = a.store.load().unwrap();
    assert_eq!(initial.first(), Some(&0x87));
    let event = admission(&a, &b, &ab);
    assert!(event.len() <= 32768);
    assert_eq!(a.store.load().unwrap().first(), Some(&0x89));
    let saved = a.open().device_links().unwrap().pop().unwrap();
    assert_eq!(saved.event, event);
    assert_ne!(saved.primary_id, saved.secondary_id);
    assert_eq!(saved.primary_name, "Phone ALICE");
    assert_eq!(saved.secondary_name, "Phone BORIS");
    b.open().accept_device(event.clone()).unwrap();
    b.open().accept_device(event.clone()).unwrap();
    assert_eq!(b.open().contacts().unwrap().len(), 1);
    assert_eq!(b.open().device_links().unwrap().len(), 1);
    assert!(c.open().accept_device(event.clone()).is_err());
    assert_eq!(c.open().contacts().unwrap().len(), 1);
    let bc = b.link(&c).unwrap();
    c.open().accept_device(event.clone()).unwrap();
    assert_eq!(c.open().device_links().unwrap().pop().unwrap().event, event);
    c.open().revoke(bc).unwrap();
    assert!(c.open().device_links().unwrap().is_empty());
    assert!(c.open().accept_device(event).is_err());
    assert_eq!(c.open().contacts().unwrap().len(), 1);
}
