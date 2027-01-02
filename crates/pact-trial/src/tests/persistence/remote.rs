// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialIntent, draft};
use crate::{
    TrialContactLink, TrialFactSubject, TrialRemoteAction as Act, TrialRemoteView as View,
    deferred::CLOCK_STEP, error::Result,
};

impl Phone {
    pub(super) fn remote(
        &self,
        action: Act,
        input: &[u8],
        text: &str,
        witness: &[u8],
    ) -> Result<View> {
        self.open().remote_pair(
            action,
            input.to_vec(),
            text.to_string(),
            witness.to_vec(),
            self.native(),
        )
    }
    pub(super) fn step(&self, action: Act, bytes: &[u8]) -> View {
        self.remote(action, bytes, &format!("Phone {}", self.key), &[])
            .unwrap()
    }
    pub(super) fn code(&self, action: Act, other: &View) -> View {
        self.remote(action, other.code.as_bytes(), "Signal", &[])
            .unwrap()
    }
}

fn remotes(phone: &Phone) -> Vec<Vec<u8>> {
    let contacts = phone.open().contacts().unwrap().into_iter();
    contacts
        .filter(|c| c.remote.is_some())
        .map(|c| c.relationship_id)
        .collect()
}

pub(super) fn begin(a: &Phone, b: &Phone) -> (View, View) {
    let before = remotes(a);
    let offer = a.step(Act::Create, &[]);
    assert_eq!(a.step(Act::Resume, &[]).packet, offer.packet);
    let answer = b.step(Act::Open, &offer.packet);
    let first = a.step(Act::Open, &answer.packet);
    assert_eq!(first.stage, "first");
    assert_ne!(first.code, answer.code);
    assert_eq!(first.reference, answer.reference);
    assert_eq!(remotes(a), before);
    (first, answer)
}

/// `later` moves the clock of `b` before it accepts.
fn finish(a: &Phone, b: &Phone, left: &View, right: &View, later: u64) -> Vec<u8> {
    let before = remotes(a);
    let ac = a.step(Act::Open, &right.packet);
    let bc = b.step(Act::Open, &left.packet);
    assert_eq!(ac.stage, bc.stage);
    let ar = a.code(Act::Sign, &bc);
    let br = b.code(Act::Sign, &ac);
    assert_eq!(ar.stage, "receipt");
    assert_eq!(ar.code, ac.code);
    assert_eq!(a.step(Act::Resume, &[]).packet, ar.packet);
    assert!(a.remote(Act::Open, &ar.packet, "", &[]).is_err());
    let mut bad = br.packet.clone();
    *bad.last_mut().unwrap() ^= 1;
    assert!(a.remote(Act::Open, &bad, "", &[]).is_err());
    assert_eq!(a.step(Act::Open, &br.packet).stage, "saved");
    assert_eq!(a.step(Act::Open, &br.packet).stage, "saved");
    b.clock.fetch_add(later, Ordering::SeqCst);
    assert_eq!(b.step(Act::Open, &ar.packet).stage, "saved");
    a.step(Act::Close, &[]);
    let mut new = remotes(a).into_iter().filter(|id| !before.contains(id));
    let saved = new.next().unwrap();
    assert!(new.next().is_none());
    saved
}

/// Adds a remote contact on both phones.
pub(super) fn contact(a: &Phone, b: &Phone) -> Vec<u8> {
    contact_later(a, b, 0)
}

/// Adds a remote contact that `b` accepts `later` milliseconds after `a`.
pub(super) fn contact_later(a: &Phone, b: &Phone, later: u64) -> Vec<u8> {
    let (first, answer) = begin(a, b);
    let left = a.code(Act::Compare, &answer);
    let right = b.code(Act::Compare, &first);
    finish(a, b, &left, &right, later)
}

