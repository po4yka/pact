// SPDX-License-Identifier: MPL-2.0

mod actions;
mod aliases;
mod biometric;
mod circle;
mod compatibility;
mod deferred;
mod delivery;
mod devices;
mod emergency;
mod introduction;
mod meeting;
mod notifications;
mod recovery;
mod relay;
mod remote;
mod removal;
mod request_types;
mod rotation;
mod snapshot;
mod tasks;
mod transfer;
mod trust;
mod wait;

use super::{
    Arc, AtomicBool, AtomicU64, Clock, FakeNative, Hooks, Mutex, Ordering, Result, Side, SignLog,
    TrialDecision, TrialError, TrialExchange, TrialIntent, TrialPairingChoice, TrialStep, direct,
    meet, name, native,
};
use crate::{TrialManagement, TrialPayment, TrialStatus, TrialStore, trial_payment_preview};
use p256::ecdsa::{Signature, signature::Signer};
use std::sync::Barrier;

enum AfterCommit {
    ReadFailure,
    ClockFailure(Arc<Hooks>),
    Pause(Arc<Barrier>),
    Advance(Clock, u64),
}

#[derive(Clone, Default)]
pub(super) struct Store {
    bytes: Arc<Mutex<Vec<u8>>>,
    fail: Arc<AtomicBool>,
    boot: Clock,
    loads: Clock,
    commits: Clock,
    after_commit: Arc<Mutex<Option<AfterCommit>>>,
    on_readback: Arc<Mutex<Option<AfterCommit>>>,
}

impl TrialStore for Store {
    fn load(&self) -> Result<Vec<u8>> {
        self.loads.fetch_add(1, Ordering::SeqCst);
        match self.on_readback.lock().unwrap().take() {
            Some(AfterCommit::ReadFailure) => return Err(TrialError::Unavailable),
            Some(AfterCommit::ClockFailure(hooks)) => {
                hooks.fail_clock.store(true, Ordering::SeqCst);
            }
            Some(AfterCommit::Pause(barrier)) => {
                barrier.wait();
                barrier.wait();
            }
            Some(AfterCommit::Advance(clock, millis)) => clock.store(millis, Ordering::SeqCst),
            None => {}
        }
        Ok(self.bytes.lock().unwrap().clone())
    }
    fn commit(&self, expected: Vec<u8>, next: Vec<u8>) -> Result<()> {
        let mut state = self.bytes.lock().unwrap();
        if *state != expected || self.fail.load(Ordering::SeqCst) {
            return Err(TrialError::Unavailable);
        }
        *state = next;
        self.commits.fetch_add(1, Ordering::SeqCst);
        *self.on_readback.lock().unwrap() = self.after_commit.lock().unwrap().take();
        Ok(())
    }
    fn boot_id(&self) -> Result<String> {
        Ok(self.boot.load(Ordering::SeqCst).to_string())
    }
}

impl TrialManagement for FakeNative {
    fn sign_management_classic(&self, message: Vec<u8>, _step: TrialStep) -> Result<Vec<u8>> {
        let signature: Signature = self.management.sign(&message);
        Ok(signature.to_der().as_bytes().to_vec())
    }
    fn sign_management_quantum(&self, message: Vec<u8>, _step: TrialStep) -> Result<Vec<u8>> {
        Ok(self
            .management_pq
            .expanded_key()
            .sign_deterministic(&message, &[])
            .unwrap()
            .encode()
            .to_vec())
    }
}

struct Phone {
    store: Store,
    clock: Clock,
    hooks: Arc<Hooks>,
    key: u8,
}

impl Phone {
    fn new(key: u8) -> Self {
        Self {
            store: Store::default(),
            clock: Arc::new(AtomicU64::default()),
            hooks: Arc::default(),
            key,
        }
    }

    fn native(&self) -> Box<FakeNative> {
        native(self.key, &self.clock, &SignLog::default(), &self.hooks)
    }

    fn open(&self) -> TrialExchange {
        TrialExchange::persistent(self.native(), 2, Box::new(self.store.clone())).unwrap()
    }

    fn apply_revocation(&self, event: Vec<u8>) -> Result<()> {
        let exchange = self.open();
        let target = exchange.preview_revocation(event.clone())?;
        exchange.apply_revocation(event, target)
    }

