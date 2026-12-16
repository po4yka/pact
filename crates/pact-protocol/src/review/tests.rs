// SPDX-License-Identifier: MPL-2.0

use core::time::Duration;

use pact_types::{
    CancellationGeneration, DeviceEpoch, ErrorCategory, OperationId, OperationToken, PayloadHash,
    PolicyVersion, SessionGeneration, UtcTime,
};

use super::{
    AuthorizationPrompts, Decision, FreshnessProfile, KeyDataStatus, PaymentClaim,
    PermittedDecisions, PreparedApproval, Review, ReviewTerms, TrustState,
};
use crate::money::{Amount, Currency, FormattingRules};
use crate::payment::{BankAccount, PaymentDetails};
use crate::text::CriticalText;

fn token() -> OperationToken {
    OperationToken {
        operation_id: OperationId::from_bytes([1; 32]),
        session_generation: SessionGeneration::new(1),
        device_epoch: DeviceEpoch::new(1),
        policy_version: PolicyVersion::new(1),
        immutable_payload_hash: PayloadHash::from_bytes([2; 64]),
        cancellation_generation: CancellationGeneration::new(0),
    }
}

fn claim() -> PaymentClaim {
    let rules = FormattingRules::V1;
    PaymentClaim {
        amount: Amount::new(50_000, Currency::from_code("GEL", rules).unwrap()).unwrap(),
        rules,
        payee_name: CriticalText::new("Nino Beridze".to_owned()).unwrap(),
        payment_details: PaymentDetails::BankAccount(
            BankAccount::new("GE29NB0000000101904917".to_owned()).unwrap(),
        ),
        purpose: CriticalText::new("Rent for December".to_owned()).unwrap(),
    }
}

fn prepared(decisions: &[Decision]) -> PreparedApproval {
    PreparedApproval::new(
        token(),
        Review {
            requester: CriticalText::new("Mother".to_owned()).unwrap(),
            requester_device: CriticalText::new("Mother phone".to_owned()).unwrap(),
            requester_trust: TrustState::Verified,
            terms: ReviewTerms::ClaimConfirmation(claim()),
            freshness: FreshnessProfile::Interactive,
            expires_at: UtcTime::from_unix_epoch(Duration::from_secs(1_796_000_000)),
            key_data: KeyDataStatus::Current,
            decisions: PermittedDecisions::new(decisions).unwrap(),
            authorization_prompts: AuthorizationPrompts::new(2).unwrap(),
            first_approval_committed: false,
            trusted_confirmation_required: false,
        },
    )
}

#[test]
fn permitted_decisions_keep_a_fixed_order() {
    let cases: [(&[Decision], &[Decision]); 4] = [
        (&[Decision::Approve], &[Decision::Approve]),
        (&[Decision::Decline], &[Decision::Decline]),
        (
            &[Decision::Approve, Decision::Decline],
            &[Decision::Approve, Decision::Decline],
        ),
        (
            &[Decision::Decline, Decision::Approve],
            &[Decision::Approve, Decision::Decline],
        ),
    ];
    for (input, expected) in cases {
        let set = PermittedDecisions::new(input).unwrap();
        assert_eq!(set.iter().collect::<Vec<_>>(), expected);
        for decision in [Decision::Approve, Decision::Decline] {
            assert_eq!(set.contains(decision), input.contains(&decision));
        }
    }
}

#[test]
fn permitted_decisions_reject_an_empty_or_repeated_list() {
    let cases: [&[Decision]; 4] = [
        &[],
        &[Decision::Approve, Decision::Approve],
        &[Decision::Decline, Decision::Decline],
        &[Decision::Approve, Decision::Decline, Decision::Approve],
    ];
    for input in cases {
        assert_eq!(
            PermittedDecisions::new(input),
            Err(ErrorCategory::MalformedInput)
        );
    }
}

#[test]
fn authorization_prompts_are_one_or_two() {
    assert_eq!(AuthorizationPrompts::new(1).unwrap().get(), 1);
    assert_eq!(AuthorizationPrompts::new(2).unwrap().get(), 2);
    assert_eq!(
        AuthorizationPrompts::new(0),
        Err(ErrorCategory::MalformedInput)
    );
    assert_eq!(
        AuthorizationPrompts::new(3),
        Err(ErrorCategory::MalformedInput)
    );
}

#[test]
fn select_accepts_a_permitted_decision_of_the_operation() {
    let approval = prepared(&[Decision::Approve, Decision::Decline]);
    let id = approval.operation_id();
    assert_eq!(
        approval.select(id, Decision::Approve),
        Ok(Decision::Approve)
    );
    assert_eq!(
        approval.select(id, Decision::Decline),
        Ok(Decision::Decline)
    );
}

#[test]
fn select_rejects_a_decision_that_is_not_permitted() {
    let approval = prepared(&[Decision::Decline]);
    let id = approval.operation_id();
    assert_eq!(
        approval.select(id, Decision::Approve),
        Err(ErrorCategory::MalformedInput)
    );
    assert_eq!(
        approval.select(id, Decision::Decline),
        Ok(Decision::Decline)
    );
}

#[test]
fn select_rejects_a_different_operation() {
    let approval = prepared(&[Decision::Approve, Decision::Decline]);
    let other = OperationId::from_bytes([9; 32]);
    for decision in [Decision::Approve, Decision::Decline] {
        assert_eq!(
            approval.select(other, decision),
            Err(ErrorCategory::StaleState)
        );
    }
}

#[test]
fn the_model_keeps_its_token_and_terms() {
    let approval = prepared(&[Decision::Approve]);
    assert_eq!(approval.token(), &token());
    let ReviewTerms::ClaimConfirmation(claim) = &approval.review().terms else {
        panic!("expected a claim confirmation");
    };
    assert_eq!(claim.amount_text(), "500.00\u{00A0}GEL");
}
