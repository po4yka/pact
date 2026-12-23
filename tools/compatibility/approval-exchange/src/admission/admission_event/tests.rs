// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::tests::{Device, device};

fn setup(a: &Device, b: &Device, head: [u8; 64]) -> (State, State) {
    let first = a.session.offer().unwrap();
    let second = b.session.offer().unwrap();
    let mut broker = State::new(Role::Broker, 1, first.clone());
    let mut candidate = State::new(Role::Device, 1, second.clone());
    broker.accept_card(Role::Device, &second).unwrap();
    broker.pin_generation(Role::Device, 1).unwrap();
    candidate.accept_card(Role::Broker, &first).unwrap();
    broker.links[Role::Device as usize].head = head.to_vec();
    candidate.links[Role::Broker as usize].head = head.to_vec();
    (broker, candidate)
}

#[test]
fn a_view_names_the_peer_and_the_candidate_only_where_the_client_shows_them() {
    use AdmissionStep::*;
    let (mut broker, _) = setup(&device(1), &device(2), [71; 64]);
    broker.peer = Role::Device;
    for (steps, peer, candidate) in [
        (vec![Card, First, Setup, Second], true, false),
        (vec![AdmissionStep::Admission, AskConsent], false, true),
        (
            vec![
                Proof,
                Notice,
                Permission,
                Pins,
                Submission,
                Introduction,
                Reply,
                Direct,
                Active,
                Review,
                Waiting,
                Done,
                Declined,
            ],
            false,
            false,
        ),
    ] {
        for step in steps {
            broker.step = step;
            let view = broker.view().unwrap();
            assert!(view.step == step);
            assert!(view.peer == peer.then_some(Role::Device));
            assert_eq!(view.candidate.is_some(), candidate);
        }
    }
}

#[test]
fn possession_requires_both_purposes_and_the_current_setup() {
    let d1 = device(1);
    let d2 = device(2);
    let head = [71; 64];
    let (broker, candidate) = setup(&d1, &d2, head);
    let proof = candidate.possession(&d2.session).unwrap();
    broker.verify_possession(&proof, &head).unwrap();
    assert!(broker.verify_possession(&proof, &[72; 64]).is_err());
    let mut changed = State::read(&broker.encode().unwrap()).unwrap();
    changed.generations[Role::Device as usize] = 2;
    assert!(changed.verify_possession(&proof, &head).is_err());

    let added = candidate.local().unwrap();
    let authority = broker.local().unwrap();
    let inner = checked(&added, &authority, 13, &head, &proof).unwrap();
    let [statement, valid] = unpack(inner, [512, 6144]).unwrap();
    let tbs = capsule::parse(valid).unwrap().message;
    let wrong_keys = management::endorse(&d2.session, &added, tbs).unwrap();
    let resigned = candidate
        .signed(
            &d2.session,
            Role::Broker,
            13,
            &head,
            &pack(&[statement, &wrong_keys]).unwrap(),
        )
        .unwrap();
    assert!(broker.verify_possession(&resigned, &head).is_err());
}

#[test]
fn admission_requires_the_preceding_broker_and_committed_evidence() {
    let d1 = device(1);
    let d2 = device(2);
    let head = [61; 64];
    let (mut broker, mut candidate) = setup(&d1, &d2, head);
    broker.proof = candidate.possession(&d2.session).unwrap().to_vec();
    let encoded = broker.issue_event(&d1.session).unwrap();
    candidate.accept_event(&encoded).unwrap();

    candidate.links[Role::Broker as usize].head = [62; 64].to_vec();
    assert!(candidate.accept_event(&encoded).is_err());
    let mut notice = Notice::read(&encoded).unwrap();
    let mut changed = notice.evidence.to_vec();
    *changed.last_mut().unwrap() ^= 1;
    notice.evidence = &changed;
    candidate.links[Role::Broker as usize].head = head.to_vec();
    assert!(candidate.accept_event(&notice.encode().unwrap()).is_err());

    let mut notice = Notice::read(&encoded).unwrap();
    let unauthorized = management::endorse(
        &d2.session,
        &candidate.local().unwrap(),
        notice.vote.message,
    )
    .unwrap();
    notice.vote = capsule::parse(&unauthorized).unwrap();
    assert!(candidate.accept_event(&notice.encode().unwrap()).is_err());
}