    /// Pairs two phones that do not know each other.
    fn link(&self, peer: &Self) -> Result<Vec<u8>> {
        self.link_as(peer, TrialPairingChoice::NewContact)
    }

    /// Pairs two phones that made the same choice.
    fn link_as(&self, peer: &Self, choice: TrialPairingChoice) -> Result<Vec<u8>> {
        let (a, b) = (self.open(), peer.open());
        for exchange in [&a, &b] {
            exchange.close_pairing()?;
        }
        let own = || -> Box<dyn TrialManagement> { self.native() };
        let other = || -> Box<dyn TrialManagement> { peer.native() };
        let mut first = Side::new(&a, &own, name("Alice"));
        let mut second = Side::new(&b, &other, name("Boris"));
        first.choice = choice.clone();
        second.choice = choice;
        let id = meet(&first, &second, direct)?;
        a.close_pairing()?;
        a.lock();
        b.lock();
        Ok(id)
    }

    fn selected(&self, id: &[u8]) -> TrialExchange {
        let e = self.open();
        e.select(id.to_vec()).unwrap();
        e
    }
}

fn draft() -> TrialPayment {
    TrialPayment {
        amount: "500.10".into(),
        currency: "GEL".into(),
        beneficiary: "Anna".into(),
        account: "GE123".into(),
        purpose: "Order 17".into(),
    }
}

#[test]
fn the_identity_and_peer_fingerprint_survive_revocation() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let e = a.open();
    assert!(!e.has_identity().unwrap());
    e.create_identity(name("Alice"));
    assert!(e.has_identity().unwrap());
    e.lock();
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    let peer = e.contact().unwrap().unwrap();
    e.request_payment(draft()).unwrap();
    e.revoke(id).unwrap();
    let reopened = a.open();
    assert!(reopened.has_identity().unwrap());
    assert_eq!(reopened.contacts().unwrap().len(), 0);
    let history = reopened.history().unwrap();
    assert_eq!(history.len(), 2);
    assert_eq!(history[0].device_id, peer.device_id);
    assert_eq!(history[1].device_id, peer.device_id);
}

fn check_approved_payments(phones: [&Phone; 2]) {
    for phone in phones {
        let row = phone.open().history().unwrap().pop().unwrap();
        assert_eq!(row.status, TrialStatus::Approved);
        assert_eq!(row.payment, Some(trial_payment_preview(draft()).unwrap()));
    }
}

#[test]
fn both_devices_restart_between_every_step_of_a_payment() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let contact = a.open().contacts().unwrap().pop().unwrap();
    assert_eq!(contact.relationship_id, id);
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    assert_eq!(
        a.open().select(id.clone()).unwrap().outgoing,
        Some(packet.clone())
    );
    let old = b.selected(&id).review(packet.clone()).unwrap();
    let e = b.open();
    let resumed = e.select(id.clone()).unwrap();
    let review = resumed.review.unwrap();
    assert_eq!(review.requester_fingerprint, resumed.contact.device_id);
    assert_eq!(review.requester_device, resumed.contact.device_name);
    assert_eq!(review.requester_fingerprint, old.requester_fingerprint);
    assert_ne!(old.operation_id, review.operation_id);
    assert_eq!(review.terms, old.terms);
    let reply = e
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    assert_eq!(
        b.open().select(id.clone()).unwrap().reply,
        Some(reply.clone())
    );
    assert_eq!(
        a.selected(&id).accept(reply.clone()).unwrap().decision,
        Some(TrialDecision::Approve)
    );
    assert!(a.selected(&id).accept(reply).is_err());
    check_approved_payments([&a, &b]);
    b.open().clear_history().unwrap();
    assert!(b.open().history().unwrap().is_empty());
    assert!(b.selected(&id).review(packet).is_err());
    a.clock.store(pact_trust::TERMS_MILLIS, Ordering::SeqCst);
    let row = a.open().history().unwrap().pop().unwrap();
    assert!(row.is_payment && row.payment.is_none());
}

