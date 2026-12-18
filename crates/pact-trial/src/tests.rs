// SPDX-License-Identifier: MPL-2.0

//! Tests of the candidate pairing and capsule of the trial path.

use crate::{
    TrialClock, TrialComparison, TrialDecision, TrialError, TrialExchange, TrialFactStatus,
    TrialFactSubject, TrialIntent, TrialNative, TrialPublicKeys, TrialStep, TrialTrustState,
    error::Result,
};
use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::{Signature, signature::Signer};
use pact_protocol::binding::Direction;
use std::sync::{
    Arc, Mutex, OnceLock,
    atomic::{AtomicBool, AtomicU64, Ordering},
};

/// The switches of a fake device and the exchange that it can lock.
#[derive(Default)]
struct Hooks {
    lock_on_sign: AtomicBool,
    fail_clock: AtomicBool,
    exchange: OnceLock<Arc<TrialExchange>>,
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

impl TrialNative for FakeNative {
    fn keys(&self) -> Result<TrialPublicKeys> {
        Ok(public(&self.key, &self.pq))
    }
    fn management_keys(&self) -> Result<TrialPublicKeys> {
        Ok(public(&self.management, &self.management_pq))
    }
    fn sign_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        self.log
            .lock()
            .unwrap()
            .push(('c', step.position, step.total));
        if let Some(exchange) = self.hooks.exchange.get()
            && self.hooks.lock_on_sign.load(Ordering::SeqCst)
        {
            exchange.lock();
        }
        let signature: Signature = self.key.sign(&message);
        Ok(signature.to_der().as_bytes().to_vec())
    }
    fn sign_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        self.log
            .lock()
            .unwrap()
            .push(('q', step.position, step.total));
        let signature = self
            .pq
            .expanded_key()
            .sign_deterministic(&message, &[])
            .unwrap();
        Ok(signature.encode().to_vec())
    }
    fn clock(&self) -> Result<TrialClock> {
        if self.hooks.fail_clock.load(Ordering::SeqCst) {
            return Err(TrialError::Unavailable);
        }
        let offset = self.clock.load(Ordering::SeqCst);
        Ok(TrialClock {
            elapsed_millis: 3000_u64.saturating_add(offset),
            utc_millis: 1_800_000_000_000_u64.saturating_add(offset),
        })
    }
}

fn device_with(i: u8, prompts: u8, clock: &Clock) -> (Arc<TrialExchange>, SignLog, Arc<Hooks>) {
    let log = SignLog::default();
    let hooks = Arc::new(Hooks::default());
    let exchange = TrialExchange::new(
        Box::new(FakeNative {
            management: p256::ecdsa::SigningKey::from_slice(&[i.wrapping_add(16); 32]).unwrap(),
            management_pq: SigningKey::<MlDsa87>::from_seed(&[i.wrapping_add(16); 32].into()),
            key: p256::ecdsa::SigningKey::from_slice(&[i; 32]).unwrap(),
            pq: SigningKey::<MlDsa87>::from_seed(&[i; 32].into()),
            clock: Arc::clone(clock),
            log: Arc::clone(&log),
            hooks: Arc::clone(&hooks),
        }),
        prompts,
    )
    .unwrap();
    let exchange = Arc::new(exchange);
    hooks.exchange.set(Arc::clone(&exchange)).ok();
    (exchange, log, hooks)
}

/// The device name of the test device with the variable `v`.
fn name(v: &str) -> String {
    format!("Phone {}", v.to_uppercase())
}

/// Checks that two devices show the same code, each with the name of the
/// other device.
fn same(x: &TrialComparison, y: &TrialComparison) {
    assert_eq!(
        (x.position, x.total, &x.groups),
        (y.position, y.total, &y.groups)
    );
    assert_ne!(x.device_name, y.device_name);
}

fn device(i: u8) -> Arc<TrialExchange> {
    device_with(i, 1, &Clock::default()).0
}

fn compared() -> (Arc<TrialExchange>, Arc<TrialExchange>) {
    let a = device(1);
    let b = device(2);
    let ac = a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    same(&a.compare(bc).unwrap(), &b.compare(ac).unwrap());
    (a, b)
}

fn inspected() -> (Arc<TrialExchange>, Arc<TrialExchange>) {
    let (a, b) = compared();
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    same(&a.inspect(bi).unwrap(), &b.inspect(ai).unwrap());
    (a, b)
}

fn paired() -> (Arc<TrialExchange>, Arc<TrialExchange>) {
    let (a, b) = inspected();
    a.pair().unwrap();
    b.pair().unwrap();
    (a, b)
}

