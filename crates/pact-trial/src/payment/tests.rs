// SPDX-License-Identifier: MPL-2.0

use super::*;

fn draft(amount: &str, currency: &str) -> TrialPayment {
    TrialPayment {
        amount: amount.to_owned(),
        currency: currency.to_owned(),
        beneficiary: "Иван Иванов".to_owned(),
        account: "Ge12ab345".to_owned(),
        purpose: "Book 35".to_owned(),
    }
}

#[test]
fn review_uses_the_currency_scale_without_rounding() {
    for (raw, code, minor, canonical, formatted) in [
        ("0,01", "GEL", 1, "0.01", "0.01\u{a0}GEL"),
        (
            "25000",
            "GEL",
            2_500_000,
            "25000.00",
            "25\u{202f}000.00\u{a0}GEL",
        ),
        ("12.5", "KWD", 12_500, "12.500", "12.500\u{a0}KWD"),
        ("1500", "JPY", 1500, "1500", "1500\u{a0}JPY"),
        ("0.0001", "CLF", 1, "0.0001", "0.0001\u{a0}CLF"),
        (
            "184467440737095516.15",
            "USD",
            u64::MAX,
            "184467440737095516.15",
            "184\u{202f}467\u{202f}440\u{202f}737\u{202f}095\u{202f}516.15\u{a0}USD",
        ),
    ] {
        let input = draft(raw, code);
        let claim = input.claim().unwrap();
        assert_eq!(claim.amount.minor(), minor);
        let restored = TrialPayment::from(&claim);
        assert_eq!(restored.amount, canonical);
        assert_eq!(restored.claim().unwrap(), claim);
        let review = trial_payment_preview(input.clone()).unwrap();
        assert_eq!(review.amount, formatted);
        assert_eq!(review.currency, code);
        assert_eq!(review.account, "Ge12 ab34 5");
        assert_eq!(review.beneficiary, input.beneficiary);
        assert_eq!(review.purpose, input.purpose);
        assert!(review.claim().is_err());
        assert_eq!(format!("{review:?}"), "TrialPayment(..)");
    }
}

#[test]
fn rejects_ambiguous_malformed_and_out_of_range_amounts() {
    for raw in [
        "",
        "0",
        "0.00",
        "00.1",
        "-1",
        "+1",
        " 1",
        "1 ",
        "1_2",
        "1e2",
        "1.",
        ",1",
        "1,2.3",
        "1.000",
        "1,000",
        "1.2x",
        "1\u{202f}000",
        "١",
        "184467440737095516.16",
        "1000000000000000000000",
    ] {
        assert_eq!(draft(raw, "USD").claim().unwrap_err(), Rejected, "{raw}");
    }
    assert_eq!(draft("1.0", "JPY").claim().unwrap_err(), Rejected);
    for code in ["", "usd", "ZZZ", "XAU", "USD "] {
        assert_eq!(draft("1", code).claim().unwrap_err(), Rejected);
    }
}

#[test]
fn rejects_ambiguous_or_oversize_terms() {
    let valid = draft("1", "GEL");
    for account in ["", "AB 123", "AB-123", "AБ123", &"X".repeat(35)] {
        let mut input = valid.clone();
        input.account = account.to_owned();
        assert_eq!(trial_payment_preview(input).unwrap_err(), Rejected);
    }
    for invalid in ["", "   ", "A\u{202e}B", "x\ny", &"я".repeat(2049)] {
        let mut input = valid.clone();
        input.beneficiary = invalid.to_owned();
        assert_eq!(trial_payment_preview(input).unwrap_err(), Rejected);
        let mut input = valid.clone();
        input.purpose = invalid.to_owned();
        assert_eq!(trial_payment_preview(input).unwrap_err(), Rejected);
    }
}
