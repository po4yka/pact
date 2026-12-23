// SPDX-License-Identifier: MPL-2.0

use super::{Device, ExchangeError, Ordering, capsule, paired};
use hpke::Deserializable;

fn send(owner: &Device, packet: Vec<u8>) -> Vec<u8> {
    owner.session.handoff_update(packet.clone()).unwrap();
    packet
}

fn propose(a: &Device, b: &Device) -> Vec<u8> {
    let p = send(a, a.session.rotate_key().unwrap());
    send(b, b.session.challenge_key(p).unwrap())
}

fn rotate(a: &Device, b: &Device) -> Vec<u8> {
    let challenge = propose(a, b);
    let ack = send(a, a.session.prove_key(challenge).unwrap());
    b.session.accept_key(ack.clone()).unwrap();
    ack
}

fn reply(a: &Device, b: &Device) -> Vec<u8> {
    let req = a.session.request().unwrap();
    a.session.handoff(req.clone()).unwrap();
    b.session.review(req).unwrap();
    let reply = b.session.reply(true).unwrap();
    b.session.handoff(reply.clone()).unwrap();
    assert_eq!(b.session.resend_reply().unwrap(), reply);
    reply
}

#[test]
fn remote_rotations_in_both_directions_keep_the_contact_usable() {
    let (a, b) = paired();
    rotate(&a, &b);
    rotate(&b, &a);
    rotate(&a, &b);
    let reply = reply(&a, &b);
    assert_eq!(
        a.session.accept(reply).unwrap().decision,
        crate::ContactDecision::Approved
    );
    assert_eq!(a.session.vault.recipient_public().unwrap().0, 3);
}

#[test]
fn peer_cutover_forbids_every_path_to_the_outbox_but_cannot_recall_an_export() {
    for path in 0..3 {
        let (a, b) = paired();
        let packet = reply(&a, &b);
        rotate(&a, &b);
        let outcome = match path {
            0 => b.session.resend_reply().map(drop),
            1 => b.session.reply(true).map(drop),
            _ => b.session.handoff(packet.clone()),
        };
        assert_eq!(outcome, Err(ExchangeError::Stale));
        assert_eq!(b.prompts.load(Ordering::SeqCst), 2);
        let journal = rusqlite::Connection::open(b.path.join("session.sqlite")).unwrap();
        let saved: Vec<u8> = journal
            .query_row("SELECT capsule FROM messages WHERE id=2", [], |r| r.get(0))
            .unwrap();
        assert_eq!(packet, saved);
        assert_eq!(
            a.session.accept(packet).unwrap().decision,
            crate::ContactDecision::Approved
        );
    }
}

#[test]
fn a_lost_proof_does_not_restore_old_outbound_pins() {
    let (a, b) = paired();
    let packet = reply(&a, &b);
    let (old, _) = a
        .session
        .vault
        .receive(&packet, super::rotation::open)
        .unwrap();
    propose(&a, &b);
    assert_eq!(b.session.resend_reply(), Err(ExchangeError::Stale));
    assert!(
        b.session
            .vault
            .handoff_response(
                &old,
                &packet,
                &pact_crypto::vault::digest(&packet),
                |_| panic!("released during update")
            )
            .is_err()
    );
}

#[test]
fn rejects_duplicate_proof_and_cross_pair_proposal() {
    let (a, b) = paired();
    let ack = rotate(&a, &b);
    assert_eq!(b.session.accept_key(ack), Err(ExchangeError::Stale));
    let (_, c) = paired();
    let offer = send(&a, a.session.rotate_key().unwrap());
    assert!(c.session.challenge_key(offer).is_err());
}

fn replace(recipient: &Device, packet: &[u8], change: impl FnOnce(&[u8]) -> Vec<u8>) -> Vec<u8> {
    let (route, content) = recipient
        .session
        .vault
        .receive(packet, super::rotation::open)
        .unwrap();
    let key = recipient.session.vault.recipient_public().unwrap().1;
    capsule::seal(
        &capsule::Public::from_bytes(&key).unwrap(),
        &route,
        &change(&content),
    )
    .unwrap()
}

#[test]
fn valid_hpke_with_either_wrong_management_signature_is_insufficient() {
    for classic in [true, false] {
        let (a, b) = paired();
        let offer = send(&a, a.session.rotate_key().unwrap());
        let forged = replace(&b, &offer, |clear| {
            let msg = capsule::parse(clear).unwrap().message;
            let sig = crate::api::Signatures {
                classic: a
                    .session
                    .callback(|n| {
                        if classic {
                            n.sign_classic(msg.to_vec(), crate::Authorization::new(1, 2))
                        } else {
                            n.sign_management_classic(msg.to_vec(), crate::Authorization::new(1, 2))
                        }
                    })
                    .unwrap(),
                quantum: a
                    .session
                    .callback(|n| {
                        if classic {
                            n.sign_management_quantum(msg.to_vec(), crate::Authorization::new(2, 2))
                        } else {
                            n.sign_quantum(msg.to_vec(), crate::Authorization::new(2, 2))
                        }
                    })
                    .unwrap(),
            };
            capsule::signed(msg, &sig, None).unwrap()
        });
        assert_eq!(
            b.session.challenge_key(forged),
            Err(ExchangeError::Rejected)
        );
    }
}

