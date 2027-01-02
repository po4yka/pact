// SPDX-License-Identifier: MPL-2.0

//! The optional biometric approval key of ADR-054 in the trial.

use super::Ordering;
use super::trust::Family;
use super::{
    Phone, TrialDecision, TrialError, TrialExchange, TrialIntent, TrialPairingChoice as Choice,
    draft, name, remote,
};
use crate::{
    TrialBiometricKey, TrialFactStatus, TrialFactSubject, TrialKeyNote, TrialPeerKey,
    TrialRemoteAction as Act, TrialResult, TrialReview, TrialStatus, error::Result,
};

/// Turns the biometric key of a phone on, replaces it or turns it off.
fn key(phone: &Phone, seed: Option<u8>) {
    *phone.hooks.biometric.lock().unwrap() = seed;
}

fn change(id: &[u8]) -> Choice {
    Choice::ChangeRelationship {
        relationship_id: id.to_vec(),
    }
}

/// Sends a claim of `a` to `b` and returns the review of `b` and its peer.
fn ask(a: &Phone, b: &Phone, id: &[u8]) -> (TrialExchange, TrialReview) {
    let packet = a.selected(id).request_payment(draft()).unwrap();
    b.selected(id).review(packet).unwrap();
    let peer = b.open();
    let review = peer.select(id.to_vec()).unwrap().review.unwrap();
    (peer, review)
}

fn result(a: &Phone, id: &[u8], reply: Vec<u8>) -> TrialResult {
    a.selected(id).accept(reply).unwrap()
}

/// The line about the key: whether the biometric key signed, and its status.
fn line(result: &TrialResult) -> Option<(bool, TrialFactStatus)> {
    result.facts.iter().find_map(|fact| match fact.subject {
        TrialFactSubject::Authorization { biometric } => Some((biometric, fact.status)),
        _ => None,
    })
}

fn stored(phone: &Phone, id: &[u8]) -> TrialPeerKey {
    let contact = phone.selected(id).contact().unwrap().unwrap();
    contact.biometric_key
}

fn approve(peer: &TrialExchange, review: TrialReview) -> Result<Vec<u8>> {
    peer.decide(review.operation_id, TrialDecision::Approve)
}

#[test]
fn an_approval_signs_with_the_key_that_the_pairing_stored() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    let id = a.link(&b).unwrap();
    assert_eq!(stored(&a, &id), TrialPeerKey::Reported);
    assert_eq!(stored(&b, &id), TrialPeerKey::None);

    let (peer, review) = ask(&a, &b, &id);
    assert_eq!(review.biometric_key, TrialBiometricKey::Ready);
    let reply = approve(&peer, review).unwrap();
    let shown = result(&a, &id, reply);
    assert_eq!(line(&shown), Some((true, TrialFactStatus::Stated)));
    assert_eq!(shown.headline, None);

    let (peer, review) = ask(&a, &b, &id);
    let reply = peer
        .decide(review.operation_id, TrialDecision::Decline)
        .unwrap();
    assert_eq!(line(&result(&a, &id, reply)), None);
}

#[test]
fn an_approval_without_the_key_needs_attention_until_the_contact_stops_it() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    let id = a.link(&b).unwrap();

    let (peer, review) = ask(&a, &b, &id);
    let reply = peer
        .approve_without_biometric_key(review.operation_id)
        .unwrap();
    let shown = result(&a, &id, reply);
    assert_eq!(line(&shown), Some((false, TrialFactStatus::NeedsAttention)));
    let headline = shown
        .headline
        .map(|at| shown.facts[usize::try_from(at).unwrap()].subject);
    assert_eq!(
        headline,
        Some(TrialFactSubject::Authorization { biometric: false })
    );

    a.selected(&id)
        .stop_expecting_biometric_key(id.clone())
        .unwrap();
    assert_eq!(stored(&a, &id), TrialPeerKey::NotExpected);
    let (peer, review) = ask(&a, &b, &id);
    let reply = peer
        .approve_without_biometric_key(review.operation_id)
        .unwrap();
    assert_eq!(line(&result(&a, &id, reply)), None);
}

#[test]
fn a_key_that_the_phone_replaced_or_lost_signs_nothing() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    let id = a.link(&b).unwrap();

    for (now, reason) in [
        (Some(41), TrialBiometricKey::Replaced),
        (None, TrialBiometricKey::Missing),
    ] {
        key(&b, now);
        let (peer, review) = ask(&a, &b, &id);
        assert_eq!(review.biometric_key, reason);
        assert_eq!(approve(&peer, review), Err(TrialError::Unavailable));
        let (peer, review) = {
            let peer = b.open();
            let review = peer.select(id.clone()).unwrap().review.unwrap();
            (peer, review)
        };
        let reply = peer
            .approve_without_biometric_key(review.operation_id)
            .unwrap();
        let shown = result(&a, &id, reply);
        assert_eq!(line(&shown), Some((false, TrialFactStatus::NeedsAttention)));
    }
}

