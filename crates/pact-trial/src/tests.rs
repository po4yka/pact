// SPDX-License-Identifier: MPL-2.0

//! Tests of the capsules, the requests and the replies of the trial path.

mod payments;
mod persistence;

use crate::{
    TrialClock, TrialDecision, TrialError, TrialExchange, TrialFactStatus, TrialFactSubject,
    TrialIntent, TrialManagement, TrialNative, TrialPairing, TrialPairingChoice, TrialPublicKeys,
    TrialQrKind, TrialStep, TrialTrustState, error::Result, name_tests::name,
};
use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::{Signature, signature::Signer};
use pact_protocol::{CriticalText, binding::Direction};
use std::sync::{
    Arc, Mutex, OnceLock,
    atomic::{AtomicBool, AtomicU64, Ordering},
};

/// The switches of a fake device and the exchange that it can lock.
#[derive(Default)]
struct Hooks {
    lock_on_sign: AtomicBool,
    advance_on_sign: OnceLock<u64>,
    revoke_on_sign: OnceLock<(TrialExchange, Vec<u8>)>,
    fail_clock: AtomicBool,
    exchange: OnceLock<Arc<TrialExchange>>,
    /// Moves the UTC clock without the elapsed time, in two's complement.
    utc_shift: AtomicU64,
    /// The seed of the biometric key of the phone, or nothing without one.
    biometric: Mutex<Option<u8>>,
    /// The phone cannot read its biometric key.
    biometric_fails: AtomicBool,
}

/// The shared clock: the milliseconds after the start.
type Clock = Arc<AtomicU64>;
/// The sign log of a device: the key and the step of each call.
type SignLog = Arc<Mutex<Vec<(char, u8, u8)>>>;

struct FakeNative {
    management: p256::ecdsa::SigningKey,
    management_pq: SigningKey<MlDsa87>,
    key: p256::ecdsa::SigningKey,
    pq: SigningKey<MlDsa87>,
    clock: Clock,
    log: SignLog,
    hooks: Arc<Hooks>,
}

fn public(classic: &p256::ecdsa::SigningKey, quantum: &SigningKey<MlDsa87>) -> TrialPublicKeys {
    TrialPublicKeys {
        classic: classic
            .verifying_key()
            .to_sec1_point(false)
            .as_bytes()
            .to_vec(),
        quantum: quantum.expanded_key().verifying_key().encode().to_vec(),
    }
}

impl FakeNative {
    fn biometric(&self) -> Option<(p256::ecdsa::SigningKey, SigningKey<MlDsa87>)> {
        let seed = (*self.hooks.biometric.lock().unwrap())?;
        Some((
            p256::ecdsa::SigningKey::from_slice(&[seed; 32]).unwrap(),
            SigningKey::<MlDsa87>::from_seed(&[seed; 32].into()),
        ))
    }
}

impl TrialNative for FakeNative {
    fn keys(&self) -> Result<TrialPublicKeys> {
        Ok(public(&self.key, &self.pq))
    }
    fn management_keys(&self) -> Result<TrialPublicKeys> {
        Ok(public(&self.management, &self.management_pq))
    }
    fn sign_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        let prompt = ('c', step.position, step.total);
        self.log.lock().unwrap().push(prompt);
        if let Some(time) = self.hooks.advance_on_sign.get() {
            self.clock.store(*time, Ordering::SeqCst);
        }
        if let Some((exchange, id)) = self.hooks.revoke_on_sign.get() {
            exchange.revoke(id.clone())?;
        }
        if let Some(exchange) = self.hooks.exchange.get()
            && self.hooks.lock_on_sign.load(Ordering::SeqCst)
        {
            exchange.lock();
        }
        let signature: Signature = self.key.sign(&message);
        Ok(signature.to_der().as_bytes().to_vec())
    }
    fn sign_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        let prompt = ('q', step.position, step.total);
        self.log.lock().unwrap().push(prompt);
        let signature = self
            .pq
            .expanded_key()
            .sign_deterministic(&message, &[])
            .unwrap();
        Ok(signature.encode().to_vec())
    }
    fn biometric_keys(&self) -> Result<Option<TrialPublicKeys>> {
        if self.hooks.biometric_fails.load(Ordering::SeqCst) {
            return Err(TrialError::Unavailable);
        }
        Ok(self.biometric().map(|(classic, pq)| public(&classic, &pq)))
    }
    fn sign_biometric_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        let (key, _) = self.biometric().ok_or(TrialError::Unavailable)?;
        let prompt = ('C', step.position, step.total);
        self.log.lock().unwrap().push(prompt);
        let signature: Signature = key.sign(&message);
        Ok(signature.to_der().as_bytes().to_vec())
    }
    fn sign_biometric_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        let (_, pq) = self.biometric().ok_or(TrialError::Unavailable)?;
        let prompt = ('Q', step.position, step.total);
        self.log.lock().unwrap().push(prompt);
        let signature = pq.expanded_key().sign_deterministic(&message, &[]).unwrap();
        Ok(signature.encode().to_vec())
    }
    fn clock(&self) -> Result<TrialClock> {
        if self.hooks.fail_clock.load(Ordering::SeqCst) {
            return Err(TrialError::Unavailable);
        }
        let offset = self.clock.load(Ordering::SeqCst);
        Ok(TrialClock {
            elapsed_millis: 3000_u64.saturating_add(offset),
            utc_millis: 1_800_000_000_000_u64
                .saturating_add(offset)
                .wrapping_add(self.hooks.utc_shift.load(Ordering::SeqCst)),
        })
    }
}