#[test]
fn both_real_signatures_cannot_substitute_for_possession() {
    let (a, b) = paired();
    let challenge = propose(&a, &b);
    let proof = send(&a, a.session.prove_key(challenge).unwrap());
    let forged = replace(&b, &proof, |bytes| {
        let mut tbs = capsule::parse(bytes).unwrap().message.to_vec();
        let last = tbs.len() - 2;
        tbs[last] ^= 1;
        let sig = crate::api::Signatures {
            classic: a
                .session
                .callback(|n| {
                    n.sign_management_classic(tbs.clone(), crate::Authorization::new(1, 2))
                })
                .unwrap(),
            quantum: a
                .session
                .callback(|n| {
                    n.sign_management_quantum(tbs.clone(), crate::Authorization::new(2, 2))
                })
                .unwrap(),
        };
        capsule::signed(&tbs, &sig, None).unwrap()
    });
    assert_eq!(b.session.accept_key(forged), Err(ExchangeError::Rejected));
}

#[test]
fn a_second_rotation_ends_receive_on_the_first_key() {
    let (a, b) = paired();
    let packet = reply(&a, &b);
    rotate(&a, &b);
    rotate(&a, &b);
    assert!(a.session.accept(packet).is_err());
}

#[test]
fn an_ordinary_captured_reply_cannot_be_published_as_management_traffic() {
    let (a, b) = paired();
    let saved = reply(&a, &b);
    let offer = send(&a, a.session.rotate_key().unwrap());
    b.session.challenge_key(offer).unwrap();
    assert_eq!(b.session.handoff_update(saved), Err(ExchangeError::Stale));
}

#[test]
fn locking_the_vault_alone_interrupts_signing_and_prevents_update_export() {
    let (a, _) = paired();
    *a.retire.lock().unwrap() = std::sync::Arc::downgrade(&a.session);
    assert_eq!(a.session.rotate_key(), Err(ExchangeError::Cancelled));
    let (a, _) = paired();
    let offer = a.session.rotate_key().unwrap();
    a.session.vault.lock().unwrap();
    assert_eq!(
        a.session.handoff_update(offer),
        Err(ExchangeError::Cancelled)
    );
    assert_eq!(
        ExchangeError::from(pact_types::ErrorCategory::OutcomeUnknown),
        ExchangeError::OutcomeUnknown
    );
}

#[test]
fn a_pending_review_cannot_be_retargeted_after_an_update() {
    let (a, b) = paired();
    b.session.review(a.session.request().unwrap()).unwrap();
    rotate(&a, &b);
    assert_eq!(b.session.reply(true), Err(ExchangeError::Stale));
    assert_eq!(b.prompts.load(Ordering::SeqCst), 0);
}

#[test]
fn replay_to_an_unchanged_verifier_cannot_start_a_second_round() {
    let (owner, peer) = paired();
    let offer = send(&owner, owner.session.rotate_key().unwrap());
    let challenge = send(&peer, peer.session.challenge_key(offer.clone()).unwrap());
    let proof = send(&owner, owner.session.prove_key(challenge).unwrap());
    peer.session.accept_key(proof).unwrap();
    assert!(peer.session.challenge_key(offer).is_err());
}

#[test]
fn old_key_overlap_does_not_extend_a_pending_request() {
    let (owner, peer) = paired();
    let late = reply(&owner, &peer);
    rotate(&owner, &peer);
    owner.clock.fetch_add(300_000, Ordering::SeqCst);
    assert_eq!(owner.session.accept(late), Err(ExchangeError::Stale));
}

#[test]
fn signed_header_pins_type_three_and_management_usage() {
    let prefix = b"\x8b\x78\x19Pact/Trial/SignedObject/1\x01\x01\x03\x01";
    for offset in [1, 2] {
        let (a, b) = paired();
        let offer = send(&a, a.session.rotate_key().unwrap());
        let wrong = replace(&b, &offer, |signed| {
            let mut tbs = capsule::parse(signed).unwrap().message.to_vec();
            assert!(tbs.starts_with(prefix));
            tbs[prefix.len() - offset] = 2;
            let sig = crate::api::Signatures {
                classic: a
                    .session
                    .callback(|n| {
                        n.sign_management_classic(tbs.clone(), crate::Authorization::new(1, 2))
                    })
                    .unwrap(),
                quantum: a
                    .session
                    .callback(|n| {
                        n.sign_management_quantum(tbs.clone(), crate::Authorization::new(2, 2))
                    })
                    .unwrap(),
            };
            capsule::signed(&tbs, &sig, None).unwrap()
        });
        assert_eq!(b.session.challenge_key(wrong), Err(ExchangeError::Rejected));
    }
}