#[test]
fn restart_each_step_and_restrict_pins_before_signing() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let (first, answer) = begin(&a, &b);
    let tasks = a.open().recovery_tasks().unwrap();
    assert_eq!(tasks.len(), 1);
    assert_eq!(tasks[0].kind, crate::TrialRecoveryKind::RemotePairing);
    assert_eq!(tasks[0].relationship_id, Vec::<u8>::new());
    assert!(
        a.remote(Act::Compare, first.code.as_bytes(), "Signal", &[])
            .is_err()
    );
    assert!(a.remote(Act::Sign, &[], "Signal", &[]).is_err());
    let left = a.code(Act::Compare, &answer);
    let right = b.code(Act::Compare, &first);
    assert_eq!(first.code, left.code);
    assert!(a.remote(Act::Open, &left.packet, "", &[]).is_err());
    let id = finish(&a, &b, &left, &right, 0);
    assert!(a.open().recovery_tasks().unwrap().is_empty());
    assert_eq!(
        a.open().contacts().unwrap()[0]
            .remote
            .as_ref()
            .map(|r| r.method.as_str()),
        Some("Signal")
    );
    assert!(a.selected(&id).request_payment(draft()).is_err());
    assert!(a.open().device_proof(id.clone(), a.native()).is_err());
    let packet = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let peer = b.selected(&id);
    let review = peer.review(packet).unwrap();
    assert_eq!(review.requester_trust, crate::TrialTrustState::Remote);
    let reply = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    let result = a.selected(&id).accept(reply).unwrap();
    assert!(result.facts.iter().any(|fact| fact.subject
        == TrialFactSubject::ContactLink {
            link: TrialContactLink::NotVerified
        }));
    assert_eq!(result.decision, Some(TrialDecision::Approve));
}

#[test]
fn a_remote_exchange_preserves_the_circle_but_cannot_join_it() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let member = a.link(&c).unwrap();
    a.open().set_circle_member(member.clone(), true).unwrap();
    let (first, answer) = begin(&a, &b);
    let left = a.code(Act::Compare, &answer);
    let right = b.code(Act::Compare, &first);
    let id = finish(&a, &b, &left, &right, 0);
    assert!(a.open().set_circle_member(id, true).is_err());
    let members = a.open().circle_members().unwrap();
    assert_eq!(members.len(), 1);
    assert_eq!(members[0].id, member);
    assert!(members[0].member);
    let upgraded = a.link(&b).unwrap();
    a.open().set_circle_member(upgraded, true).unwrap();
    assert_eq!(a.open().circle_members().unwrap().len(), 2);
}

#[test]
fn both_checks_need_the_same_declared_channel_and_a_fresh_code() {
    for method in ["Telegram", "iMessage"] {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let (first, answer) = begin(&a, &b);
        let compare = |p: &Phone, view: &View| {
            p.remote(Act::Compare, view.code.as_bytes(), method, &[])
                .unwrap()
        };
        let left = compare(&a, &answer);
        let right = compare(&b, &first);
        let ac = a.step(Act::Open, &right.packet);
        let bc = b.step(Act::Open, &left.packet);
        assert!(
            a.remote(Act::Sign, answer.code.as_bytes(), method, &[])
                .is_err()
        );
        assert!(
            a.remote(Act::Sign, bc.code.as_bytes(), "Signal", &[])
                .is_err()
        );
        let sign = |p: &Phone, view: &View| {
            p.remote(Act::Sign, view.code.as_bytes(), method, &[])
                .unwrap()
        };
        let ar = sign(&a, &bc);
        let br = sign(&b, &ac);
        assert_eq!(a.open().contacts().unwrap().len(), 0);
        assert_eq!(a.step(Act::Open, &br.packet).stage, "saved");
        assert_eq!(b.step(Act::Open, &ar.packet).stage, "saved");
        assert_eq!(
            a.open().contacts().unwrap()[0]
                .remote
                .as_ref()
                .unwrap()
                .method,
            method
        );
    }
}