fn native(i: u8, clock: &Clock, log: &SignLog, hooks: &Arc<Hooks>) -> Box<FakeNative> {
    Box::new(FakeNative {
        management: p256::ecdsa::SigningKey::from_slice(&[i.wrapping_add(16); 32]).unwrap(),
        management_pq: SigningKey::<MlDsa87>::from_seed(&[i.wrapping_add(16); 32].into()),
        key: p256::ecdsa::SigningKey::from_slice(&[i; 32]).unwrap(),
        pq: SigningKey::<MlDsa87>::from_seed(&[i; 32].into()),
        clock: Arc::clone(clock),
        log: Arc::clone(log),
        hooks: Arc::clone(hooks),
    })
}

fn device_with(i: u8, prompts: u8, clock: &Clock) -> (Arc<TrialExchange>, SignLog, Arc<Hooks>) {
    let log = SignLog::default();
    let hooks = Arc::new(Hooks::default());
    let store = Box::new(persistence::Store::default());
    let exchange =
        TrialExchange::persistent(native(i, clock, &log, &hooks), prompts, store).unwrap();
    let exchange = Arc::new(exchange);
    hooks.exchange.set(Arc::clone(&exchange)).ok();
    (exchange, log, hooks)
}

pub(crate) fn device(i: u8) -> Arc<TrialExchange> {
    device_with(i, 1, &Clock::default()).0
}

/// The management keys of the test device `i`.
pub(crate) fn signer(i: u8) -> Box<dyn TrialManagement> {
    native(i, &Clock::default(), &SignLog::default(), &Arc::default())
}

impl TrialExchange {
    /// Makes the local identity without a pairing.
    pub(crate) fn create_identity(&self, name: String) {
        let name = CriticalText::new(name).unwrap();
        self.run(|s| s.offer(self, &name)).unwrap();
    }
}

/// One phone of a pairing in person.
struct Side<'a> {
    exchange: &'a TrialExchange,
    signer: &'a dyn Fn() -> Box<dyn TrialManagement>,
    name: String,
    choice: TrialPairingChoice,
}

impl<'a> Side<'a> {
    fn new(
        exchange: &'a TrialExchange,
        signer: &'a dyn Fn() -> Box<dyn TrialManagement>,
        name: String,
    ) -> Self {
        Self {
            exchange,
            signer,
            name,
            choice: TrialPairingChoice::NewContact,
        }
    }

    fn confirm(&self) -> Result<TrialPairing> {
        self.exchange.confirm_pairing((self.signer)())
    }
}

/// Sends the bytes of a code without a change.
fn direct(_: TrialQrKind, packet: Vec<u8>) -> Vec<u8> {
    packet
}

/// Runs the five codes of a pairing in person. Returns the relationship.
fn meet(a: &Side<'_>, b: &Side<'_>, scan: fn(TrialQrKind, Vec<u8>) -> Vec<u8>) -> Result<Vec<u8>> {
    let offer = |view: TrialPairing| scan(TrialQrKind::Offer, view.packet);
    let signed = |view: TrialPairing| scan(TrialQrKind::Confirmation, view.packet);
    let (one, two) = (a.exchange, b.exchange);
    let first = one.start_pairing(a.name.clone(), a.choice.clone())?;
    let second = two.join_pairing(b.name.clone(), b.choice.clone(), offer(first))?;
    one.receive_pairing(offer(second))?;
    two.receive_pairing(signed(a.confirm()?))?;
    one.receive_pairing(signed(b.confirm()?))?;
    let done = two.receive_pairing(signed(a.confirm()?))?;
    Ok(done.contact.ok_or(TrialError::Rejected)?.relationship_id)
}

