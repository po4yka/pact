// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialIntent, rotation::rotate};

const DAY: u64 = 86_400_000;

fn sender(phone: &Phone, packet: &[u8]) -> Option<Vec<u8>> {
    phone.open().delivery_contact(packet.to_vec()).unwrap()
}

/// One request and its reply, each from a new process.
fn exchange(a: &Phone, b: &Phone, id: &[u8]) -> (Vec<u8>, Vec<u8>) {
    let request = a.selected(id).request(TrialIntent::ContactCheck).unwrap();
    let peer = b.selected(id);
    let review = peer.review(request.clone()).unwrap();
    let reply = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    (request, reply)
}

#[test]
fn a_request_and_a_reply_name_only_the_contact_that_sent_them() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let (request, reply) = exchange(&a, &b, &ab);
    assert_eq!(sender(&b, &request), Some(ab.clone()));
    assert_eq!(sender(&a, &reply), Some(ab.clone()));
    let (request, reply) = exchange(&c, &a, &ac);
    assert_eq!(sender(&a, &request), Some(ac.clone()));
    assert_eq!(sender(&c, &reply), Some(ac));
    assert_eq!(sender(&c, &request), None, "the packet of this phone");
    assert_eq!(sender(&b, &request), None, "the packet of another pair");
}

#[test]
fn malformed_and_revoked_routes_have_no_contact_and_keep_the_selection() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let request = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let e = b.selected(&id);
    for bad in [Vec::new(), b"pact1:".to_vec(), request[1..].to_vec()] {
        assert_eq!(e.delivery_contact(bad).unwrap(), None);
    }
    assert_eq!(
        e.delivery_contact(request.clone()).unwrap(),
        Some(id.clone())
    );
    assert!(e.history().unwrap().is_empty());
    e.review(request.clone()).unwrap();
    e.revoke(id).unwrap();
    assert_eq!(e.delivery_contact(request).unwrap(), None);
}

#[test]
fn a_changed_ciphertext_still_names_a_route_but_fails_the_review() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let mut request = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    *request.last_mut().unwrap() ^= 1;
    assert_eq!(sender(&b, &request), Some(id.clone()));
    assert!(b.selected(&id).review(request).is_err());
}

#[test]
fn an_unfinished_key_change_still_names_the_paused_contact() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let request = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    a.open().start_rotation(id.clone(), a.native()).unwrap();
    assert_eq!(sender(&a, &request), Some(id));

    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let late = c.selected(&ac).request(TrialIntent::ContactCheck).unwrap();
    a.open().start_device_rotation(false).unwrap();
    assert!(a.open().select(ac.clone()).is_err());
    assert_eq!(sender(&a, &late), Some(ac.clone()));
    rotate(&a, &b, &ab);
    let request = b.selected(&ab).request(TrialIntent::ContactCheck).unwrap();
    assert_eq!(sender(&a, &request), Some(ab));
    assert_eq!(sender(&a, &late), Some(ac));
}

#[test]
fn the_previous_route_names_the_contact_only_while_it_can_receive() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let (_, reply) = exchange(&a, &b, &id);
    rotate(&a, &b, &id);
    assert_eq!(sender(&a, &reply), Some(id.clone()));
    let request = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    assert_eq!(sender(&a, &request), Some(id.clone()));
    a.clock.store(DAY, Ordering::SeqCst);
    assert_eq!(sender(&a, &reply), None);
    assert_eq!(sender(&a, &request), Some(id));
}

#[test]
fn a_handoff_gives_only_the_live_packet_of_the_selected_contact() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let (e, peer) = (a.selected(&id), b.selected(&id));
    assert_eq!(e.handoff().unwrap(), None);
    let request = e.request(TrialIntent::ContactCheck).unwrap();
    assert_eq!(e.handoff().unwrap(), Some(request.clone()));
    assert_eq!(a.open().handoff().unwrap(), None, "no contact is selected");

    let review = peer.review(request).unwrap();
    assert_eq!(peer.handoff().unwrap(), None, "a review has no packet");
    let reply = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    assert_eq!(peer.handoff().unwrap(), Some(reply));

    let e = a.selected(&id);
    a.clock.store(299_999, Ordering::SeqCst);
    assert!(e.handoff().unwrap().is_some());
    a.clock.store(300_000, Ordering::SeqCst);
    assert_eq!(e.handoff().unwrap(), None);

    let request = e.request(TrialIntent::ContactCheck).unwrap();
    assert_eq!(e.handoff().unwrap(), Some(request));
    e.cancel_pending().unwrap();
    assert_eq!(e.handoff().unwrap(), None);
}

#[test]
fn a_request_on_a_retired_route_has_no_handoff() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    a.selected(&id).request_deferred().unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &id);
    let e = a.open();
    assert!(e.select(id).unwrap().pending);
    assert_eq!(e.handoff().unwrap(), None);
}
