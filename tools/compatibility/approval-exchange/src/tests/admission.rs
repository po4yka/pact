// SPDX-License-Identifier: MPL-2.0

use super::*;
mod deadline;
mod presence;
mod relaunch;
use crate::admission::{AdmissionAction as Action, AdmissionRole as Role, AdmissionView};

fn apply(d: &Device, action: Action, input: &[u8]) -> AdmissionView {
    d.session.admission_submit(action, input.to_vec()).unwrap()
}
fn packet(d: &Device) -> Vec<u8> {
    let bytes = d.session.admission_packet().unwrap();
    d.session.admission_handoff(bytes.clone()).unwrap();
    bytes
}
fn allow(d: &Device, action: Action) -> Vec<u8> {
    apply(d, action, &[]);
    packet(d)
}
fn receive(d: &Device, bytes: &[u8]) -> AdmissionView {
    apply(d, Action::Receive, bytes)
}

fn compare(broker: &Device, peer: &Device) -> String {
    let a = packet(broker);
    let b = packet(peer);
    let af = apply(broker, Action::ReadCard, &b);
    let bf = apply(peer, Action::ReadCard, &a);
    assert!(af.fingerprint.is_some());
    assert_eq!(af.fingerprint, bf.fingerprint);
    let ai = allow(broker, Action::ConfirmPeer);
    let bi = allow(peer, Action::ConfirmPeer);
    let af = apply(broker, Action::ReadSetup, &bi);
    let bf = apply(peer, Action::ReadSetup, &ai);
    assert!(af.fingerprint.is_some());
    assert_eq!(af.fingerprint, bf.fingerprint);
    apply(broker, Action::ConfirmLink, &[]);
    apply(peer, Action::ConfirmLink, &[]);
    af.fingerprint.unwrap()
}

/// Recreate the Rust objects, SQLite connection and disposable file journal. The
/// device key provider reopens the same keys, as Keystore and Keychain do.
fn restart(d: &mut Device, key: u8) {
    d.session.lock();
    d.session = reopen(d, &d.path, key);
}

fn reopen(d: &Device, path: &std::path::Path, key: u8) -> Arc<Exchange> {
    let journal = path.join(format!(
        "open-{}",
        u64::from_be_bytes(SystemEntropy::public_bytes().unwrap())
    ));
    std::fs::create_dir(&journal).unwrap();
    let signer = TestKeys {
        management: p256::ecdsa::SigningKey::from_slice(&[key + 16; 32]).unwrap(),
        management_pq: SigningKey::from_seed(&[key + 16; 32].into()),
        key: p256::ecdsa::SigningKey::from_slice(&[key; 32]).unwrap(),
        pq: SigningKey::from_seed(&[key; 32].into()),
        retire: d.retire.clone(),
        elapsed: d.clock.clone(),
        utc: d.utc.clone(),
        cancel_on_clock: d.cancel_on_clock.clone(),
        latency: d.latency.clone(),
        prompts: d.prompts.clone(),
        authorizations: d.authorizations.clone(),
    };
    let vault = rotation::trial_vault(path.to_owned(), d.clock.clone(), &d.slots);
    Arc::new(
        Exchange::foreground(
            Box::new(signer),
            journal.to_str().unwrap().into(),
            Arc::new(vault),
        )
        .unwrap(),
    )
}