fn paired() -> (Arc<TrialExchange>, Arc<TrialExchange>) {
    let f = flow(1);
    (f.a, f.b)
}

fn open_as(
    exchange: &TrialExchange,
    direction: Direction,
    outbound: bool,
    packet: &[u8],
) -> Result<Vec<u8>> {
    exchange.run(|s| {
        let route = s.pairing.ready()?.route(direction, outbound);
        s.pairing
            .open(&route, packet)
            .map(|(clear, _)| clear.to_vec())
    })
}

fn seal_from(exchange: &TrialExchange, direction: Direction, content: &[u8]) -> Result<Vec<u8>> {
    exchange.run(|s| {
        let route = s.pairing.ready()?.route(direction, true);
        s.pairing.seal(&route, content)
    })
}

#[test]
fn a_capsule_goes_from_one_device_to_the_other() {
    let (a, b) = paired();
    let content = b"test contact check".to_vec();
    let packet = seal_from(&a, Direction::Request, &content).unwrap();
    assert!(!packet.windows(content.len()).any(|w| w == content));
    let clear = open_as(&b, Direction::Request, false, &packet).unwrap();
    assert_eq!(clear, content);
    let reply = seal_from(&b, Direction::Response, b"reply").unwrap();
    assert_eq!(
        open_as(&a, Direction::Response, false, &reply).unwrap(),
        b"reply"
    );
}

#[test]
fn a_capsule_opens_one_time_only() {
    let (a, b) = paired();
    let packet = seal_from(&a, Direction::Request, b"one").unwrap();
    open_as(&b, Direction::Request, false, &packet).unwrap();
    assert_eq!(
        open_as(&b, Direction::Request, false, &packet).unwrap_err(),
        TrialError::Rejected
    );
}

#[test]
fn a_changed_capsule_does_not_open() {
    let (a, _) = paired();
    let length = seal_from(&a, Direction::Request, b"one").unwrap().len();
    for index in [0, 40, length / 2, length - 1] {
        let (a, b) = paired();
        let mut packet = seal_from(&a, Direction::Request, b"one").unwrap();
        packet[index] ^= 1;
        assert_eq!(
            open_as(&b, Direction::Request, false, &packet).unwrap_err(),
            TrialError::Rejected,
            "byte {index}"
        );
    }
}

#[test]
fn a_short_capsule_does_not_open() {
    let (a, b) = paired();
    let mut packet = seal_from(&a, Direction::Request, b"one").unwrap();
    packet.truncate(packet.len() - 1);
    assert!(open_as(&b, Direction::Request, false, &packet).is_err());
}

#[test]
fn a_capsule_does_not_open_on_the_wrong_route_or_device() {
    let (a, b) = paired();
    let packet = seal_from(&a, Direction::Request, b"one").unwrap();
    assert!(open_as(&b, Direction::Response, false, &packet).is_err());
    let (_, c) = paired();
    assert!(open_as(&c, Direction::Request, false, &packet).is_err());
    let (a, _) = paired();
    let packet = seal_from(&a, Direction::Request, b"one").unwrap();
    assert!(open_as(&a, Direction::Request, false, &packet).is_err());
}

struct Flow {
    a: Arc<TrialExchange>,
    b: Arc<TrialExchange>,
    a_hooks: Arc<Hooks>,
    a_log: SignLog,
    b_log: SignLog,
    clock: Clock,
}

fn flow(prompts: u8) -> Flow {
    let clock = Clock::default();
    let (a, a_log, a_hooks) = device_with(1, prompts, &clock);
    let (b, b_log, _) = device_with(2, prompts, &clock);
    meet(
        &Side::new(&a, &|| signer(1), name("a")),
        &Side::new(&b, &|| signer(2), name("b")),
        direct,
    )
    .unwrap();
    for log in [&a_log, &b_log] {
        log.lock().unwrap().clear();
    }
    Flow {
        a,
        b,
        a_hooks,
        a_log,
        b_log,
        clock,
    }
}

fn log_of(log: &SignLog) -> Vec<(char, u8, u8)> {
    log.lock().unwrap().clone()
}