#[test]
fn a_contact_without_a_key_sees_no_line_and_cannot_stop_anything() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let (peer, review) = ask(&a, &b, &id);
    assert_eq!(review.biometric_key, TrialBiometricKey::NotUsed);
    let reply = approve(&peer, review).unwrap();
    assert_eq!(line(&result(&a, &id, reply)), None);
    assert_eq!(
        a.selected(&id).stop_expecting_biometric_key(id.clone()),
        Err(TrialError::Rejected)
    );
}

#[test]
fn the_pairing_tells_what_changes_before_the_confirmation() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let note = |choice: Choice| {
        for phone in [&a, &b] {
            phone.open().close_pairing().unwrap();
        }
        let first = a
            .open()
            .start_pairing(name("Alice"), choice.clone())
            .unwrap();
        let second = b
            .open()
            .join_pairing(name("Boris"), choice, first.packet)
            .unwrap();
        a.open()
            .receive_pairing(second.packet)
            .unwrap()
            .biometric_note
    };

    key(&b, Some(40));
    assert_eq!(note(Choice::NewContact), Some(TrialKeyNote::Reported));
    for phone in [&a, &b] {
        phone.open().close_pairing().unwrap();
    }
    let id = a.link(&b).unwrap();

    assert_eq!(note(change(&id)), None);
    key(&b, Some(41));
    assert_eq!(note(change(&id)), Some(TrialKeyNote::New));
    key(&b, None);
    assert_eq!(note(change(&id)), Some(TrialKeyNote::Removed));
}

#[test]
fn a_new_meeting_sets_the_key_again() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    let id = a.link(&b).unwrap();
    a.selected(&id)
        .stop_expecting_biometric_key(id.clone())
        .unwrap();

    key(&b, Some(41));
    let next = a.link_as(&b, change(&id)).unwrap();
    assert_eq!(stored(&a, &next), TrialPeerKey::Reported);
    let (peer, review) = ask(&a, &b, &next);
    assert_eq!(review.biometric_key, TrialBiometricKey::Ready);
    let reply = approve(&peer, review).unwrap();
    assert_eq!(
        line(&result(&a, &next, reply)),
        Some((true, TrialFactStatus::Stated))
    );
}

#[test]
fn a_remote_pairing_registers_the_key_of_a_new_contact() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    let id = remote::contact(&a, &b);
    assert_eq!(stored(&a, &id), TrialPeerKey::Reported);
    assert_eq!(stored(&b, &id), TrialPeerKey::None);

    let packet = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    b.selected(&id).review(packet).unwrap();
    let peer = b.open();
    let review = peer.select(id.clone()).unwrap().review.unwrap();
    assert_eq!(review.biometric_key, TrialBiometricKey::Ready);
    let reply = approve(&peer, review).unwrap();
    assert_eq!(
        line(&result(&a, &id, reply)),
        Some((true, TrialFactStatus::Stated))
    );
}

#[test]
fn a_key_that_cannot_be_read_stops_no_review_and_no_decline() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    let id = a.link(&b).unwrap();
    b.hooks.biometric_fails.store(true, Ordering::SeqCst);

    let (peer, review) = ask(&a, &b, &id);
    assert_eq!(review.biometric_key, TrialBiometricKey::Unreadable);
    let reply = peer
        .decide(review.operation_id, TrialDecision::Decline)
        .unwrap();
    assert_eq!(line(&result(&a, &id, reply)), None);
}

#[test]
fn a_witness_can_vouch_when_a_phone_has_a_key() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ac = a.link(&c).unwrap();
    let bc = b.link(&c).unwrap();
    key(&b, Some(40));
    let (first, answer) = remote::begin(&a, &b);
    assert_eq!(
        c.step(Act::Preview, &first.reference).stage,
        "preview",
        "the witness finds both contacts by their cards"
    );
    let proof = c.step(Act::Endorse, &answer.reference);
    a.remote(Act::Delegate, &proof.packet, "", &ac).unwrap();
    b.remote(Act::Delegate, &proof.packet, "", &bc).unwrap();
}

#[test]
fn a_remote_pairing_rejects_the_key_of_another_contact() {
    let (a, x, m) = (Phone::new(1), Phone::new(2), Phone::new(3));
    a.link(&x).unwrap();
    key(&m, Some(2));
    let (first, answer) = remote::begin(&a, &m);
    let left = a.code(Act::Compare, &answer);
    let right = m.code(Act::Compare, &first);
    let ac = a.step(Act::Open, &right.packet);
    let mc = m.step(Act::Open, &left.packet);
    a.code(Act::Sign, &mc);
    let receipt = m.code(Act::Sign, &ac);
    assert!(a.remote(Act::Open, &receipt.packet, "", &[]).is_err());
}

