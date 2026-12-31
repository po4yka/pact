// SPDX-License-Identifier: MPL-2.0

use super::{Phone, TrialStore};

#[test]
fn two_members_exchange_the_original_event_without_transferring_trust() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    c.open().create_identity(super::name("Carol"));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let bc = b.link(&c).unwrap();
    let enable = |p: &Phone, id: &Vec<u8>| p.open().set_circle_member(id.clone(), true).unwrap();
    enable(&a, &ab);
    assert!(
        a.open()
            .trust_update(ab.clone(), ac.clone(), a.native())
            .is_err()
    );
    enable(&a, &ac);
    enable(&b, &ab);
    let ask = check_request(&a, &b, &ab, &ac, &bc);
    b.open().revoke(bc.clone()).unwrap();
    let local = b
        .open()
        .trust_update(ab.clone(), bc.clone(), b.native())
        .unwrap();
    assert!(
        !a.open()
            .inspect_trust_update(ab.clone(), local)
            .unwrap()
            .revocation
    );
    let event = c.open().self_revocation(c.native()).unwrap();
    b.apply_revocation(event).unwrap();
    let packet = b
        .open()
        .trust_update(ab.clone(), bc.clone(), b.native())
        .unwrap();
    check_delivery(&a, &ab, &ac, &packet);
    let report = b.open().inspect_trust_update(ab.clone(), ask).unwrap();
    assert_eq!(report.subject.status, crate::TrialCircleStatus::Revoked);
    a.open().set_circle_member(ac.clone(), false).unwrap();
    assert!(a.open().set_circle_member(ac.clone(), true).is_err());
    assert!(
        a.open()
            .trust_update(ab.clone(), ac.clone(), a.native())
            .is_err()
    );
    assert!(a.open().apply_trust_update(ab, ac, packet).is_err());
}

fn check_delivery(a: &Phone, ab: &[u8], ac: &[u8], packet: &[u8]) {
    let mut bad = packet.to_vec();
    *bad.last_mut().unwrap() ^= 1;
    assert!(a.open().inspect_trust_update(ab.to_vec(), bad).is_err());
    assert!(
        a.open()
            .inspect_trust_update(ac.to_vec(), packet.to_vec())
            .is_err()
    );
    let preview = a
        .open()
        .inspect_trust_update(ab.to_vec(), packet.to_vec())
        .unwrap();
    assert!(preview.revocation);
    assert_eq!(preview.subject.id, ac);
    assert!(a.open().select(ac.to_vec()).is_ok());
    assert!(
        a.open()
            .apply_trust_update(ab.to_vec(), ab.to_vec(), packet.to_vec())
            .is_err()
    );
    a.open()
        .apply_trust_update(ab.to_vec(), ac.to_vec(), packet.to_vec())
        .unwrap();
    assert!(a.open().select(ac.to_vec()).is_err());
    let saved = a.store.load().unwrap();
    a.open()
        .apply_trust_update(ab.to_vec(), ac.to_vec(), packet.to_vec())
        .unwrap();
    assert_eq!(a.store.load().unwrap(), saved);
}

fn check_request(a: &Phone, b: &Phone, ab: &[u8], ac: &[u8], bc: &[u8]) -> Vec<u8> {
    let ask = a
        .open()
        .trust_update(ab.to_vec(), ac.to_vec(), a.native())
        .unwrap();
    assert!(
        b.open()
            .inspect_trust_update(ab.to_vec(), ask.clone())
            .is_err()
    );
    b.open().set_circle_member(bc.to_vec(), true).unwrap();
    let view = b
        .open()
        .inspect_trust_update(ab.to_vec(), ask.clone())
        .unwrap();
    assert_eq!(view.subject.id, bc);
    assert!(!view.revocation);
    assert!(
        b.open()
            .apply_trust_update(ab.to_vec(), bc.to_vec(), ask.clone())
            .is_err()
    );
    ask
}

#[test]
fn a_block_with_an_event_of_the_older_form_asks_instead_of_forwarding() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    c.open().create_identity(super::name("Carol"));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    for id in [&ab, &ac] {
        a.open().set_circle_member(id.clone(), true).unwrap();
    }
    a.open().revoke(ac.clone()).unwrap();
    let blocked = ac.clone();
    a.open()
        .run(move |s| {
            let pin = s.journal.pins.iter_mut().find(|p| blocked == p.id);
            pin.unwrap().evidence = vec![0x82, 0];
            Ok(())
        })
        .unwrap();
    let members = a.open().circle_members().unwrap();
    let member = members.iter().find(|m| m.id == ac).unwrap();
    assert_eq!(member.status, crate::TrialCircleStatus::LocalBlock);
    assert!(a.open().trust_update(ab, ac, a.native()).is_ok());
}
