// SPDX-License-Identifier: MPL-2.0

use pact_ffi::{PactError, PaymentDetails, PaymentDraft, payment_preview};
use pact_test_vectors::{DEADLINES, PAYMENTS, rows};
use pact_trust::Reading;

#[test]
fn validate_the_corpus_before_comparing_results() {
    assert_eq!(rows::<2>("# comment"), Err(0));
    assert_eq!(rows::<2>("one|two\nmissing"), Err(2));
    assert_eq!(rows::<2>("extra|field|here"), Err(1));
    assert_eq!(rows::<2>("| "), Ok(vec![["", " "]]));
}

#[test]
fn payment_terms_match_the_native_clients() {
    let cases = rows::<8>(PAYMENTS).unwrap();
    for [
        amount,
        currency,
        beneficiary,
        account,
        purpose,
        outcome,
        display,
        grouped,
    ] in cases
    {
        let preview = payment_preview(PaymentDraft {
            amount: amount.into(),
            currency: currency.into(),
            beneficiary: beneficiary.into(),
            account: account.into(),
            purpose: purpose.into(),
        });
        if outcome != "ok" {
            let error = match outcome {
                "malformed" => PactError::MalformedInput,
                "unsupported" => PactError::UnsupportedCapability,
                _ => unreachable!("unknown outcome"),
            };
            assert_eq!(preview, Err(error));
            assert_eq!((display, grouped), ("", ""));
            continue;
        }
        let claim = preview.unwrap();
        assert_eq!(claim.amount, display);
        assert_eq!(claim.currency_code, currency);
        assert_eq!(claim.payee_name, beneficiary);
        assert_eq!(claim.purpose, purpose);
        let PaymentDetails::BankAccount { grouped: formatted } = claim.payment_details;
        assert_eq!(formatted, grouped);
    }
}

#[test]
fn the_core_stops_at_the_deadline_shown_by_both_clients() {
    let start = Reading {
        utc: 0,
        elapsed: 0,
        boot: [1; 32],
    };
    for [elapsed, allowed, label] in rows::<3>(DEADLINES).unwrap() {
        let elapsed = elapsed.parse().unwrap();
        let now = Reading {
            utc: elapsed,
            elapsed,
            ..start
        };
        let allowed = allowed.parse::<bool>().unwrap();
        assert_eq!(start.permits(now, 300_000), allowed);
        assert_eq!(!allowed, label == "The request expired");
    }
}