#[test]
fn a_meeting_that_completes_a_remote_contact_tells_that_its_key_goes() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    key(&b, Some(40));
    remote::contact(&a, &b);
    key(&b, None);
    let first = a
        .open()
        .start_pairing(name("Alice"), Choice::NewContact)
        .unwrap();
    let second = b
        .open()
        .join_pairing(name("Boris"), Choice::NewContact, first.packet)
        .unwrap();
    let shown = a.open().receive_pairing(second.packet).unwrap();
    assert_eq!(shown.biometric_note, Some(TrialKeyNote::Removed));
}

/// The answer of `b` that signed with its biometric key and did not arrive yet. `a` still takes it.
fn late_approval(a: &Phone, b: &Phone, id: &[u8]) -> Vec<u8> {
    let (peer, review) = ask(a, b, id);
    assert_eq!(review.biometric_key, TrialBiometricKey::Ready);
    let reply = approve(&peer, review).unwrap();
    let contact = a.open().delivery_contact(reply.clone()).unwrap();
    assert_eq!(contact.as_deref(), Some(id));
    reply
}

const STATED: Option<(bool, TrialFactStatus)> = Some((true, TrialFactStatus::Stated));

/// After a restart `a` routes the late answer of a revoked device to no contact and cannot select that contact again. Each call has its own exchange, because an error closes it.
fn assert_refused(a: &Phone, id: &[u8], reply: Vec<u8>) {
    assert_eq!(a.open().delivery_contact(reply).unwrap(), None);
    let selected = a.open().select(id.to_vec()).map(|_| ());
    assert_eq!(selected.unwrap_err(), TrialError::Stale);
    let history = a.open().history().unwrap();
    assert!(
        history
            .iter()
            .all(|row| row.relationship_id != id || row.status != TrialStatus::Approved)
    );
}

#[test]
fn a_revocation_ends_the_biometric_key_also_for_an_answer_that_arrives_later() {
    for self_revoked in [false, true] {
        let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
        key(&b, Some(40));
        key(&c, Some(41));
        let ab = a.link(&b).unwrap();
        let ac = a.link(&c).unwrap();
        let of_b = late_approval(&a, &b, &ab);
        let of_c = late_approval(&a, &c, &ac);

        if self_revoked {
            let event = b.open().self_revocation(b.native()).unwrap();
            a.apply_revocation(event).unwrap();
        } else {
            a.open().revoke(ab.clone()).unwrap();
        }

        assert_refused(&a, &ab, of_b);
        assert_eq!(line(&result(&a, &ac, of_c)), STATED);
    }
}

#[test]
fn a_revocation_by_the_primary_device_ends_the_biometric_key() {
    let f = Family::with_biometric_key(Some(40));
    let reply = late_approval(&f.observer, &f.secondary, &f.peer);
    let event = f.change("revoked");
    f.observer.open().apply_trust(event).unwrap();
    assert_refused(&f.observer, &f.peer, reply);
}

#[test]
fn a_forwarded_revocation_ends_the_biometric_key() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    key(&c, Some(40));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let bc = b.link(&c).unwrap();
    for (phone, id) in [(&a, &ab), (&a, &ac), (&b, &ab), (&b, &bc)] {
        phone.open().set_circle_member(id.clone(), true).unwrap();
    }
    let reply = late_approval(&a, &c, &ac);

    let event = c.open().self_revocation(c.native()).unwrap();
    b.apply_revocation(event).unwrap();
    let packet = b.open().trust_update(ab.clone(), bc, b.native()).unwrap();
    a.open().apply_trust_update(ab, ac.clone(), packet).unwrap();
    assert_refused(&a, &ac, reply);
}

#[test]
fn a_new_pairing_after_a_revocation_stores_the_new_biometric_key() {
    let (a, b, next) = (Phone::new(1), Phone::new(2), Phone::new(3));
    key(&b, Some(40));
    let id = a.link(&b).unwrap();
    let event = b.open().self_revocation(b.native()).unwrap();
    a.apply_revocation(event).unwrap();

    key(&next, Some(42));
    let again = a.link(&next).unwrap();
    assert_eq!(stored(&a, &again), TrialPeerKey::Reported);
    let reply = late_approval(&a, &next, &again);
    assert_eq!(line(&result(&a, &again, reply)), STATED);
    assert!(
        a.open().select(id).is_err(),
        "the old contact stays blocked"
    );
}
