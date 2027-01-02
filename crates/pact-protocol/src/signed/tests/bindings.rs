// SPDX-License-Identifier: MPL-2.0

use pact_types::{
    Challenge, DeviceEpoch, DeviceId, ErrorCategory, KeyBundleHash, MemberReference,
    RelationshipId, RequestHash, ResponderSetHash, RoutingReference,
};

use super::{hex, object};
use crate::binding::{
    AddressedRequest, ApprovalPolicy, CapsuleBinding, ConfirmationBinding, Direction, Endpoint,
    Responder, ResponseBinding, Route,
};
use crate::{Decision, SignedRequest, VerifiedRequest};

const DOMAIN: &[u8] = b"Pact/ProtectedConfirmation/1";

pub(super) fn now() -> crate::binding::LocalTime {
    crate::binding::LocalTime {
        utc: object().request.issued_at,
        elapsed: pact_types::MonotonicTime::from_origin(core::time::Duration::from_secs(77)),
        boot: Some([4; 32]),
    }
}

pub(super) fn policy() -> ApprovalPolicy {
    ApprovalPolicy {
        version: pact_types::PolicyVersion::new(3),
        hash: pact_types::PolicyHash::from_bytes([0x77; 64]),
        confirmation_required: true,
    }
}

pub(super) fn routes() -> (Route, Responder, Route) {
    let incoming = Route {
        capsule: CapsuleBinding {
            reference: RoutingReference::from_bytes([1; 32]),
            profile: 2,
        },
        relationship: RelationshipId::from_bytes([0x66; 32]),
        direction: Direction::Request,
        sender: Endpoint {
            device: DeviceId::from_bytes([0x33; 32]),
            epoch: DeviceEpoch::new(7),
        },
        recipient: Endpoint {
            device: DeviceId::from_bytes([8; 32]),
            epoch: DeviceEpoch::new(5),
        },
        bundle: KeyBundleHash::from_bytes([9; 64]),
        generation: 1,
    };
    let responder = Responder::with_set(
        MemberReference::from_bytes([0x44; 32]),
        incoming.recipient,
        ResponderSetHash::from_bytes([0x55; 64]),
    );
    let outgoing = Route {
        capsule: CapsuleBinding {
            reference: RoutingReference::from_bytes([2; 32]),
            profile: 2,
        },
        direction: Direction::Response,
        sender: incoming.recipient,
        recipient: incoming.sender,
        bundle: KeyBundleHash::from_bytes([10; 64]),
        ..incoming
    };
    (incoming, responder, outgoing)
}

pub(super) fn check_signed_request(verified: VerifiedRequest) {
    let (route, permitted, _) = routes();
    let mut substituted = route;
    substituted.sender.device = DeviceId::from_bytes([12; 32]);
    assert!(
        verified
            .clone()
            .bind(route.capsule, &substituted, &permitted, policy(), now())
            .is_err()
    );
    let (mut bound, response, reply) = exchange(verified);
    assert_eq!(
        bound.check_release(now(), &response, &reply, Some(&reply)),
        Ok(())
    );
    assert_eq!(bound.get(), &object());
    response::check_round_trip(&mut bound, &reply);
    assert_eq!(
        bound.hash().as_bytes().as_slice(),
        hex(concat!(
            "b20c81716bdea7dcd0bedb9383ac88f8dc7f0b37f1c398ff76c2c369f231c710",
            "4062c1432cf13c048b14729d4f0d4645b4ec24593580a3e9fe31c5955c5c9985"
        ))
    );
}

fn signed_fields(object: SignedRequest) -> VerifiedRequest {
    let hash = pact_crypto::signature::request_hash(&object.to_be_signed().unwrap());
    VerifiedRequest { object, hash }
}