#[test]
fn the_full_flow_gives_an_accepted_result() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    assert_eq!(review.operation_id.len(), 32);
    assert_eq!(review.requester_trust, TrialTrustState::Verified);
    assert_eq!(review.requester_device, "Phone A");
    assert_ne!(review.requester_device, review.requester_fingerprint);
    assert_eq!(review.permitted_decisions.len(), 2);
    assert_eq!(review.authorization_prompts, 1);
    assert!(!review.first_approval_committed);
    assert!(!review.trusted_confirmation_required);
    let reply =
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
    let result = f.a.accept(reply).unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Approve));
    assert_eq!(result.headline, None);
    let subjects: Vec<_> = result.facts.iter().map(|fact| fact.subject).collect();
    assert!(matches!(
        subjects.as_slice(),
        [
            TrialFactSubject::ContactLink { .. },
            TrialFactSubject::ResponseOwner,
            TrialFactSubject::Meaning { .. },
            TrialFactSubject::Freshness { .. },
            TrialFactSubject::KeyData { .. },
        ]
    ));
    assert!(
        result
            .facts
            .iter()
            .all(|fact| fact.status == TrialFactStatus::Confirmed)
    );
}

#[test]
fn a_decline_gives_a_declined_result() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    let reply =
        f.b.decide(review.operation_id, TrialDecision::Decline)
            .unwrap();
    let result = f.a.accept(reply).unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Decline));
}

#[test]
fn a_lock_between_review_and_decide_is_stale() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    f.b.lock();
    assert_eq!(
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap_err(),
        TrialError::Cancelled
    );
    assert_eq!(log_of(&f.b_log), vec![]);
}

#[test]
fn a_passed_deadline_before_decide_is_stale() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    f.clock.store(301_000, Ordering::SeqCst);
    assert_eq!(
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap_err(),
        TrialError::Stale
    );
    assert_eq!(log_of(&f.b_log), vec![]);
}

#[test]
fn a_changed_reply_is_rejected_and_has_no_facts() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    let mut reply =
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
    let middle = reply.len() / 2;
    reply[middle] ^= 1;
    assert_eq!(f.a.accept(reply).unwrap_err(), TrialError::Rejected);
}

#[test]
fn a_replayed_reply_is_rejected() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    let reply =
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
    f.a.accept(reply.clone()).unwrap();
    assert_eq!(f.a.accept(reply).unwrap_err(), TrialError::Stale);
}

#[test]
fn a_second_decide_does_not_sign_again() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    let id = review.operation_id;
    let first = f.b.decide(id.clone(), TrialDecision::Approve).unwrap();
    let signed = log_of(&f.b_log).len();
    assert_eq!(signed, 2);
    let second = f.b.decide(id.clone(), TrialDecision::Approve).unwrap();
    assert_eq!(first, second);
    assert_eq!(log_of(&f.b_log).len(), signed);
    assert_eq!(
        f.b.decide(id, TrialDecision::Decline).unwrap_err(),
        TrialError::Stale
    );
}

#[test]
fn an_operation_id_of_the_wrong_size_is_rejected() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    f.b.review(packet).unwrap();
    assert_eq!(
        f.b.decide(vec![0; 31], TrialDecision::Approve).unwrap_err(),
        TrialError::Rejected
    );
}

#[test]
fn one_prompt_gives_the_steps_one_of_one_twice() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    f.b.decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    let expected = vec![('c', 1, 1), ('q', 1, 1)];
    assert_eq!(log_of(&f.a_log), expected);
    assert_eq!(log_of(&f.b_log), expected);
}

#[test]
fn two_prompts_give_the_steps_one_and_two_of_two() {
    let f = flow(2);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    assert_eq!(review.authorization_prompts, 2);
    f.b.decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    let expected = vec![('c', 1, 2), ('q', 2, 2)];
    assert_eq!(log_of(&f.a_log), expected);
    assert_eq!(log_of(&f.b_log), expected);
}

#[test]
fn a_claim_confirmation_without_terms_keeps_the_exchange_open() {
    let f = flow(1);
    assert_eq!(
        f.a.request(TrialIntent::ClaimConfirmation).unwrap_err(),
        TrialError::Unavailable
    );
    assert!(f.a.request(TrialIntent::ContactCheck).is_ok());
}

#[test]
fn a_prompt_count_other_than_one_or_two_is_rejected() {
    for count in [0, 3] {
        let native = native(8, &Clock::default(), &SignLog::default(), &Arc::default());
        let result = TrialExchange::new(native, count);
        assert_eq!(result.err(), Some(TrialError::Rejected));
    }
}

