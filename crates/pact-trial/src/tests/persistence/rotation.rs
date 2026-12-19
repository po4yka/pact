// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialIntent};
use crate::TrialRotationPhase;

fn rotate(a: &Phone, b: &Phone, id: &[u8]) {
    let exchange = |phone: &Phone, packet: Vec<u8>| {
        phone
            .open()
            .advance_rotation(id.to_vec(), packet, phone.native())
            .unwrap()
    };
    let offer = a.open().start_rotation(id.to_vec(), a.native()).unwrap();
    assert_eq!(offer.phase, TrialRotationPhase::Offer);
    assert_eq!(
        a.open().current_rotation(id.to_vec()).unwrap().packet,
        offer.packet
    );
    let challenge = exchange(b, offer.packet.clone());
    assert_eq!(challenge.phase, TrialRotationPhase::Challenge);
    assert_eq!(exchange(b, offer.packet).packet, challenge.packet);
    let proof = exchange(a, challenge.packet.clone());
    assert_eq!(proof.phase, TrialRotationPhase::Proof);
    assert_eq!(exchange(a, challenge.packet).packet, proof.packet);
    assert_eq!(
        exchange(b, proof.packet.clone()).phase,
        TrialRotationPhase::Complete
    );
    assert_eq!(exchange(b, proof.packet).packet, Vec::<u8>::new());
}

fn check(a: &Phone, b: &Phone, id: &[u8]) {
    let request = a.selected(id).request(TrialIntent::ContactCheck).unwrap();
    let peer = b.selected(id);
    let review = peer.review(request).unwrap();
    let reply = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    assert_eq!(
        a.selected(id).accept(reply).unwrap().decision,
        Some(TrialDecision::Approve)
    );
}

#[test]
fn rotation_persists_both_routes_and_updates_the_next_predecessor() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    rotate(&a, &b, &id);
    check(&a, &b, &id);
    check(&b, &a, &id);
    rotate(&b, &a, &id);
    rotate(&a, &b, &id);
    check(&b, &a, &id);
}

#[test]
fn earlier_response_survives_one_cutover_and_leaves_no_old_outbox() {
    for rotations in 1..=2 {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let id = a.link(&b).unwrap();
        let request = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
        let peer = b.selected(&id);
        let review = peer.review(request).unwrap();
        let reply = peer
            .decide(review.operation_id, TrialDecision::Decline)
            .unwrap();
        for _ in 0..rotations {
            rotate(&a, &b, &id);
        }
        assert!(b.open().select(id.clone()).unwrap().reply.is_none());
        let result = a.selected(&id).accept(reply);
        if rotations == 1 {
            assert_eq!(result.unwrap().decision, Some(TrialDecision::Decline));
        } else {
            assert!(result.is_err());
        }
    }
}

#[test]
fn deferred_replies_need_both_a_live_previous_route_and_the_original_deadline() {
    const HOUR: u64 = 3_600_000;
    const DAY: u64 = 24 * HOUR;
    for (arrival, reboot) in [(DAY - 1, false), (DAY, false), (2 * HOUR, true)] {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let id = a.link(&b).unwrap();
        let request = a.selected(&id).request_deferred().unwrap();
        let peer = b.selected(&id);
        let review = peer.review(request).unwrap();
        let reply = peer
            .decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
        a.clock.store(HOUR, Ordering::SeqCst);
        rotate(&a, &b, &id);
        a.clock.store(arrival, Ordering::SeqCst);
        if reboot {
            a.store.boot.store(1, Ordering::SeqCst);
        }
        let result = a.selected(&id).accept(reply);
        if !reboot && arrival < DAY {
            assert_eq!(result.unwrap().decision, Some(TrialDecision::Approve));
        } else {
            assert!(result.is_err());
            assert_eq!(
                a.open().history().unwrap()[0].status,
                super::TrialStatus::Expired
            );
        }
    }
}

