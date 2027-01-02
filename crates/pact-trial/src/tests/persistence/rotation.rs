// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialIntent};
use crate::{TrialRotationPhase, deferred::CLOCK_STEP};

fn advance(phone: &Phone, id: &[u8], packet: Vec<u8>) -> crate::TrialRotation {
    phone
        .open()
        .advance_rotation(id.to_vec(), packet, phone.native())
        .unwrap()
}

pub(super) fn rotate(a: &Phone, b: &Phone, id: &[u8]) {
    let exchange = |phone: &Phone, packet| advance(phone, id, packet);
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

#[test]
fn device_change_stages_one_generation_and_pauses_every_contact_until_confirmation() {
    let (a, b, c, d) = (Phone::new(1), Phone::new(2), Phone::new(3), Phone::new(4));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let initial = a.open().device_rotation().unwrap();
    assert_eq!(initial.generation, 1);
    assert!(!initial.overlap);
    let progress = a.open().start_device_rotation(false).unwrap();
    assert_eq!(progress.generation, 2);
    assert!(progress.overlap);
    assert_eq!(progress.pending, vec![ab.clone(), ac.clone()]);
    assert!(a.open().select(ab.clone()).is_err());
    assert!(a.open().select(ac.clone()).is_err());
    rotate(&a, &b, &ab);
    check(&a, &b, &ab);
    assert!(a.open().start_rotation(ab.clone(), a.native()).is_err());
    assert_eq!(
        a.open().device_rotation().unwrap().pending,
        vec![ac.clone()]
    );
    rotate(&a, &c, &ac);
    check(&a, &c, &ac);
    assert_eq!(a.open().device_rotation().unwrap().pending.len(), 0);
    let ad = a.link(&d).unwrap();
    assert!(a.open().select(ad.clone()).is_err());
    assert_eq!(
        a.open().device_rotation().unwrap().pending,
        vec![ad.clone()]
    );
    rotate(&a, &d, &ad);
    check(&d, &a, &ad);
    verify_routes(&a, &ab, &ac, &ad);
}

fn verify_routes(a: &Phone, ab: &[u8], ac: &[u8], ad: &[u8]) {
    let exchange = a.open();
    let state = exchange.session.lock().unwrap();
    let journal = &state.as_ref().unwrap().journal;
    let key = |id: &[u8]| journal.active(id).unwrap().rotation.local_hashes().unwrap();
    assert_eq!(key(ab)[0], key(ac)[0]);
    assert_eq!(key(ab)[0], key(ad)[0]);
    assert_ne!(key(ab)[1], key(ac)[1]);
    assert_ne!(key(ab)[2], key(ac)[2]);
}

#[test]
fn device_change_cuts_off_late_contacts_on_the_original_clock() {
    const DAY: u64 = 86_400_000;
    for reboot in [false, true] {
        let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
        let ab = a.link(&b).unwrap();
        let ac = a.link(&c).unwrap();
        a.open().start_device_rotation(false).unwrap();
        rotate(&a, &b, &ab);
        a.clock.store(DAY - 100, Ordering::SeqCst);
        c.clock.store(DAY - 100, Ordering::SeqCst);
        let late = c.selected(&ac).request_deferred().unwrap();
        rotate(&a, &c, &ac);
        assert!(a.open().device_rotation().unwrap().overlap);
        if reboot {
            a.store.boot.store(1, Ordering::SeqCst);
        } else {
            a.clock.store(DAY, Ordering::SeqCst);
        }
        assert!(!a.open().device_rotation().unwrap().overlap);
        assert!(a.selected(&ac).review(late).is_err());
        check(&c, &a, &ac);
    }
}

#[test]
fn offline_peer_skips_a_device_generation_and_cannot_reopen_an_old_route() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let original = c.selected(&ac).request_deferred().unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    let progress = a.open().start_device_rotation(false).unwrap();
    assert_eq!(progress.generation, 3);
    rotate(&a, &b, &ab);
    rotate(&a, &c, &ac);
    assert!(a.selected(&ac).review(original).is_err());
    check(&a, &c, &ac);
}

#[test]
fn emergency_closes_all_outboxes_and_cannot_restore_a_delayed_reply() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    rotate(&a, &c, &ac);
    let request = a.selected(&ab).request_deferred().unwrap();
    let peer = b.selected(&ab);
    let review = peer.review(request).unwrap();
    let delayed = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    let request = c.selected(&ac).request_deferred().unwrap();
    let local = a.selected(&ac);
    let review = local.review(request).unwrap();
    local
        .decide(review.operation_id, TrialDecision::Decline)
        .unwrap();
    assert!(a.open().select(ac.clone()).unwrap().reply.is_some());
    let status = a.open().start_device_rotation(true).unwrap();
    assert!(!status.overlap);
    assert!(a.open().select(ac.clone()).is_err());
    rotate(&a, &c, &ac);
    rotate(&a, &b, &ab);
    assert!(a.open().select(ac.clone()).unwrap().reply.is_none());
    assert!(a.open().select(ab.clone()).unwrap().outgoing.is_none());
    assert!(a.selected(&ab).accept(delayed).is_err());
    check(&a, &c, &ac);
}