#[test]
fn admission_restores_the_exact_introduction_and_completes_directly() {
    if std::path::Path::new(relaunch::MARKER).exists() {
        relaunch::resume_in_child(&std::env::current_dir().unwrap());
        return;
    }
    let mut broker = device(1);
    let mut new = device(2);
    let contact = device(3);
    for (d, role) in [
        (&broker, Role::Broker),
        (&new, Role::Device),
        (&contact, Role::Contact),
    ] {
        d.session.admission_start(role).unwrap();
    }
    let original = compare(&broker, &contact);
    let broker_card = packet(&broker);
    let mut r = pact_codec::Reader::new(&broker_card);
    r.array(2).unwrap();
    r.bytes(1).unwrap();
    let owner = crate::identity::Card::read(r.bytes(8192).unwrap()).unwrap();
    compare(&broker, &new);
    receive(&broker, &packet(&new));
    let notice = allow(&broker, Action::Admit);
    receive(&contact, &notice);
    assert!(
        broker
            .session
            .admission_submit(Action::Admit, vec![])
            .is_err()
    );
    assert!(
        new.session
            .admission_submit(Action::Receive, notice.clone())
            .is_err()
    );
    let consent = allow(&contact, Action::Consent);
    receive(&broker, &consent);
    let pins = packet(&broker);
    receive(&new, &pins);
    let offer = packet(&new);
    receive(&broker, &offer);
    let intro = packet(&broker);

    relaunch::check(&broker, &intro);
    restart(&mut broker, 4);
    assert!(broker.session.admission_resume().is_err());
    assert!(broker.session.admission_packet().is_err());
    restart(&mut broker, 1);
    broker.session.admission_resume().unwrap();
    assert_eq!(packet(&broker), intro);
    let mut wrong = offer.clone();
    *wrong.last_mut().unwrap() ^= 1;
    assert!(
        broker
            .session
            .admission_submit(Action::Retry, wrong)
            .is_err()
    );
    apply(&broker, Action::Retry, &offer);
    assert_eq!(packet(&broker), intro);
    receive(&contact, &intro);
    let reply = packet(&contact);
    receive(&new, &reply);
    let a = allow(&new, Action::Challenge);
    let b = allow(&contact, Action::Challenge);
    assert!(
        broker
            .session
            .admission_submit(Action::Receive, a.clone())
            .is_err()
    );
    assert!(
        new.session
            .admission_submit(Action::Receive, a.clone())
            .is_err()
    );
    assert!(
        new.session
            .admission_submit(Action::Verify, vec![])
            .is_err()
    );
    receive(&new, &b);
    let ack_new = packet(&new);
    assert_eq!(allow(&new, Action::Challenge), a);
    apply(&new, Action::Retry, &b);
    assert_eq!(packet(&new), ack_new);
    receive(&contact, &a);
    let ack_contact = packet(&contact);
    receive(&contact, &ack_new);
    restart(&mut new, 2);
    new.session.admission_resume().unwrap();
    assert_eq!(packet(&new), ack_new);
    apply(&contact, Action::Retry, &a);
    assert_eq!(packet(&contact), ack_contact);
    receive(&new, &ack_contact);
    let check = allow(&new, Action::Verify);
    apply(&new, Action::Retry, &b);
    assert_eq!(packet(&new), ack_new);
    restart(&mut new, 2);
    let waiting = new.session.admission_resume().unwrap();
    assert!(waiting.actions.contains(&Action::Resend));
    assert!(!waiting.actions.contains(&Action::Verify));
    let prompts = new.prompts.load(Ordering::Acquire);
    assert!(matches!(
        new.session.admission_submit(Action::Verify, vec![]),
        Err(ExchangeError::Stale)
    ));
    assert_eq!(allow(&new, Action::Resend), check);
    assert_eq!(new.prompts.load(Ordering::Acquire), prompts);
    let (route, clear) = contact
        .session
        .vault
        .receive(&check, rotation::open)
        .unwrap();
    let message = crate::capsule::parse(&clear).unwrap().message;
    let mut r = pact_codec::Reader::new(message);
    r.array(11).unwrap();
    r.text(32).unwrap();
    for value in [1, 1, 1, 2] {
        r.require(value).unwrap();
    }
    r.fixed::<64>().unwrap();
    r.fixed::<32>().unwrap();
    r.fixed::<32>().unwrap();
    assert_eq!(&r.fixed::<32>().unwrap(), route.relationship.as_bytes());
    r.array(2).unwrap();
    r.require(2).unwrap();
    r.fixed::<64>().unwrap();
    r.array(3).unwrap();
    r.require(0).unwrap();
    let request = pact_protocol::ApprovalRequest::decode(r.bytes(65536).unwrap()).unwrap();
    assert_eq!(
        crate::pairing::fingerprint(request.request_policy_hash.as_bytes()),
        original
    );
    assert_eq!(route.relationship, request.relationship_id);
    assert_eq!(
        route.relationship.as_bytes(),
        &request.request_policy_hash.as_bytes()[..32]
    );
    receive(&contact, &check);
    let answer = allow(&contact, Action::Verify);
    let (response_route, clear) = new.session.vault.receive(&answer, rotation::open).unwrap();
    assert_eq!(response_route.relationship, route.relationship);
    let mut r = pact_codec::Reader::new(crate::capsule::parse(&clear).unwrap().message);
    r.array(11).unwrap();
    r.text(32).unwrap();
    for value in [1, 1, 2, 2] {
        r.require(value).unwrap();
    }
    r.fixed::<64>().unwrap();
    r.fixed::<32>().unwrap();
    assert_eq!(r.fixed::<32>().unwrap(), owner.nonce);
    assert_eq!(&r.fixed::<32>().unwrap(), route.relationship.as_bytes());
    r.array(2).unwrap();
    r.require(1).unwrap();
    let done = receive(&new, &answer);
    assert_eq!(
        done.step,
        "Carol confirmed the test contact check. Both signatures verified."
    );
    assert!(!done.actions.contains(&Action::Resend));
}

#[test]
fn pending_admission_does_not_extend_the_deadline_or_survive_cancel() {
    let mut d = device(3);
    d.session.admission_start(Role::Contact).unwrap();
    let original = packet(&d);
    let previous_key = d.session.vault.recipient_public().unwrap();
    let t = d.clock.load(Ordering::Acquire);
    d.clock.store(t + 299_999, Ordering::Release);
    restart(&mut d, 3);
    d.session.admission_resume().unwrap();
    assert_eq!(packet(&d), original);
    d.clock.store(t + 300_000, Ordering::Release);
    assert!(d.session.admission_handoff(original.clone()).is_err());
    d.clock.store(t + 500, Ordering::Release);
    restart(&mut d, 3);
    assert!(d.session.admission_resume().is_err());
    d.session.admission_cancel().unwrap();
    restart(&mut d, 3);
    assert!(d.session.admission_resume().is_err());
    d.session.admission_start(Role::Device).unwrap();
    assert_ne!(packet(&d), original);
    let next_key = d.session.vault.recipient_public().unwrap();
    assert!(next_key.0 > previous_key.0);
    assert_ne!(next_key.1, previous_key.1);
    assert!(d.session.admission_handoff(original).is_err());
}

#[test]
fn reboot_rejects_recovery_and_cancellation_retires_the_foreground_handle() {
    let mut d = device(1);
    d.session.admission_start(Role::Broker).unwrap();
    let saved = packet(&d);
    d.slots.rebooted.store(true, Ordering::Release);
    restart(&mut d, 1);
    assert!(d.session.admission_resume().is_err());
    assert!(d.session.admission_handoff(saved).is_err());
    d.session.admission_cancel().unwrap();
    let cancelled = d.session.clone();
    restart(&mut d, 1);
    d.session.admission_start(Role::Contact).unwrap();
    assert!(cancelled.admission_cancel().is_err());
    assert!(!packet(&d).is_empty());
}