#[test]
fn a_lock_ends_the_session_and_drops_the_contact() {
    let f = flow(1);
    assert!(f.a.contact().unwrap().is_some());
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    assert!(f.a.contact().unwrap().is_some());
    f.a.lock();
    assert!(f.a.contact().unwrap().is_none());
    assert_eq!(
        f.a.request(TrialIntent::ContactCheck).unwrap_err(),
        TrialError::Cancelled
    );
    assert_eq!(f.a.accept(packet).unwrap_err(), TrialError::Cancelled);
}

#[test]
fn a_lock_inside_a_native_prompt_fails_the_request() {
    let f = flow(1);
    f.a_hooks.lock_on_sign.store(true, Ordering::SeqCst);
    assert_eq!(
        f.a.request(TrialIntent::ContactCheck).unwrap_err(),
        TrialError::Cancelled
    );
    assert_eq!(log_of(&f.a_log), vec![('c', 1, 1)]);
    assert!(f.a.contact().unwrap().is_none());
}

#[test]
fn a_callback_failure_closes_the_exchange() {
    let f = flow(1);
    f.a_hooks.fail_clock.store(true, Ordering::SeqCst);
    assert_eq!(
        f.a.request(TrialIntent::ContactCheck).unwrap_err(),
        TrialError::Unavailable
    );
    f.a_hooks.fail_clock.store(false, Ordering::SeqCst);
    assert_eq!(
        f.a.request(TrialIntent::ContactCheck).unwrap_err(),
        TrialError::Cancelled
    );
}

#[test]
fn a_pairing_runs_two_contact_checks() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let first = f.b.review(packet).unwrap();
    assert!(!first.first_approval_committed);
    let reply =
        f.b.decide(first.operation_id, TrialDecision::Approve)
            .unwrap();
    f.a.accept(reply).unwrap();
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let second = f.b.review(packet).unwrap();
    assert!(second.first_approval_committed);
    let reply =
        f.b.decide(second.operation_id, TrialDecision::Decline)
            .unwrap();
    let result = f.a.accept(reply).unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Decline));
}

#[test]
fn the_devices_can_change_roles_after_a_contact_check() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    let reply =
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
    f.a.accept(reply).unwrap();
    let packet = f.b.request(TrialIntent::ContactCheck).unwrap();
    let review = f.a.review(packet).unwrap();
    assert!(!review.first_approval_committed);
    let reply =
        f.a.decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
    let result = f.b.accept(reply).unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Approve));
}

#[test]
fn another_decision_after_a_commit_keeps_the_committed_reply() {
    let f = flow(1);
    let packet = f.a.request(TrialIntent::ContactCheck).unwrap();
    let review = f.b.review(packet).unwrap();
    let id = review.operation_id;
    let reply = f.b.decide(id.clone(), TrialDecision::Approve).unwrap();
    assert_eq!(
        f.b.decide(id.clone(), TrialDecision::Decline).unwrap_err(),
        TrialError::Stale
    );
    assert_eq!(f.b.decide(id, TrialDecision::Approve).unwrap(), reply);
    assert!(f.b.contact().unwrap().is_some());
}

/// Sends bytes through the animated QR transport, as a camera reads them.
fn through_qr(kind: TrialQrKind, bytes: Vec<u8>) -> Vec<u8> {
    let encoder = crate::TrialQrEncoder::new(kind, bytes).unwrap();
    let decoder = crate::TrialQrDecoder::new(kind);
    let complete = (0..200).any(|_| {
        decoder
            .receive(encoder.next_part().unwrap())
            .unwrap()
            .complete
    });
    assert!(complete, "the transfer did not complete in 200 parts");
    decoder.message().unwrap().unwrap()
}

#[test]
fn two_devices_pair_through_animated_qr_codes() {
    let (a, b) = (device(1), device(2));
    meet(
        &Side::new(&a, &|| signer(1), name("a")),
        &Side::new(&b, &|| signer(2), name("b")),
        through_qr,
    )
    .unwrap();
    let (ca, cb) = (a.contact().unwrap().unwrap(), b.contact().unwrap().unwrap());
    assert_eq!(
        (ca.device_name.as_str(), cb.device_name.as_str()),
        ("Phone B", "Phone A")
    );
    assert_ne!(ca.device_id, cb.device_id);
    assert_eq!(ca.relationship_id, cb.relationship_id);
    assert_eq!((ca.trust_version, ca.trust_hash.len()), (1, 64));
}
