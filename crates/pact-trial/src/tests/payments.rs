// SPDX-License-Identifier: MPL-2.0

use super::{TrialDecision, TrialError, TrialFactSubject, TrialStep, flow, log_of};
use crate::{
    TrialExchange, TrialIntentKind, TrialPayment, TrialReviewTerms, capsule, signer::local_time,
    trial_payment_preview,
};
use pact_protocol::{Intent, SignedRequest, binding::Direction};

fn payment(amount: &str) -> TrialPayment {
    TrialPayment {
        amount: amount.to_owned(),
        currency: "GEL".to_owned(),
        beneficiary: "Anna".to_owned(),
        account: "GE123456789".to_owned(),
        purpose: "Order 58".to_owned(),
    }
}

#[test]
fn approval_and_decline_bind_the_full_payment_request() {
    let f = flow(2);
    for (sender, receiver, decision) in [
        (&f.a, &f.b, TrialDecision::Approve),
        (&f.b, &f.a, TrialDecision::Decline),
    ] {
        let draft = payment("500,10");
        let preview = trial_payment_preview(draft.clone()).unwrap();
        let packet = sender.request_payment(draft).unwrap();
        let review = receiver.review(packet).unwrap();
        assert_eq!(
            review.terms,
            TrialReviewTerms::ClaimConfirmation { payment: preview }
        );
        let reply = receiver.decide(review.operation_id, decision).unwrap();
        let result = sender.accept(reply).unwrap();
        assert_eq!(result.decision, Some(decision));
        assert!(result.facts.iter().any(|fact| {
            fact.subject
                == TrialFactSubject::Meaning {
                    intent: TrialIntentKind::ClaimConfirmation,
                    decision: Some(decision),
                }
        }));
    }
    assert_eq!(log_of(&f.a_log).len(), 4);
    assert_eq!(log_of(&f.b_log).len(), 4);
}

#[test]
fn invalid_input_does_not_sign_or_close_the_pair() {
    let f = flow(1);
    assert_eq!(
        f.a.request_payment(payment("1.001")).unwrap_err(),
        TrialError::Rejected
    );
    assert_eq!(log_of(&f.a_log), vec![]);
    assert!(f.a.request_payment(payment("1.01")).is_ok());
}

/// Signs a request as the sender does and returns the capsule content.
pub(super) fn sign_content(
    sender: &TrialExchange,
    signed: &SignedRequest,
) -> crate::error::Result<Vec<u8>> {
    let message = signed.trial_to_be_signed()?;
    let step = TrialStep {
        position: 1,
        total: 1,
    };
    let classic = sender.callback(|n| n.sign_classic(message.clone(), step))?;
    let quantum = sender.callback(|n| n.sign_quantum(message.clone(), step))?;
    capsule::signed(&message, &capsule::raw_signature(&classic)?, &quantum, None)
}

fn other_request(sender: &TrialExchange, wrong_payer: bool) -> Vec<u8> {
    sender
        .run(|session| {
            let pair = session.pairing.ready()?;
            let now = local_time(sender)?;
            let mut signed = pair.request(
                now,
                Intent::ClaimConfirmation(pact_protocol::ClaimIntent {
                    payer: pair.local.member,
                    claim: payment("500.11").claim()?,
                }),
                pact_protocol::FreshnessProfile::Interactive,
            )?;
            if wrong_payer {
                let Intent::ClaimConfirmation(intent) = &mut signed.request.intent else {
                    panic!("missing payment claim")
                };
                intent.payer = pair.peer.member;
            }
            let content = sign_content(sender, &signed)?;
            if wrong_payer {
                assert!(matches!(
                    pair.bind(&content, true, now),
                    Err(TrialError::Rejected)
                ));
            }
            session
                .pairing
                .seal(&pair.route(Direction::Request, true), &content)
        })
        .unwrap()
}

#[test]
fn both_sides_reject_a_signed_claim_with_the_wrong_payer() {
    let f = flow(1);
    let packet = other_request(&f.a, true);
    assert_eq!(f.b.review(packet).unwrap_err(), TrialError::Rejected);
    assert_eq!(log_of(&f.b_log), vec![]);
}

#[test]
fn a_valid_reply_to_another_payment_cannot_approve_the_pending_one() {
    let f = flow(1);
    let _ = f.a.request_payment(payment("500.10")).unwrap();
    let other = other_request(&f.a, false);
    let review = f.b.review(other).unwrap();
    let reply =
        f.b.decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
    let result = f.a.accept(reply).unwrap();
    assert_eq!(result.decision, None);
    assert!(result.headline.is_some());
}