fn exchange(verified: VerifiedRequest) -> (AddressedRequest, ResponseBinding<'static>, Route) {
    let (route, permitted, reply) = routes();
    let bound = verified
        .bind(route.capsule, &route, &permitted, policy(), now())
        .unwrap();
    let request = &bound.get().request;
    let response = ResponseBinding {
        signature_profile: 1,
        confirmation: Some(ConfirmationBinding {
            domain: DOMAIN,
            request_hash: bound.hash(),
            challenge: request.challenge,
            decision: Decision::Approve,
        }),
        request_id: request.request_id,
        request_hash: bound.hash(),
        challenge: request.challenge,
        relationship: route.relationship,
        initiator: route.sender,
        responder: permitted.endpoint,
        policy: request.request_policy_hash,
        decision: Decision::Approve,
    };
    (bound, response, reply)
}

#[test]
fn rejects_a_substituted_route_before_exposing_the_trust_head() {
    let (route, permitted, reply) = routes();
    let signed = signed_fields(object());
    for changed in [
        Route {
            capsule: reply.capsule,
            ..route
        },
        Route {
            direction: Direction::Response,
            ..route
        },
        Route {
            relationship: RelationshipId::from_bytes([0; 32]),
            ..route
        },
        Route {
            sender: reply.sender,
            ..route
        },
        Route {
            recipient: reply.recipient,
            ..route
        },
        Route {
            sender: Endpoint {
                epoch: DeviceEpoch::new(8),
                ..route.sender
            },
            ..route
        },
    ] {
        assert_eq!(
            signed
                .clone()
                .bind(route.capsule, &changed, &permitted, policy(), now())
                .unwrap_err(),
            ErrorCategory::InvalidEvidence
        );
    }
}

#[test]
fn rejects_a_substituted_policy_or_responder_pin() {
    let (route, permitted, _) = routes();
    let signed = signed_fields(object());
    for changed in [
        ApprovalPolicy {
            version: pact_types::PolicyVersion::new(4),
            ..policy()
        },
        ApprovalPolicy {
            hash: pact_types::PolicyHash::from_bytes([0; 64]),
            ..policy()
        },
    ] {
        assert!(
            signed
                .clone()
                .bind(route.capsule, &route, &permitted, changed, now())
                .is_err()
        );
    }
    for changed in [
        Responder::with_set(
            MemberReference::from_bytes([0; 32]),
            permitted.endpoint,
            ResponderSetHash::from_bytes([0x55; 64]),
        ),
        Responder::with_set(
            permitted.member,
            permitted.endpoint,
            ResponderSetHash::from_bytes([0; 64]),
        ),
    ] {
        assert!(
            signed
                .clone()
                .bind(route.capsule, &route, &changed, policy(), now())
                .is_err()
        );
    }
}

#[test]
fn suppresses_a_stored_response_after_rotation_or_withdrawal() {
    let (mut request, response, sealed) = exchange(signed_fields(object()));
    assert_eq!(
        request.check_release(now(), &response, &sealed, Some(&sealed)),
        Ok(())
    );
    for current in [
        None,
        Some(Route {
            generation: sealed.generation + 1,
            ..sealed
        }),
        Some(Route {
            bundle: KeyBundleHash::from_bytes([0; 64]),
            ..sealed
        }),
        Some(Route {
            capsule: routes().0.capsule,
            ..sealed
        }),
    ] {
        assert_eq!(
            request.check_release(now(), &response, &sealed, current.as_ref()),
            Err(ErrorCategory::StaleState)
        );
    }
}

#[test]
fn checks_each_profile_against_the_original_request() {
    let (mut request, response, route) = exchange(signed_fields(object()));
    assert_eq!(
        request.check_response(now(), &response, route.capsule, &route),
        Ok(())
    );
    for changed in [
        ResponseBinding {
            signature_profile: 2,
            ..response
        },
        ResponseBinding {
            responder: response.initiator,
            ..response
        },
        ResponseBinding {
            challenge: Challenge::from_bytes([0; 32]),
            ..response
        },
        ResponseBinding {
            request_hash: RequestHash::from_bytes([0; 64]),
            ..response
        },
    ] {
        assert_eq!(
            request.check_response(now(), &changed, route.capsule, &route),
            Err(ErrorCategory::InvalidEvidence)
        );
    }
    let mut old = route;
    old.capsule.profile = 1;
    assert_eq!(
        request.check_response(now(), &response, old.capsule, &old),
        Err(ErrorCategory::InvalidEvidence)
    );
    assert!(
        request
            .check_response(now(), &response, routes().0.capsule, &route)
            .is_err()
    );
}