#[test]
fn rejects_unsigned_changes_and_revocation_prevents_resuming() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let mut packet = a
        .open()
        .start_rotation(id.clone(), a.native())
        .unwrap()
        .packet;
    packet[130] ^= 1;
    assert!(
        b.open()
            .advance_rotation(id.clone(), packet, b.native())
            .is_err()
    );
    assert_eq!(
        b.open().current_rotation(id.clone()).unwrap().phase,
        TrialRotationPhase::Idle
    );
    a.open().revoke(id.clone()).unwrap();
    assert!(a.open().current_rotation(id).is_err());
}

#[test]
fn late_request_uses_only_one_previous_route_on_the_original_boot() {
    for reboot in [false, true] {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let id = a.link(&b).unwrap();
        let packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
        rotate(&a, &b, &id);
        if reboot {
            a.store.boot.store(1, Ordering::SeqCst);
        }
        let review = a.selected(&id).review(packet);
        if reboot {
            assert!(review.is_err());
            check(&b, &a, &id);
        } else {
            review.unwrap();
            assert!(a.open().select(id).unwrap().review.is_some());
        }
    }
}

#[test]
fn failed_challenge_signature_cannot_restore_old_exports_and_the_offer_can_resume() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let _packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let offer = a.open().start_rotation(id.clone(), a.native()).unwrap();
    assert!(
        b.open()
            .advance_rotation(id.clone(), offer.packet.clone(), c.native())
            .is_err()
    );
    assert!(b.open().select(id.clone()).is_err());
    let pending = b.open().current_rotation(id.clone()).unwrap();
    assert_eq!(pending.phase, TrialRotationPhase::Challenge);
    assert_eq!(pending.packet.len(), 0);
    let challenge = b
        .open()
        .advance_rotation(id.clone(), offer.packet, b.native())
        .unwrap();
    let proof = a
        .open()
        .advance_rotation(id.clone(), challenge.packet, a.native())
        .unwrap();
    b.open()
        .advance_rotation(id.clone(), proof.packet, b.native())
        .unwrap();
    assert!(b.open().select(id.clone()).unwrap().outgoing.is_none());
    check(&a, &b, &id);
}

#[test]
fn a_missing_proof_can_be_recovered_even_after_the_next_offer() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let start = || {
        a.open()
            .start_rotation(id.clone(), a.native())
            .unwrap()
            .packet
    };
    let send = |phone: &Phone, packet: Vec<u8>| {
        phone
            .open()
            .advance_rotation(id.clone(), packet, phone.native())
            .unwrap()
    };
    let challenge = send(&b, start());
    let lost = send(&a, challenge.packet.clone());
    let next = start();
    assert!(
        b.open()
            .advance_rotation(id.clone(), next.clone(), b.native())
            .is_err()
    );
    let saved = b.open().current_rotation(id.clone()).unwrap();
    let resent = send(&a, saved.packet);
    assert_eq!(resent.packet, lost.packet);
    assert_eq!(resent.phase, TrialRotationPhase::Proof);
    assert_eq!(a.open().current_rotation(id.clone()).unwrap().packet, next);
    send(&b, resent.packet);
    let new_challenge = send(&b, next);
    let new_proof = send(&a, new_challenge.packet);
    send(&b, new_proof.packet);
    assert!(
        a.open()
            .advance_rotation(id.clone(), challenge.packet, a.native())
            .is_err()
    );
    check(&a, &b, &id);
}

#[test]
fn concurrent_offers_choose_one_direction_and_keep_both_contacts() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let offer_a = a.open().start_rotation(id.clone(), a.native()).unwrap();
    let offer_b = b.open().start_rotation(id.clone(), b.native()).unwrap();
    let left = a
        .open()
        .advance_rotation(id.clone(), offer_b.packet, a.native());
    let right = b
        .open()
        .advance_rotation(id.clone(), offer_a.packet, b.native());
    let (owner, other, challenge) = match (left, right) {
        (Ok(challenge), Err(_)) => (&b, &a, challenge),
        (Err(_), Ok(challenge)) => (&a, &b, challenge),
        _ => panic!("one device must issue the challenge"),
    };
    let proof = owner
        .open()
        .advance_rotation(id.clone(), challenge.packet, owner.native())
        .unwrap();
    other
        .open()
        .advance_rotation(id.clone(), proof.packet, other.native())
        .unwrap();
    check(&a, &b, &id);
    check(&b, &a, &id);
}