#[test]
fn failed_device_stage_never_publishes_a_partial_change() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    let e = a.open();
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(e.start_device_rotation(false).is_err());
    a.store.fail.store(false, Ordering::SeqCst);
    assert_eq!(a.open().device_rotation().unwrap().generation, 1);
    check(&a, &b, &ab);
}

#[test]
fn planned_device_change_waits_for_an_incoming_offer_and_its_proof() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ac = a.link(&c).unwrap();
    let ab = a.link(&b).unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &c, &ac);
    rotate(&a, &b, &ab);
    let offer = b.open().start_rotation(ab.clone(), b.native()).unwrap();
    let respond = |signer: &Phone| {
        a.open()
            .advance_rotation(ab.clone(), offer.packet.clone(), signer.native())
    };
    assert!(respond(&c).is_err());
    assert!(a.open().start_device_rotation(false).is_err());
    let challenge = respond(&a).unwrap();
    assert!(a.open().start_device_rotation(false).is_err());
    assert_eq!(a.open().device_rotation().unwrap().generation, 2);
    check(&a, &c, &ac);
    let saved = a.open().current_rotation(ab.clone()).unwrap();
    assert_eq!(saved.packet, challenge.packet);
    let proof = advance(&b, &ab, challenge.packet);
    advance(&a, &ab, proof.packet);
    check(&a, &b, &ab);
    assert_eq!(a.open().start_device_rotation(false).unwrap().generation, 3);
}

#[test]
fn closing_a_predecessor_discards_its_undelivered_challenge() {
    for emergency in [true, false] {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let id = a.link(&b).unwrap();
        a.open().start_device_rotation(false).unwrap();
        rotate(&a, &b, &id);
        if !emergency {
            a.open().start_device_rotation(false).unwrap();
        }
        let offer = b.open().start_rotation(id.clone(), b.native()).unwrap();
        let challenge = advance(&a, &id, offer.packet);
        assert_eq!(challenge.phase, TrialRotationPhase::Challenge);
        if emergency {
            a.open().start_device_rotation(true).unwrap();
        } else {
            a.clock.store(86_400_000, Ordering::SeqCst);
            b.clock.store(86_400_000, Ordering::SeqCst);
        }
        assert!(!a.open().device_rotation().unwrap().overlap);
        let saved = a.open().current_rotation(id.clone()).unwrap();
        assert_eq!(saved.phase, TrialRotationPhase::Idle);
        assert_eq!(saved.packet, Vec::<u8>::new());
        assert!(a.open().select(id.clone()).is_err());
        b.open().start_device_rotation(false).unwrap();
        rotate(&a, &b, &id);
        rotate(&b, &a, &id);
        check(&a, &b, &id);
    }
}

#[test]
fn full_route_history_blocks_only_planned_changes() {
    for competing in [false, true] {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let id = a.link(&b).unwrap();
        a.open().start_device_rotation(false).unwrap();
        rotate(&a, &b, &id);
        a.open()
            .run(|s| s.journal.leave_one_route_slot(&id))
            .unwrap();
        a.open().start_device_rotation(false).unwrap();
        if competing {
            let offer = b.open().start_rotation(id.clone(), b.native()).unwrap();
            let attempt = a
                .open()
                .advance_rotation(id.clone(), offer.packet, a.native());
            assert!(attempt.is_err());
            a.open().start_rotation(id, a.native()).unwrap();
            continue;
        }
        rotate(&a, &b, &id);
        assert!(a.open().start_device_rotation(false).is_err());
        check(&a, &b, &id);
        check(&b, &a, &id);
        assert!(!a.open().start_device_rotation(true).unwrap().overlap);
        assert!(a.open().select(id).is_err());
    }
}

