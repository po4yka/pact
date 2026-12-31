// SPDX-License-Identifier: MPL-2.0

use core::time::Duration;
use std::time::SystemTime;

use pact_protocol::{
    Amount, AuthorizationPrompts, BankAccount, CriticalText, Currency, FormattingRules,
    PaymentClaim as CoreClaim, PaymentDetails as CoreDetails, PermittedDecisions, Review,
    ReviewTerms as CoreTerms,
};
use pact_types::{
    CancellationGeneration, DeviceEpoch, OperationId, OperationToken, PayloadHash, PolicyVersion,
    SessionGeneration, UtcTime,
};

use super::{
    ContactDetail, Decision, FreshnessProfile, KeyDataStatus, PaymentClaim, PaymentDetails,
    PreparedApproval, PreparedOperationId, ReviewTerms, TrustState,
};

const EXPIRES: Duration = Duration::from_secs(1_796_000_000);

fn text(value: &str) -> CriticalText {
    CriticalText::new(value.to_owned()).unwrap()
}

fn core(
    terms: CoreTerms,
    decisions: &[pact_protocol::Decision],
) -> pact_protocol::PreparedApproval {
    let token = OperationToken {
        operation_id: OperationId::from_bytes([7; 32]),
        session_generation: SessionGeneration::new(1),
        device_epoch: DeviceEpoch::new(1),
        policy_version: PolicyVersion::new(1),
        immutable_payload_hash: PayloadHash::from_bytes([2; 64]),
        cancellation_generation: CancellationGeneration::new(0),
    };
    pact_protocol::PreparedApproval::new(
        token,
        Review {
            requester: text("Mother"),
            requester_device: text("Mother phone"),
            requester_trust: pact_protocol::TrustState::ChangePending,
            terms,
            freshness: pact_protocol::FreshnessProfile::Deferred,
            expires_at: UtcTime::from_unix_epoch(EXPIRES),
            key_data: pact_protocol::KeyDataStatus::NotCurrent,
            decisions: PermittedDecisions::new(decisions).unwrap(),
            authorization_prompts: AuthorizationPrompts::new(2).unwrap(),
            first_approval_committed: true,
            trusted_confirmation_required: false,
        },
    )
}

#[test]
fn converts_a_claim_confirmation_with_formatted_terms() {
    let rules = FormattingRules::V1;
    let claim = CoreClaim {
        amount: Amount::new(2_500_000, Currency::from_code("GEL", rules).unwrap()).unwrap(),
        rules,
        payee_name: text("Nino Beridze"),
        payment_details: CoreDetails::BankAccount(
            BankAccount::new("GE29NB0000000101904917".to_owned()).unwrap(),
        ),
        purpose: text("Rent for December"),
    };
    let decisions = [
        pact_protocol::Decision::Decline,
        pact_protocol::Decision::Approve,
    ];
    let approval =
        PreparedApproval::try_from(&core(CoreTerms::ClaimConfirmation(claim), &decisions)).unwrap();

    let expected = PreparedApproval {
        operation_id: PreparedOperationId { bytes: vec![7; 32] },
        requester: "Mother".to_owned(),
        requester_device: "Mother phone".to_owned(),
        requester_trust: TrustState::ChangePending,
        terms: ReviewTerms::ClaimConfirmation {
            claim: PaymentClaim {
                amount: "25\u{202F}000.00\u{00A0}GEL".to_owned(),
                currency_code: "GEL".to_owned(),
                payee_name: "Nino Beridze".to_owned(),
                payment_details: PaymentDetails::BankAccount {
                    grouped: "GE29 NB00 0000 0101 9049 17".to_owned(),
                },
                purpose: "Rent for December".to_owned(),
            },
        },
        freshness: FreshnessProfile::Deferred,
        expires_at: SystemTime::UNIX_EPOCH + EXPIRES,
        key_data: KeyDataStatus::NotCurrent,
        permitted_decisions: vec![Decision::Approve, Decision::Decline],
        authorization_prompts: 2,
        first_approval_committed: true,
        trusted_confirmation_required: false,
    };
    assert_eq!(approval, expected);
}

const ACCOUNT: &str = "GE29NB0000000101904917";
const GROUPED: &str = "GE29 NB00 0000 0101 9049 17";

fn terms(core_terms: CoreTerms) -> ReviewTerms {
    let decisions = [pact_protocol::Decision::Decline];
    PreparedApproval::try_from(&core(core_terms, &decisions))
        .unwrap()
        .terms
}

