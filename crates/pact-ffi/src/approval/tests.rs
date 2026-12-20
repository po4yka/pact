// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::{PaymentDetails, core_info};

fn draft() -> PaymentDraft {
    PaymentDraft {
        amount: "25000,3".to_owned(),
        currency: "GEL".to_owned(),
        beneficiary: "Nino Beridze".to_owned(),
        account: "GE29Nb0000000101904917".to_owned(),
        purpose: "Rent for December".to_owned(),
    }
}

#[test]
fn release_preview_preserves_terms_and_redacts_debug_output() {
    let input = draft();
    assert_eq!(format!("{input:?}"), "PaymentDraft(..)");
    let terms = payment_preview(input.clone()).unwrap();
    assert_eq!(terms.amount, "25\u{202f}000.30\u{a0}GEL");
    assert_eq!(terms.currency_code, input.currency);
    assert_eq!(terms.payee_name, input.beneficiary);
    assert_eq!(terms.purpose, input.purpose);
    assert_eq!(
        terms.payment_details,
        PaymentDetails::BankAccount {
            grouped: "GE29 Nb00 0000 0101 9049 17".to_owned(),
        }
    );
    assert_eq!(format!("{terms:?}"), "PaymentClaim(..)");
}

#[test]
fn release_preview_reports_typed_errors_without_echoing_the_input() {
    for invalid in [
        PaymentDraft {
            amount: "5.123".to_owned(),
            ..draft()
        },
        PaymentDraft {
            account: "bad account".to_owned(),
            ..draft()
        },
        PaymentDraft {
            purpose: "bad\u{202e}text".to_owned(),
            ..draft()
        },
        PaymentDraft {
            beneficiary: String::new(),
            ..draft()
        },
    ] {
        assert_eq!(payment_preview(invalid), Err(PactError::MalformedInput));
    }
    let unsupported = PaymentDraft {
        currency: "XAU".to_owned(),
        ..draft()
    };
    assert_eq!(
        payment_preview(unsupported),
        Err(PactError::UnsupportedCapability)
    );
}

#[test]
fn field_errors_match_the_canonical_payment_parser() {
    assert_eq!(invalid_payment_field(draft()), Ok(None));
    for (field, value) in [
        (PaymentField::Currency, "XAU"),
        (PaymentField::Currency, "gel"),
        (PaymentField::Amount, "0"),
        (PaymentField::Amount, "5.001"),
        (PaymentField::Amount, "184467440737095516.16"),
        (PaymentField::Beneficiary, ""),
        (PaymentField::Account, "AB 99"),
        (PaymentField::Purpose, "bad\u{202e}text"),
    ] {
        let mut input = draft();
        let slot = match field {
            PaymentField::Currency => &mut input.currency,
            PaymentField::Amount => &mut input.amount,
            PaymentField::Beneficiary => &mut input.beneficiary,
            PaymentField::Account => &mut input.account,
            PaymentField::Purpose => &mut input.purpose,
        };
        *slot = value.to_owned();
        assert!(payment_preview(input.clone()).is_err());
        assert_eq!(invalid_payment_field(input), Ok(Some(field)));
    }
}

#[test]
fn a_local_preview_cannot_admit_production_exchange() {
    let before = release_approval_policy().unwrap();
    assert!(!before.can_exchange);
    assert_eq!(before.blocking_profiles, core_info().unwrap().profiles);
    assert_eq!(before.terms_days, 90);
    payment_preview(draft()).unwrap();
    assert_eq!(release_approval_policy().unwrap(), before);
}

#[cfg(feature = "trial")]
#[test]
fn both_builds_format_identical_terms() {
    let input = draft();
    let terms = payment_preview(input.clone()).unwrap();
    let trial = pact_trial::trial_payment_preview(pact_trial::TrialPayment {
        amount: input.amount,
        currency: input.currency,
        beneficiary: input.beneficiary,
        account: input.account,
        purpose: input.purpose,
    })
    .unwrap();
    let PaymentDetails::BankAccount { grouped } = terms.payment_details;
    assert_eq!(terms.amount, trial.amount);
    assert_eq!(terms.currency_code, trial.currency);
    assert_eq!(terms.payee_name, trial.beneficiary);
    assert_eq!(grouped, trial.account);
    assert_eq!(terms.purpose, trial.purpose);
    assert!(!release_approval_policy().unwrap().can_exchange);
}