#[test]
fn two_devices_pair_and_see_the_same_codes() {
    let a = device(1);
    let b = device(2);
    let ac = a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let code = a.compare(bc).unwrap();
    same(&code, &b.compare(ac).unwrap());
    assert_eq!((code.position, code.total, code.groups.len()), (1, 2, 16));
    assert!(a.contact().unwrap().is_none());
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    let first: TrialComparison = a.inspect(bi).unwrap();
    same(&first, &b.inspect(ai).unwrap());
    assert_eq!(
        (first.position, first.total, first.groups.len()),
        (2, 2, 16)
    );
    assert!(first.groups.iter().all(|g| g.len() == 8));
    assert!(a.contact().unwrap().is_none());
    a.pair().unwrap();
    b.pair().unwrap();
    let ca = a.contact().unwrap().unwrap();
    let cb = b.contact().unwrap().unwrap();
    assert_ne!(ca.device_id, cb.device_id);
    assert_eq!(
        (ca.device_name.as_str(), cb.device_name.as_str()),
        ("Phone B", "Phone A")
    );
    assert_eq!(code.device_name, "Phone B");
    assert_eq!(first.device_name, "Phone B");
    assert_eq!(ca.relationship_id, cb.relationship_id);
    assert_eq!((ca.trust_version, ca.trust_hash.len()), (1, 64));
}

#[test]
fn rejects_the_own_offer_and_closes_the_exchange() {
    let a = device(1);
    let own = a.offer(name("a")).unwrap();
    assert_eq!(a.compare(own).unwrap_err(), TrialError::Rejected);
    assert_eq!(a.introduce().unwrap_err(), TrialError::Cancelled);
}

#[test]
fn rejects_a_second_use_of_a_step() {
    let (a, _b) = compared();
    assert_eq!(a.pair().unwrap_err(), TrialError::Stale);
    let (c, d) = inspected();
    c.pair().unwrap();
    assert_eq!(c.pair().unwrap_err(), TrialError::Stale);
    assert!(d.contact().unwrap().is_none());
}

#[test]
fn rejects_a_changed_introduction() {
    let (a, b) = compared();
    let _ = a.introduce().unwrap();
    let mut bi = b.introduce().unwrap();
    let last = bi.len() - 1;
    bi[last] ^= 1;
    assert_eq!(a.inspect(bi).unwrap_err(), TrialError::Rejected);
}