fn opinion() -> pact_protocol::PaymentOpinion {
    let rules = FormattingRules::V1;
    pact_protocol::PaymentOpinion {
        claim: CoreClaim {
            amount: Amount::new(50_000, Currency::from_code("GEL", rules).unwrap()).unwrap(),
            rules,
            payee_name: text("Nino Beridze"),
            payment_details: CoreDetails::BankAccount(
                BankAccount::new(ACCOUNT.to_owned()).unwrap(),
            ),
            purpose: text("Rent"),
        },
        claimed_requester: text("A bank officer"),
    }
}

#[test]
fn converts_the_details_and_the_opinion_with_formatted_terms() {
    let account = || BankAccount::new(ACCOUNT.to_owned()).unwrap();
    let grouped = GROUPED.to_owned();

    let detail = terms(CoreTerms::DetailsConfirmation(
        pact_protocol::ContactDetail::BankAccount(account()),
    ));
    assert_eq!(
        detail,
        ReviewTerms::DetailsConfirmation {
            detail: ContactDetail::BankAccount {
                grouped: grouped.clone(),
            },
        }
    );
    let number = pact_protocol::PhoneNumber::new("+995555000111".to_owned()).unwrap();
    let phone = terms(CoreTerms::DetailsConfirmation(
        pact_protocol::ContactDetail::PhoneNumber(number),
    ));
    assert_eq!(
        phone,
        ReviewTerms::DetailsConfirmation {
            detail: ContactDetail::PhoneNumber {
                number: "+995555000111".to_owned(),
            },
        }
    );
    let shown = terms(CoreTerms::PaymentOpinion(opinion()));
    assert_eq!(
        shown,
        ReviewTerms::PaymentOpinion {
            claim: PaymentClaim {
                amount: "500.00\u{00A0}GEL".to_owned(),
                currency_code: "GEL".to_owned(),
                payee_name: "Nino Beridze".to_owned(),
                payment_details: PaymentDetails::BankAccount { grouped },
                purpose: "Rent".to_owned(),
            },
            claimed_requester: "A bank officer".to_owned(),
        }
    );
    for terms in [detail, phone, shown] {
        let debug = format!("{terms:?}");
        for value in ["GE29", "+995", "Nino", "bank officer"] {
            assert!(!debug.contains(value), "{debug}");
        }
    }
}

#[test]
fn converts_a_contact_check() {
    let approval = PreparedApproval::try_from(&core(
        CoreTerms::ContactCheck,
        &[pact_protocol::Decision::Decline],
    ))
    .unwrap();
    assert_eq!(approval.terms, ReviewTerms::ContactCheck);
    assert_eq!(approval.permitted_decisions, vec![Decision::Decline]);
}

#[test]
fn debug_output_has_no_terms() {
    let claim = PaymentClaim {
        amount: "500.00\u{00A0}GEL".to_owned(),
        currency_code: "GEL".to_owned(),
        payee_name: "Nino Beridze".to_owned(),
        payment_details: PaymentDetails::BankAccount {
            grouped: "GE29 NB00".to_owned(),
        },
        purpose: "Rent".to_owned(),
    };
    let terms = ReviewTerms::ClaimConfirmation { claim };
    assert_eq!(
        format!("{terms:?}"),
        "ClaimConfirmation { claim: PaymentClaim(..) }"
    );
    let approval = PreparedApproval::try_from(&core(
        pact_protocol::ReviewTerms::ContactCheck,
        &[pact_protocol::Decision::Decline],
    ))
    .unwrap();
    assert_eq!(format!("{approval:?}"), "PreparedApproval(..)");
}

#[test]
fn keeps_each_trust_state() {
    let states = [
        (
            pact_protocol::TrustState::Unverified,
            TrustState::Unverified,
        ),
        (pact_protocol::TrustState::Verified, TrustState::Verified),
        (
            pact_protocol::TrustState::ChangePending,
            TrustState::ChangePending,
        ),
        (pact_protocol::TrustState::Stale, TrustState::Stale),
        (pact_protocol::TrustState::Suspended, TrustState::Suspended),
        (pact_protocol::TrustState::Revoked, TrustState::Revoked),
        (
            pact_protocol::TrustState::RecoveryPending,
            TrustState::RecoveryPending,
        ),
    ];
    for (core, ffi) in states {
        assert_eq!(TrustState::from(core), ffi);
    }
}

#[test]
fn release_mapping_refuses_trial_proposals() {
    let proposal = CoreTerms::DeviceAdmission(pact_protocol::DeviceTarget {
        device: pact_types::DeviceId::from_bytes([1; 32]),
        bundle: pact_types::KeyBundleHash::from_bytes([2; 64]),
    });
    let prepared = core(proposal, &[pact_protocol::Decision::Approve]);
    assert_eq!(
        PreparedApproval::try_from(&prepared),
        Err(crate::PactError::UnsupportedCapability)
    );
}