#[test]
fn one_mutual_witness_must_know_both_and_sign_this_exact_invitation() {
    let (a, b, c, d) = (Phone::new(1), Phone::new(2), Phone::new(3), Phone::new(4));
    let ac = a.link(&c).unwrap();
    let bc = b.link(&c).unwrap();
    let ad = a.link(&d).unwrap();
    let (first, answer) = begin(&a, &b);
    assert!(d.remote(Act::Preview, &first.reference, "", &[]).is_err());
    assert_eq!(c.step(Act::Preview, &first.reference).stage, "preview");
    let proof = c.step(Act::Endorse, &answer.reference);
    assert!(a.remote(Act::Delegate, &proof.packet, "", &ad).is_err());
    let left = a.remote(Act::Delegate, &proof.packet, "", &ac).unwrap();
    let right = b.remote(Act::Delegate, &proof.packet, "", &bc).unwrap();
    let id = finish(&a, &b, &left, &right, 0);
    assert!(a.selected(&id).request_payment(draft()).is_err());
}

#[test]
fn revoked_witness_cannot_complete_a_pending_introduction() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ac = a.link(&c).unwrap();
    let bc = b.link(&c).unwrap();
    let (first, _) = begin(&a, &b);
    let proof = c.step(Act::Endorse, &first.reference);
    a.remote(Act::Delegate, &proof.packet, "", &ac).unwrap();
    let right = b.remote(Act::Delegate, &proof.packet, "", &bc).unwrap();
    a.open().revoke(ac).unwrap();
    assert_eq!(a.step(Act::Resume, &[]).stage, "");
    assert!(a.remote(Act::Open, &right.packet, "Phone 1", &[]).is_err());
    assert_eq!(a.step(Act::Create, &[]).stage, "offer");
    assert_eq!(a.open().contacts().unwrap().len(), 0);
}

#[test]
fn reject_wrong_reply_expiry_cancellation_and_duplicate_offers() {
    let (a, b, c, d) = (Phone::new(1), Phone::new(2), Phone::new(3), Phone::new(4));
    let offer = a.step(Act::Create, &[]);
    let other = c.step(Act::Create, &[]);
    let wrong = d.step(Act::Open, &other.packet);
    assert!(a.remote(Act::Open, &wrong.packet, "", &[]).is_err());
    assert_eq!(a.step(Act::Resume, &[]).packet, offer.packet);
    let answer = b.step(Act::Open, &offer.packet);
    b.step(Act::Close, &[]);
    assert!(b.remote(Act::Open, &offer.packet, "Pact", &[]).is_err());
    a.clock.store(86_400_000, Ordering::SeqCst);
    assert_eq!(a.step(Act::Open, &answer.packet).stage, "expired");
    assert_eq!(a.open().contacts().unwrap().len(), 0);
    assert!(a.remote(Act::Open, &vec![1; 32769], "Pact", &[]).is_err());
}

#[test]
fn meeting_in_person_retires_an_incomplete_exchange_only_for_that_peer() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let (first, _) = begin(&a, &b);
    a.link(&c).unwrap();
    assert_eq!(a.step(Act::Resume, &[]).code, first.code);
    a.link(&b).unwrap();
    for phone in [&a, &b] {
        assert_eq!(phone.step(Act::Resume, &[]).stage, "");
        assert_eq!(phone.step(Act::Create, &[]).stage, "offer");
    }
}

#[test]
fn in_person_upgrade_rotates_only_a_matching_active_remote_route() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let old = contact(&a, &b);
    a.open()
        .set_contact_alias(old.clone(), Some("Work".into()))
        .unwrap();
    let outgoing = a.selected(&old);
    outgoing.request(TrialIntent::ContactCheck).unwrap();
    let new = a.link(&b).unwrap();
    assert_ne!(old, new);
    assert_eq!(
        a.open().contacts().unwrap()[0].local_alias.as_deref(),
        Some("Work")
    );
    assert!(a.open().select(old).is_err());
    assert!(a.open().contacts().unwrap()[0].remote.is_none());
    let history = a.open().history().unwrap();
    assert_eq!(history.len(), 1);
    assert_eq!(history[0].status, crate::TrialStatus::Cancelled);
    assert_eq!(history[0].remote.as_ref().unwrap().method, "Signal");
    a.open().export_archive(true).unwrap();
    let request = a.selected(&new).request_payment(draft()).unwrap();
    b.selected(&new).review(request).unwrap();
}

