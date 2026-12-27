// SPDX-License-Identifier: MPL-2.0

use pact_types::{
    CancellationGeneration, ErrorCategory, MemberReference, MonotonicTime, OperationId,
    PayloadHash, SessionGeneration, UtcTime,
};

use super::{exchange, now, signed_fields};
use crate::binding::LocalTime;
use crate::request::Intent;
use crate::request::tests::{claim_intent, opinion, phone, request};
use crate::signed::tests::object;
use crate::text::CriticalText;
use crate::{
    AuthorizationPrompts, CallChannel, Decision, KeyDataStatus, LocalReview, PreparedApproval,
    ReviewTerms, SessionBinding, SignedRequest, TrustState,
};

fn local() -> LocalReview {
    LocalReview {
        requester: CriticalText::new("Boris".to_owned()).unwrap(),
        requester_device: CriticalText::new("Boris phone".to_owned()).unwrap(),
        requester_trust: TrustState::Unverified,
        requester_member: claim_intent().payer,
        key_data: KeyDataStatus::NotCurrent,
        authorization_prompts: AuthorizationPrompts::new(2).unwrap(),
        first_approval_committed: false,
    }
}

fn session() -> SessionBinding {
    SessionBinding {
        operation_id: OperationId::from_bytes([0x5a; 32]),
        session_generation: SessionGeneration::new(7),
        cancellation_generation: CancellationGeneration::new(0),
    }
}

fn prepare(object: SignedRequest) -> (PreparedApproval, crate::binding::AddressedRequest) {
    let (mut bound, _, _) = exchange(signed_fields(object));
    let prepared = PreparedApproval::for_request(&mut bound, now(), local(), session()).unwrap();
    (prepared, bound)
}

#[test]
fn shows_the_terms_of_each_type_of_adr_0053() {
    for (intent, terms) in [
        (
            Intent::CallCheck(CallChannel::Video),
            ReviewTerms::CallCheck(CallChannel::Video),
        ),
        (
            Intent::PaymentOpinion(opinion()),
            ReviewTerms::PaymentOpinion(opinion()),
        ),
        (
            Intent::DetailsConfirmation(phone()),
            ReviewTerms::DetailsConfirmation(phone()),
        ),
    ] {
        let (prepared, _) = prepare(SignedRequest {
            request: request(intent),
            ..object()
        });
        assert_eq!(prepared.review().terms, terms);
    }
}

fn claim_object() -> SignedRequest {
    SignedRequest {
        request: request(Intent::ClaimConfirmation(claim_intent())),
        ..object()
    }
}

#[test]
fn binds_the_token_to_the_checked_request() {
    let (prepared, bound) = prepare(object());
    let token = prepared.token();
    let signed = &bound.get().request;
    assert_eq!(token.operation_id, session().operation_id);
    assert_eq!(token.session_generation, session().session_generation);
    assert_eq!(
        token.cancellation_generation,
        session().cancellation_generation
    );
    assert_eq!(
        token.immutable_payload_hash,
        PayloadHash::from_bytes(*bound.hash().as_bytes())
    );
    assert_eq!(token.policy_version, signed.request_policy_version);
    assert_eq!(token.device_epoch, bound.responder().epoch);
}

#[test]
fn takes_the_terms_and_the_facts_from_the_signed_request() {
    let (prepared, bound) = prepare(object());
    let review = prepared.review();
    let signed = &bound.get().request;
    assert_eq!(review.terms, ReviewTerms::ContactCheck);
    assert_eq!(review.freshness, signed.freshness);
    assert_eq!(review.expires_at, signed.expires_at);
    assert_eq!(review.decisions, signed.allowed_decisions);
    assert_eq!(review.requester, local().requester);
    assert_eq!(review.requester_device, local().requester_device);
    assert_eq!(review.requester_trust, TrustState::Unverified);
    assert_eq!(review.key_data, KeyDataStatus::NotCurrent);
    assert_eq!(review.authorization_prompts.get(), 2);
    assert!(!review.first_approval_committed);
    assert!(review.trusted_confirmation_required);
}

#[test]
fn keeps_the_exact_claim_and_formats_it_in_rust() {
    let (prepared, _) = prepare(claim_object());
    let ReviewTerms::ClaimConfirmation(claim) = &prepared.review().terms else {
        panic!("expected a claim");
    };
    assert_eq!(claim, &claim_intent().claim);
    assert_eq!(claim.amount_text(), "500.00\u{a0}GEL");
    assert_eq!(claim.payee_name.as_str(), "Nino Beridze");
}

#[test]
fn a_different_request_gives_a_different_payload_hash() {
    let (contact, _) = prepare(object());
    let (claim, _) = prepare(claim_object());
    assert_ne!(
        contact.token().immutable_payload_hash,
        claim.token().immutable_payload_hash
    );
}

#[test]
fn accepts_only_a_permitted_decision_of_the_same_operation() {
    let (prepared, bound) = prepare(object());
    let id = session().operation_id;
    for decision in [Decision::Approve, Decision::Decline] {
        let permitted = bound.get().request.allowed_decisions.contains(decision);
        assert_eq!(prepared.select(id, decision).is_ok(), permitted);
    }
    let other = OperationId::from_bytes([0x5b; 32]);
    assert!(prepared.select(other, Decision::Decline).is_err());
}

#[test]
fn rejects_a_claim_whose_payer_is_not_the_requester() {
    let (mut bound, _, _) = exchange(signed_fields(claim_object()));
    let other = LocalReview {
        requester_member: MemberReference::from_bytes([0x89; 32]),
        ..local()
    };
    assert_eq!(
        PreparedApproval::for_request(&mut bound, now(), other, session()),
        Err(ErrorCategory::InvalidEvidence)
    );
}

#[test]
fn gives_no_review_after_the_deadline() {
    let (mut bound, _, _) = exchange(signed_fields(object()));
    let start = now();
    let late = LocalTime {
        utc: UtcTime::from_unix_epoch(bound.get().request.expires_at.since_unix_epoch()),
        elapsed: MonotonicTime::from_origin(
            start
                .elapsed
                .since_origin()
                .checked_add(core::time::Duration::from_secs(301))
                .unwrap(),
        ),
        boot: start.boot,
    };
    assert_eq!(
        PreparedApproval::for_request(&mut bound, late, local(), session()),
        Err(ErrorCategory::StaleState)
    );
}