#[test]
fn rejects_replayed_protected_confirmation_for_identical_terms() {
    let (_, first, _) = exchange(signed_fields(object()));
    let mut later = object();
    later.request.request_id = pact_types::RequestId::from_bytes([0xfa; 32]);
    later.request.challenge = Challenge::from_bytes([0xfb; 32]);
    let (mut request, mut response, route) = exchange(signed_fields(later));
    assert_eq!(
        request.check_response(now(), &response, route.capsule, &route),
        Ok(())
    );
    response.confirmation = first.confirmation;
    assert_eq!(
        request.check_response(now(), &response, route.capsule, &route),
        Err(ErrorCategory::InvalidEvidence)
    );
}

#[test]
fn requires_each_confirmation_field_and_the_proof_when_pinned() {
    let (mut request, mut response, route) = exchange(signed_fields(object()));
    let proof = response.confirmation.unwrap();
    for changed in [
        None,
        Some(ConfirmationBinding {
            domain: b"",
            ..proof
        }),
        Some(ConfirmationBinding {
            domain: b"Pact/ProtectedConfirmation/2",
            ..proof
        }),
        Some(ConfirmationBinding {
            request_hash: RequestHash::from_bytes([0; 64]),
            ..proof
        }),
        Some(ConfirmationBinding {
            challenge: Challenge::from_bytes([0; 32]),
            ..proof
        }),
        Some(ConfirmationBinding {
            decision: Decision::Decline,
            ..proof
        }),
    ] {
        response.confirmation = changed;
        assert_eq!(
            request.check_response(now(), &response, route.capsule, &route),
            Err(ErrorCategory::InvalidEvidence)
        );
    }
}

#[test]
fn optional_proof_may_be_absent_but_must_match_if_present() {
    let (_, mut response, reply) = exchange(signed_fields(object()));
    let (route, permitted, _) = routes();
    let optional = ApprovalPolicy {
        confirmation_required: false,
        ..policy()
    };
    let mut bound = signed_fields(object())
        .bind(route.capsule, &route, &permitted, optional, now())
        .unwrap();
    response.confirmation.as_mut().unwrap().decision = Decision::Decline;
    assert!(
        bound
            .check_response(now(), &response, reply.capsule, &reply)
            .is_err()
    );
    response.confirmation = None;
    assert_eq!(
        bound.check_response(now(), &response, reply.capsule, &reply),
        Ok(())
    );
}

#[test]
fn expiry_blocks_acceptance_and_cached_handoff_and_never_reopens() {
    use crate::binding::LocalTime;
    use core::time::Duration;
    use pact_types::MonotonicTime;

    for stale in [
        LocalTime {
            utc: object().request.expires_at,
            ..now()
        },
        LocalTime {
            elapsed: MonotonicTime::from_origin(Duration::from_secs(377)),
            ..now()
        },
        LocalTime {
            elapsed: MonotonicTime::from_origin(Duration::from_secs(76)),
            ..now()
        },
        LocalTime {
            boot: None,
            ..now()
        },
        LocalTime {
            boot: Some([5; 32]),
            ..now()
        },
    ] {
        let (mut request, response, route) = exchange(signed_fields(object()));
        assert_eq!(
            request.check_release(stale, &response, &route, Some(&route)),
            Err(ErrorCategory::StaleState)
        );
        assert_eq!(
            request.check_response(now(), &response, route.capsule, &route),
            Err(ErrorCategory::StaleState)
        );
    }
}

mod biometric;
mod decision;
mod response;
mod result;
mod review;
mod revocation;
