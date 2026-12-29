// SPDX-License-Identifier: MPL-2.0

use super::{
    super::{bundle, signatures},
    now,
};
use crate::{
    Decision,
    binding::{AddressedRequest, Route},
    confirmation::Prompt,
    response::{ApprovalKey, Payload, ReplyPins, evidence},
};
use p256::ecdsa::{Signature, SigningKey, signature::Signer};
use pact_codec::Writer;
use pact_crypto::signature::P256PublicKey;
use pact_types::{KeyPurpose, MemberReference, PolicyVersion};

pub(super) fn proof(request: &AddressedRequest) -> (P256PublicKey, Vec<u8>) {
    let signer = SigningKey::from_slice(&[0x47; 32]).unwrap();
    let key =
        P256PublicKey::from_bytes(signer.verifying_key().to_sec1_point(false).as_bytes()).unwrap();
    let prompt = Prompt::contact_check(request, Decision::Approve).unwrap();
    let mut w = Writer::default();
    w.map(2).unwrap();
    w.text("prompt").unwrap();
    w.text(&prompt.text).unwrap();
    w.text("extra").unwrap();
    w.bytes(&prompt.extra).unwrap();
    let system = w.finish();
    let signature: Signature = signer.sign(&system);
    (
        key,
        evidence(&system, signature.to_der().as_bytes()).unwrap(),
    )
}

pub(super) fn check_round_trip(request: &mut AddressedRequest, route: &Route) {
    let signer = bundle(
        *route.sender.device.as_bytes(),
        KeyPurpose::ApprovalSigning,
        [7; 64],
    );
    let (key, proof) = proof(request);
    let pins = ReplyPins {
        recipient: MemberReference::from_bytes([3; 32]),
        signer: &signer,
        biometric: None,
        head: request.get().sender_trust_head,
        policy: PolicyVersion::new(1),
        confirmation: Some(&key),
    };
    let message = pins
        .prepare(
            request,
            now(),
            route,
            (Decision::Approve, ApprovalKey::Ordinary),
            Some(&proof),
        )
        .unwrap();
    assert!(
        pins.prepare(
            request,
            now(),
            route,
            (Decision::Decline, ApprovalKey::Ordinary),
            Some(&proof)
        )
        .is_err()
    );
    let (classic, quantum) = signatures(&message);
    let payload = Payload {
        message: &message,
        classic: &classic,
        quantum: &quantum,
        evidence: Some(&proof),
    };
    check_pins(&pins, request, route, &payload);
}

fn check_pins(
    pins: &ReplyPins<'_>,
    request: &mut AddressedRequest,
    route: &Route,
    payload: &Payload<'_>,
) {
    let check = |pins: &ReplyPins<'_>, request: &mut AddressedRequest, p: &Payload<'_>| {
        pins.verify(request, now(), route.capsule, route, p)
    };
    assert_eq!(
        check(pins, request, payload).unwrap().decision,
        Decision::Approve
    );
    assert!(
        check(
            pins,
            request,
            &Payload {
                evidence: None,
                ..*payload
            }
        )
        .is_err()
    );
    assert!(
        check(
            &ReplyPins {
                confirmation: None,
                ..*pins
            },
            request,
            payload
        )
        .is_err()
    );
    assert!(
        check(
            &ReplyPins {
                policy: PolicyVersion::new(2),
                ..*pins
            },
            request,
            payload
        )
        .is_err()
    );
}