#[test]
fn independent_contacts_keep_pending_and_cancelled_requests_separate() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let e = a.selected(&ab);
    let packet = e.request(TrialIntent::ContactCheck).unwrap();
    e.select(ac.clone()).unwrap();
    let second = e.request_payment(draft()).unwrap();
    assert_eq!(a.open().contacts().unwrap().len(), 2);
    let receiver = b.selected(&ab);
    let review = receiver.review(packet).unwrap();
    let answer = receiver
        .decide(review.operation_id, TrialDecision::Decline)
        .unwrap();
    a.selected(&ab).cancel_pending().unwrap();
    assert!(a.selected(&ab).accept(answer).is_err());
    assert_eq!(a.open().select(ac).unwrap().outgoing, Some(second));
    assert!(
        a.open()
            .history()
            .unwrap()
            .iter()
            .any(|r| r.status == TrialStatus::Cancelled)
    );
}

#[test]
fn reboots_and_expiry_end_open_operations_but_keep_pins() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    b.selected(&id).review(packet).unwrap();
    a.clock.store(300_000, Ordering::SeqCst);
    b.store.boot.store(1, Ordering::SeqCst);
    for phone in [a, b] {
        let state = phone.open().select(id.clone()).unwrap();
        assert!(state.review.is_none() && state.outgoing.is_none());
        assert_eq!(
            phone.open().history().unwrap().pop().unwrap().status,
            TrialStatus::Expired
        );
    }
}

#[test]
fn no_output_after_failed_commit_and_no_overwrite_by_a_stale_session() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let stale = a.selected(&id);
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(a.selected(&id).request_payment(draft()).is_err());
    a.store.fail.store(false, Ordering::SeqCst);
    assert!(a.open().history().unwrap().is_empty());
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    let e = b.selected(&id);
    let review = e.review(packet).unwrap();
    b.store.fail.store(true, Ordering::SeqCst);
    assert!(
        e.decide(review.operation_id, TrialDecision::Approve)
            .is_err()
    );
    b.store.fail.store(false, Ordering::SeqCst);
    assert!(b.open().select(id.clone()).unwrap().review.is_some());
    a.open().revoke(id.clone()).unwrap();
    assert!(stale.request_payment(draft()).is_err());
    assert!(a.open().select(id).is_err());
    assert!(a.link(&b).is_err());
}

#[test]
fn offline_revocation_requires_both_management_signatures_and_follows_the_device() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let event = a.open().self_revocation(a.native()).unwrap();
    assert!(a.open().self_revocation(b.native()).is_err());
    assert!(a.apply_revocation(event.clone()).is_err());
    let mut changed = event.clone();
    *changed.last_mut().unwrap() ^= 1;
    assert!(b.apply_revocation(changed).is_err());
    let mut changed = event.clone();
    let pos = changed.len().checked_sub(4632).unwrap();
    *changed.get_mut(pos).unwrap() ^= 1;
    assert!(b.apply_revocation(changed).is_err());
    for (phone, id) in [(b, ab), (c, ac)] {
        phone.selected(&id).request_payment(draft()).unwrap();
        phone.apply_revocation(event.clone()).unwrap();
        phone.apply_revocation(event.clone()).unwrap();
        assert_eq!(phone.open().contacts().unwrap().len(), 0);
        assert!(phone.open().select(id).is_err());
        assert!(
            phone
                .open()
                .history()
                .unwrap()
                .iter()
                .all(|r| r.status == TrialStatus::Revoked)
        );
    }
}

#[test]
fn wrong_identity_and_invalid_snapshot_fail_closed() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    a.link(&b).unwrap();
    assert!(TrialExchange::persistent(b.native(), 2, Box::new(a.store.clone())).is_err());
    let original = a.store.load().unwrap();
    for bytes in [
        vec![0xff],
        original.get(..100).unwrap().to_vec(),
        [original, vec![0]].concat(),
    ] {
        *a.store.bytes.lock().unwrap() = bytes;
        assert!(TrialExchange::persistent(a.native(), 2, Box::new(a.store.clone())).is_err());
    }
}

#[test]
fn delayed_answer_does_not_consume_a_different_payment() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let request = a.selected(&id).request_payment(draft()).unwrap();
    let e = b.selected(&id);
    let review = e.review(request).unwrap();
    let delayed = e
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    a.selected(&id).cancel_pending().unwrap();
    let second = a.selected(&id).request_payment(draft()).unwrap();
    let review = e.review(second.clone()).unwrap();
    let answer = e
        .decide(review.operation_id, TrialDecision::Decline)
        .unwrap();
    assert_eq!(a.selected(&id).accept(delayed).unwrap().decision, None);
    assert_eq!(a.open().select(id.clone()).unwrap().outgoing, Some(second));
    assert_eq!(
        a.selected(&id).accept(answer).unwrap().decision,
        Some(TrialDecision::Decline)
    );
}

