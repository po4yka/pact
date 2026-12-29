// SPDX-License-Identifier: MPL-2.0

//! Answers of a responder with a stored biometric key (ADR-054).

use pact_types::{ErrorCategory, KeyPurpose, MemberReference, PolicyVersion};

use super::super::{biometric_bundle, biometric_signatures, bundle, object, signatures};
use super::{now, policy, routes, signed_fields};
use crate::binding::{AddressedRequest, ApprovalPolicy, Route};
use crate::response::{ApprovalKey, Payload, Received, ReplyPins};
use crate::{
    ContactLink, Decision, Fact, FactStatus, KeyDataStatus, PinnedSigningBundle, ResponseResult,
    ResultContext, ResultFact,
};
use ApprovalKey::{Biometric, Ordinary};
use Decision::{Approve, Decline};

const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;

struct Responder {
    route: Route,
    ordinary: PinnedSigningBundle,
    biometric: PinnedSigningBundle,
}

impl Responder {
    fn new() -> Self {
        let (_, _, route) = routes();
        let device = *route.sender.device.as_bytes();
        Self {
            route,
            ordinary: bundle(device, KeyPurpose::ApprovalSigning, [7; 64]),
            biometric: biometric_bundle(device),
        }
    }

    fn pins(&self, stored: bool) -> ReplyPins<'_> {
        ReplyPins {
            recipient: MemberReference::from_bytes([3; 32]),
            signer: &self.ordinary,
            biometric: stored.then_some(&self.biometric),
            head: object().sender_trust_head,
            policy: PolicyVersion::new(1),
            confirmation: None,
        }
    }

    fn answer(&self, answer: (Decision, ApprovalKey)) -> Vec<u8> {
        self.pins(true)
            .prepare(&mut request(), now(), &self.route, answer, None)
            .unwrap()
    }

    /// The result of a contact for a message with the signatures of `signer`.
    fn result(
        &self,
        stored: bool,
        expects: bool,
        message: &[u8],
        signer: ApprovalKey,
    ) -> Result<ResponseResult, ErrorCategory> {
        let (classic, quantum) = match signer {
            Ordinary => signatures(message),
            Biometric => biometric_signatures(message),
        };
        let payload = Payload {
            message,
            classic: &classic,
            quantum: &quantum,
            evidence: None,
        };
        let received = Received {
            header: self.route.capsule,
            route: &self.route,
            payload: &payload,
        };
        let context = ResultContext {
            contact: ContactLink::VerifiedInPerson,
            key_data: KeyDataStatus::Current,
            expects_biometric_key: expects,
        };
        self.pins(stored)
            .verify_result(&mut request(), now(), &received, context)
    }
}

fn request() -> AddressedRequest {
    let (route, permitted, _) = routes();
    let policy = ApprovalPolicy {
        confirmation_required: false,
        ..policy()
    };
    signed_fields(object())
        .bind(route.capsule, &route, &permitted, policy, now())
        .unwrap()
}

fn authorization(result: &ResponseResult) -> Option<ResultFact> {
    let mut facts = result.facts().iter().copied();
    facts.find(|fact| matches!(fact.fact, Fact::Authorization(_)))
}

const fn fact(key: ApprovalKey, status: FactStatus) -> ResultFact {
    ResultFact {
        fact: Fact::Authorization(key),
        status,
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_result_names_the_key_only_for_an_approval_with_a_stored_key() {
    let boris = Responder::new();
    let stated = Some(fact(Biometric, FactStatus::Stated));
    let unused = Some(fact(Ordinary, FactStatus::NeedsAttention));
    for (stored, expects, answer, expected) in [
        (true, true, (Approve, Biometric), stated),
        (true, false, (Approve, Biometric), stated),
        (true, true, (Approve, Ordinary), unused),
        (true, false, (Approve, Ordinary), None),
        (true, true, (Decline, Ordinary), None),
        (false, true, (Approve, Ordinary), None),
    ] {
        let message = boris.answer(answer);
        let result = boris.result(stored, expects, &message, answer.1).unwrap();
        assert_eq!(result.accepted(), Some(answer.0));
        assert_eq!(authorization(&result), expected);
        let headline = result.headline().map(|index| result.facts()[index]);
        assert_eq!(headline, expected.filter(|fact| Some(*fact) == unused));
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_contact_without_a_stored_key_rejects_the_biometric_key() {
    let boris = Responder::new();
    let message = boris.answer((Approve, Biometric));
    let result = boris.result(false, true, &message, Biometric);
    assert_eq!(result.err(), Some(INVALID));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn one_key_cannot_sign_the_answer_of_the_other_key() {
    let boris = Responder::new();
    for (named, signer) in [(Biometric, Ordinary), (Ordinary, Biometric)] {
        let message = boris.answer((Approve, named));
        let result = boris.result(true, true, &message, signer).unwrap();
        assert_eq!(result.accepted(), None);
        assert_eq!(authorization(&result), None);
    }
}

#[test]
fn the_biometric_key_signs_no_decline_and_needs_a_pin_of_its_purpose() {
    let boris = Responder::new();
    let prepare = |pins: &ReplyPins<'_>, answer| {
        pins.prepare(&mut request(), now(), &boris.route, answer, None)
    };
    let pins = boris.pins(true);
    assert_eq!(prepare(&pins, (Decline, Biometric)), Err(INVALID));
    let absent = boris.pins(false);
    assert_eq!(prepare(&absent, (Approve, Biometric)), Err(INVALID));
    let exchanged = ReplyPins {
        signer: &boris.biometric,
        biometric: Some(&boris.ordinary),
        ..pins
    };
    for key in [Ordinary, Biometric] {
        assert_eq!(prepare(&exchanged, (Approve, key)), Err(INVALID));
    }
}

/// A contact also rejects a decline that both biometric keys signed.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_decline_with_the_biometric_key_is_rejected() {
    let boris = Responder::new();
    let message = boris.answer((Decline, Ordinary));
    let result = boris.result(true, true, &message, Biometric).unwrap();
    assert_eq!(result.accepted(), None);
}