fn plan_exchange(a: &Phone, b: &Phone) -> (View, View) {
    let offer = a.step(Act::Create, &[]);
    assert_eq!(a.open().remote_stage().unwrap(), "plan");
    assert!(a.remote(Act::Plan, b"Signal", "Signal", &[]).is_err());
    assert!(a.remote(Act::Plan, b"unknown", "Telegram", &[]).is_err());
    let planned = a.remote(Act::Plan, b"Signal", "Telegram", &[]).unwrap();
    assert_eq!(offer.packet, planned.packet);
    assert_eq!(a.open().remote_stage().unwrap(), "offer");
    let original = b.step(Act::Open, &planned.packet);
    let answer = b.remote(Act::Plan, b"Signal", "Telegram", &[]).unwrap();
    assert_eq!(original.packet, answer.packet);
    assert_eq!(b.step(Act::Resume, &[]).stage, "reply");
    let first = a.step(Act::Open, &answer.packet);
    assert_eq!(first.delivery, "Telegram");
    assert_eq!(first.verification, "Signal");
    assert!(
        b.remote(Act::Compare, first.code.as_bytes(), "Signal", &[])
            .is_err()
    );
    let ready = b.step(Act::ReplySent, &[]);
    assert_eq!(ready.stage, "first");
    assert_eq!(ready.packet, answer.packet);
    assert_eq!(b.open().remote_stage().unwrap(), "first");
    assert!(
        b.remote(Act::Compare, first.code.as_bytes(), "iMessage", &[])
            .is_err()
    );
    (first, ready)
}

#[test]
fn route_is_local_and_reply_requires_an_explicit_transition() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let (first, ready) = plan_exchange(&a, &b);
    let left = a.code(Act::Compare, &ready);
    let right = b.code(Act::Compare, &first);
    assert!(a.remote(Act::Plan, b"Signal", "Other", &[]).is_err());
    assert_eq!(b.step(Act::Resume, &[]).delivery, "Telegram");
    finish(&a, &b, &left, &right, 0);
    assert_eq!(a.open().remote_stage().unwrap(), "");
    assert_eq!(b.open().remote_stage().unwrap(), "saved");
}

#[test]
fn planned_witness_uses_only_local_eligible_relationships() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ac = a.link(&c).unwrap();
    b.link(&c).unwrap();
    let (first, answer) = begin(&a, &b);
    let view = a.remote(Act::Plan, b"Witness", "Signal", &[]).unwrap();
    assert_eq!(view.witnesses, vec![ac.clone()]);
    assert!(
        a.remote(Act::Compare, answer.code.as_bytes(), "Signal", &[])
            .is_err()
    );
    let proof = c.step(Act::Endorse, &first.reference);
    let next = a.remote(Act::Delegate, &proof.packet, "", &ac).unwrap();
    assert_eq!(next.stage, "introduction");
    assert_eq!(next.code, "");
}

#[test]
fn recovery_does_not_revive_an_expired_or_rolled_back_invitation() {
    for observed in [86_400_000, 10_000 + CLOCK_STEP] {
        let a = Phone::new(1);
        a.step(Act::Create, &[]);
        a.clock.store(observed, Ordering::SeqCst);
        assert_eq!(
            a.open().recovery_tasks().unwrap().len(),
            usize::from(observed < 86_400_000)
        );
        a.clock.store(10_000, Ordering::SeqCst);
        assert!(a.open().recovery_tasks().unwrap().is_empty());
        assert_eq!(a.step(Act::Resume, &[]).stage, "");
        assert_eq!(a.step(Act::Create, &[]).stage, "offer");
    }
}