#[test]
fn the_last_observation_survives_restart_and_expiry_during_commit_blocks_delivery() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    a.clock.store(240_000, Ordering::SeqCst);
    assert_eq!(
        a.open().select(id.clone()).unwrap().outgoing,
        Some(packet.clone())
    );
    a.clock.store(120_000, Ordering::SeqCst);
    assert!(a.open().select(id.clone()).unwrap().outgoing.is_none());
    let e = b.selected(&id);
    let review = e.review(packet).unwrap();
    *b.store.after_commit.lock().unwrap() = Some(AfterCommit::Advance(b.clock.clone(), 300_000));
    assert_eq!(
        e.decide(review.operation_id, TrialDecision::Approve),
        Err(TrialError::OutcomeUnknown)
    );
    b.clock.store(0, Ordering::SeqCst);
    assert!(b.open().select(id).unwrap().reply.is_none());
}

#[test]
fn failed_readback_clock_or_lock_after_commit_never_reports_an_unsigned_decision() {
    let hooks = Arc::new(Hooks::default());
    let barrier = Arc::new(Barrier::new(2));
    for failure in [
        AfterCommit::ReadFailure,
        AfterCommit::Pause(barrier.clone()),
        AfterCommit::ClockFailure(hooks.clone()),
    ] {
        let (a, b) = (Phone::new(1), Phone::new(2));
        let id = a.link(&b).unwrap();
        let packet = a.selected(&id).request_payment(draft()).unwrap();
        let mut native = b.native();
        native.hooks = hooks.clone();
        let e = TrialExchange::persistent(native, 2, Box::new(b.store.clone())).unwrap();
        e.select(id.clone()).unwrap();
        let review = e.review(packet).unwrap();
        let lock = matches!(failure, AfterCommit::Pause(_));
        *b.store.after_commit.lock().unwrap() = Some(failure);
        let decision = std::thread::scope(|scope| {
            if lock {
                scope.spawn(|| {
                    barrier.wait();
                    e.lock();
                    barrier.wait();
                });
            }
            e.decide(review.operation_id, TrialDecision::Approve)
        });
        assert_eq!(decision, Err(TrialError::OutcomeUnknown));
        assert!(e.contact().unwrap().is_none());
        assert!(b.open().select(id).unwrap().reply.is_some());
    }
}

#[test]
fn a_full_journal_keeps_capacity_for_revocation() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    e.request(TrialIntent::ContactCheck).unwrap();
    e.cancel_pending().unwrap();
    e.run(|s| {
        let row = s.journal.rows.last().unwrap().clone();
        s.journal.rows.resize(4095, row);
        Ok(())
    })
    .unwrap();
    assert!(e.request(TrialIntent::ContactCheck).is_err());
    let event = b.open().self_revocation(b.native()).unwrap();
    a.apply_revocation(event).unwrap();
    assert!(a.open().select(id).is_err());
    assert_eq!(a.open().history().unwrap().len(), 4096);
}

fn fill_to_revocation_reserve(e: &TrialExchange) {
    e.request_payment(draft()).unwrap();
    e.cancel_pending().unwrap();
    e.run(|s| {
        let journal = &mut s.journal;
        let mut row = journal.rows.pop().unwrap();
        let payment = row.payment.as_mut().unwrap();
        payment.beneficiary = "a".repeat(4096);
        payment.purpose = "b".repeat(256);
        journal.rows.resize(900, row);
        let device_clock = if journal.device_keys.is_empty() {
            0usize
        } else {
            8
        };
        let reserve = journal.pins.iter().fold(
            device_clock.saturating_add(journal.trust_reserve()),
            |total, pin| {
                total
                    .saturating_add(8192 + 256)
                    .saturating_add(pin.rotation.closure_reserve())
            },
        );
        let target = crate::journal::LIMIT.saturating_sub(reserve);
        let mut remaining = target.checked_sub(journal.encode()?.len()).unwrap();
        for row in &mut journal.rows {
            let extra = remaining.min(4096 - 256);
            row.payment
                .as_mut()
                .unwrap()
                .purpose
                .push_str(&"b".repeat(extra));
            remaining = remaining.saturating_sub(extra);
        }
        assert_eq!(journal.encode()?.len(), target);
        let last = journal.rows.last_mut().unwrap();
        last.payment.as_mut().unwrap().purpose.push('b');
        assert!(matches!(journal.encode(), Err(TrialError::Unavailable)));
        let last = journal.rows.last_mut().unwrap();
        assert_eq!(last.payment.as_mut().unwrap().purpose.pop(), Some('b'));
        Ok(())
    })
    .unwrap();
}