#[test]
fn rejects_an_introduction_for_another_pairing() {
    let (a, b) = compared();
    let (_c, d) = compared();
    let _ = a.introduce().unwrap();
    let _ = b.introduce().unwrap();
    let foreign = d.introduce().unwrap();
    assert_eq!(a.inspect(foreign).unwrap_err(), TrialError::Rejected);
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
    let ac = a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    same(&a.compare(bc).unwrap(), &b.compare(ac).unwrap());
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    same(&a.inspect(bi).unwrap(), &b.inspect(ai).unwrap());
    a.pair().unwrap();
    b.pair().unwrap();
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
    assert_ne!(review.requester_device, review.requester);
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
    assert_eq!(f.a.accept(reply).unwrap_err(), TrialError::Rejected);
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
fn a_claim_confirmation_is_unavailable_and_keeps_the_exchange_open() {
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
        let result = TrialExchange::new(
            Box::new(FakeNative {
                management: p256::ecdsa::SigningKey::from_slice(&[9; 32]).unwrap(),
                management_pq: SigningKey::<MlDsa87>::from_seed(&[9; 32].into()),
                key: p256::ecdsa::SigningKey::from_slice(&[8; 32]).unwrap(),
                pq: SigningKey::<MlDsa87>::from_seed(&[8; 32].into()),
                clock: Clock::default(),
                log: SignLog::default(),
                hooks: Arc::default(),
            }),
            count,
        );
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
fn through_qr(kind: crate::TrialQrKind, bytes: Vec<u8>) -> Vec<u8> {
    let encoder = crate::TrialQrEncoder::new(kind, bytes).unwrap();
    let decoder = crate::TrialQrDecoder::new(kind);
    let complete = (0..100).any(|_| {
        decoder
            .receive(encoder.next_part().unwrap())
            .unwrap()
            .complete
    });
    assert!(complete, "the transfer did not complete in 100 parts");
    decoder.message().unwrap().unwrap()
}

#[test]
fn two_devices_pair_through_animated_qr_codes() {
    use crate::TrialQrKind::{Introduction, Offer};
    let a = device(1);
    let b = device(2);
    let ac = through_qr(Offer, a.offer(name("a")).unwrap());
    let bc = through_qr(Offer, b.offer(name("b")).unwrap());
    same(&a.compare(bc).unwrap(), &b.compare(ac).unwrap());
    let ai = through_qr(Introduction, a.introduce().unwrap());
    let bi = through_qr(Introduction, b.introduce().unwrap());
    same(&a.inspect(bi).unwrap(), &b.inspect(ai).unwrap());
    a.pair().unwrap();
    b.pair().unwrap();
    assert!(a.contact().unwrap().is_some());
}

/// Replaces the device name at the end of an offer with a name of the same
/// length in UTF-8 bytes.
fn rename(offer: &[u8], from: &str, to: &str) -> Vec<u8> {
    assert_eq!(from.len(), to.len());
    let start = offer.len().checked_sub(from.len()).unwrap();
    assert_eq!(&offer[start..], from.as_bytes());
    let mut changed = offer[..start].to_vec();
    changed.extend_from_slice(to.as_bytes());
    changed
}

#[test]
fn a_changed_device_name_makes_the_pairing_fail() {
    let a = device(1);
    let b = device(2);
    let ac = a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let code_a = a.compare(rename(&bc, "Phone B", "Phone C")).unwrap();
    let code_b = b.compare(ac).unwrap();
    assert_eq!(code_a.device_name, "Phone C");
    assert_ne!(code_a.groups, code_b.groups);
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    assert_eq!(a.inspect(bi).unwrap_err(), TrialError::Rejected);
    assert_eq!(b.inspect(ai).unwrap_err(), TrialError::Rejected);
    assert!(a.contact().unwrap().is_none());
    assert!(b.contact().unwrap().is_none());
}

#[test]
fn rejects_an_offer_with_a_name_that_is_not_normal() {
    for bad in [
        "Phone\tB",
        "Phone\u{7}B",
        "Pho\u{202e}B",
        " PhoneB",
        "PhoneB ",
        "Phone  ",
    ] {
        let a = device(1);
        let b = device(2);
        a.offer(name("a")).unwrap();
        let bc = b.offer(name("b")).unwrap();
        let changed = rename(&bc, "Phone B", bad);
        assert_eq!(
            a.compare(changed).unwrap_err(),
            TrialError::Rejected,
            "{bad:?}"
        );
    }
}

#[test]
fn the_device_name_is_normalized_and_limited() {
    use crate::trial_device_name as normal;
    assert_eq!(
        normal("  Anna's \t Pixel\n9  ".into()).as_deref(),
        Some("Anna's Pixel 9")
    );
    assert_eq!(
        normal("Телефон Анны".into()).as_deref(),
        Some("Телефон Анны")
    );
    assert_eq!(normal(" \t\n".into()), None);
    assert_eq!(normal(String::new()), None);
    assert_eq!(normal("Pixel\u{0}9".into()), None);
    assert_eq!(normal("Pixel\u{200b}9".into()), None);
    assert_eq!(normal("Pixel \u{202e}9".into()), None);
    let long = "a".repeat(70);
    assert_eq!(normal(long).map(|n| n.len()), Some(64));
    // A two-byte letter at the limit is not cut in the middle.
    let wide = format!("{}я", "a".repeat(63));
    assert_eq!(normal(wide).as_deref(), Some("a".repeat(63).as_str()));
    // A cut that ends in white space drops it.
    let words = format!("{} b", "a".repeat(63));
    assert_eq!(normal(words).as_deref(), Some("a".repeat(63).as_str()));
}

#[test]
fn an_offer_needs_a_valid_name_and_a_bad_name_does_not_close() {
    let a = device(1);
    assert_eq!(a.offer(" \u{7} ".into()).unwrap_err(), TrialError::Rejected);
    assert_eq!(a.offer(String::new()).unwrap_err(), TrialError::Rejected);
    let offer = a.offer(format!("  {}  ", "x".repeat(80))).unwrap();
    let b = device(2);
    b.offer(name("b")).unwrap();
    assert_eq!(b.compare(offer).unwrap().device_name, "x".repeat(64));
}

/// Replaces the device name "Phone B" at the end of an offer with the CBOR
/// text header `header` and the bytes `name`.
fn with_name(offer: &[u8], header: &[u8], name: &str) -> Vec<u8> {
    let tail = b"\x67Phone B";
    let start = offer.len().checked_sub(tail.len()).unwrap();
    assert_eq!(&offer[start..], tail);
    let mut changed = offer[..start].to_vec();
    changed.extend_from_slice(header);
    changed.extend_from_slice(name.as_bytes());
    changed
}

#[test]
fn the_receiver_limits_the_name_to_64_bytes() {
    let wide = "я".repeat(32);
    assert_eq!(wide.len(), 64);
    let a = device(1);
    let b = device(2);
    a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let code = a.compare(with_name(&bc, &[0x78, 64], &wide)).unwrap();
    assert_eq!(code.device_name, wide);

    let a = device(1);
    let b = device(2);
    a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let long = "a".repeat(65);
    assert_eq!(
        a.compare(with_name(&bc, &[0x78, 65], &long)).unwrap_err(),
        TrialError::Rejected
    );
}

#[test]
fn a_cut_drops_a_joiner_at_the_end() {
    let name = format!("{}\u{1f468}\u{200d}\u{1f469}", "a".repeat(57));
    assert_eq!(
        crate::trial_device_name(name).as_deref(),
        Some(format!("{}\u{1f468}", "a".repeat(57)).as_str())
    );
}

#[test]
fn an_offer_after_the_lock_is_cancelled_also_with_a_bad_name() {
    let a = device(1);
    a.lock();
    assert_eq!(a.offer(String::new()).unwrap_err(), TrialError::Cancelled);
}