#[test]
fn newer_generation_supersedes_an_unfinished_offer_without_restoring_it() {
    for interrupted in [false, true] {
        let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
        let id = a.link(&b).unwrap();
        a.open().start_device_rotation(false).unwrap();
        let first = a
            .open()
            .start_rotation(id.clone(), a.native())
            .unwrap()
            .packet;
        let signer = if interrupted { c.native() } else { b.native() };
        let previous = b.open().advance_rotation(id.clone(), first.clone(), signer);
        assert_eq!(previous.is_err(), interrupted);
        a.open().start_device_rotation(true).unwrap();
        let second = a
            .open()
            .start_rotation(id.clone(), a.native())
            .unwrap()
            .packet;
        let next = b
            .open()
            .advance_rotation(id.clone(), second, b.native())
            .unwrap();
        assert!(
            b.open()
                .advance_rotation(id.clone(), first, b.native())
                .is_err()
        );
        if let Ok(obsolete) = previous {
            assert!(
                a.open()
                    .advance_rotation(id.clone(), obsolete.packet, a.native())
                    .is_err()
            );
        }
        let proof = a
            .open()
            .advance_rotation(id.clone(), next.packet, a.native())
            .unwrap();
        b.open()
            .advance_rotation(id.clone(), proof.packet, b.native())
            .unwrap();
        check(&a, &b, &id);
    }
}

#[test]
fn managed_change_allows_only_the_delayed_reply_for_an_old_pending_request() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    let request = a.selected(&ab).request_deferred().unwrap();
    let peer = b.selected(&ab);
    let review = peer.review(request).unwrap();
    let delayed = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    let waiting = a.open().select(ab.clone()).unwrap();
    assert!(waiting.pending && waiting.outgoing.is_none());
    let tasks = a.open().recovery_tasks().unwrap();
    assert_eq!(tasks.len(), 1);
    assert_eq!(tasks[0].kind, crate::TrialRecoveryKind::AwaitReply);
    assert_eq!(tasks[0].relationship_id, ab);
    let recipient = b.open().select(ab.clone()).unwrap();
    assert!(!recipient.pending && recipient.reply.is_none());
    assert_eq!(
        a.selected(&ab).accept(delayed).unwrap().decision,
        Some(TrialDecision::Approve)
    );
    assert!(!a.open().select(ab).unwrap().pending);
}

#[test]
fn adopting_a_device_key_closes_legacy_generations_without_a_grace_period() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    rotate(&a, &b, &ab);
    let before = b.selected(&ab).request_deferred().unwrap();
    let progress = a.open().start_device_rotation(false).unwrap();
    assert_eq!(progress.generation, 3);
    assert!(!progress.overlap);
    rotate(&a, &c, &ac);
    rotate(&a, &b, &ab);
    assert!(a.selected(&ab).review(before).is_err());
    check(&a, &b, &ab);
    check(&a, &c, &ac);
}

#[test]
fn clock_rollback_closes_offline_predecessors_before_the_next_offer() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    let old = b.selected(&ab).request_deferred().unwrap();
    a.open().start_device_rotation(false).unwrap();
    a.clock.store(CLOCK_STEP, Ordering::SeqCst);
    assert!(a.open().device_rotation().unwrap().overlap);
    a.clock.store(CLOCK_STEP - 1, Ordering::SeqCst);
    assert!(!a.open().device_rotation().unwrap().overlap);
    b.clock.store(CLOCK_STEP - 1, Ordering::SeqCst);
    rotate(&a, &b, &ab);
    assert!(a.selected(&ab).review(old).is_err());
    check(&a, &b, &ab);
}

#[test]
fn offline_closure_and_device_clock_leave_space_for_revocation_in_a_full_journal() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    rotate(&a, &c, &ac);
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    super::fill_to_revocation_reserve(&a.selected(&ab));
    a.clock.store(65_536, Ordering::SeqCst);
    assert!(a.open().device_rotation().unwrap().overlap);
    a.clock.store(86_400_000, Ordering::SeqCst);
    assert!(!a.open().device_rotation().unwrap().overlap);
    super::revoke_then_apply_event(&a, &c, ac);
    super::revoke_then_apply_event(&a, &b, ab);
}

#[test]
fn a_later_old_route_check_moves_the_clock_for_every_contact() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let late = c.selected(&ac).request_deferred().unwrap();
    a.open().start_device_rotation(false).unwrap();
    rotate(&a, &b, &ab);
    rotate(&a, &c, &ac);
    let exchange = a.selected(&ab);
    exchange
        .run(|session| {
            a.clock.store(CLOCK_STEP, Ordering::SeqCst);
            session.check_previous(crate::journal::reading(crate::signer::local_time(
                &exchange,
            )?)?)
        })
        .unwrap();
    a.clock.store(CLOCK_STEP - 1, Ordering::SeqCst);
    assert!(!a.open().device_rotation().unwrap().overlap);
    assert!(a.selected(&ac).review(late).is_err());
    c.clock.store(CLOCK_STEP - 1, Ordering::SeqCst);
    check(&a, &c, &ac);
}