fn revoke_then_apply_event(a: &Phone, b: &Phone, id: Vec<u8>) {
    a.open().revoke(id.clone()).unwrap();
    let event = b.open().self_revocation(b.native()).unwrap();
    a.apply_revocation(event).unwrap();
    assert!(a.open().select(id).is_err());
}

#[test]
fn a_local_revocation_can_use_the_last_reserved_bytes_before_a_signed_event() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    fill_to_revocation_reserve(&e);
    revoke_then_apply_event(&a, &b, id);
}

#[test]
fn a_retired_key_clock_cannot_consume_the_revocation_reserve() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let offer = a.open().start_rotation(id.clone(), a.native()).unwrap();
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
    fill_to_revocation_reserve(&a.selected(&id));
    a.clock.store(65_536, Ordering::SeqCst);
    revoke_then_apply_event(&a, &b, id);
}

#[test]
fn an_introduction_clock_cannot_consume_the_revocation_reserve() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let link = a.link(&c).unwrap();
    let proof = c.open().device_proof(link.clone(), c.native()).unwrap();
    let event = a
        .open()
        .admit_device(link.clone(), proof, a.native())
        .unwrap();
    c.open().accept_device(event).unwrap();
    a.open()
        .introduce_contact(link, id.clone(), a.native())
        .unwrap();
    fill_to_revocation_reserve(&a.selected(&id));
    a.clock.store(65_536, Ordering::SeqCst);
    revoke_then_apply_event(&a, &b, id);
}

#[test]
fn a_restart_does_not_forget_time_spent_before_publication() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    e.run(|s| {
        let packet = s.request(&e, &crate::TrialReviewTerms::ContactCheck)?;
        a.clock.store(240_000, Ordering::SeqCst);
        Ok(packet)
    })
    .unwrap();
    a.clock.store(120_000, Ordering::SeqCst);
    assert!(a.open().select(id).unwrap().outgoing.is_none());
    assert_eq!(a.open().history().unwrap()[0].status, TrialStatus::Expired);
}

#[test]
fn a_backward_step_during_publication_permanently_closes_the_request() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    *a.store.after_commit.lock().unwrap() = Some(AfterCommit::Advance(a.clock.clone(), 120_000));
    let result = e.run(|s| {
        let packet = s.request(&e, &crate::TrialReviewTerms::ContactCheck)?;
        a.clock.store(240_000, Ordering::SeqCst);
        Ok(packet)
    });
    assert_eq!(result, Err(TrialError::OutcomeUnknown));
    a.clock.store(250_000, Ordering::SeqCst);
    assert!(a.open().select(id).unwrap().outgoing.is_none());
    assert_eq!(a.open().history().unwrap()[0].status, TrialStatus::Expired);
}

#[test]
fn a_concurrent_revocation_wins_over_an_authorized_but_uncommitted_answer() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    let receiver = b.selected(&id);
    let review = receiver.review(packet).unwrap();
    let other = b.open();
    let result = receiver.run(|s| {
        let response = s.decide(&receiver, &review.operation_id, TrialDecision::Approve)?;
        other.revoke(id.clone())?;
        Ok(response)
    });
    assert_eq!(result, Err(TrialError::Unavailable));
    assert!(b.open().select(id).is_err());
    assert!(
        b.open()
            .history()
            .unwrap()
            .iter()
            .all(|r| r.status == TrialStatus::Revoked)
    );
}

#[test]
fn locking_between_signing_and_publication_suppresses_the_reply() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    let receiver = b.selected(&id);
    let review = receiver.review(packet).unwrap();
    let result = receiver.run(|s| {
        let response = s.decide(&receiver, &review.operation_id, TrialDecision::Approve)?;
        receiver.lock();
        Ok(response)
    });
    assert_eq!(result, Err(TrialError::Cancelled));
    let resumed = b.open().select(id).unwrap();
    assert!(resumed.reply.is_none());
    assert_ne!(resumed.review.unwrap().operation_id, review.operation_id);
}
