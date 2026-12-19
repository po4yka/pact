// SPDX-License-Identifier: MPL-2.0

use pact_types::ErrorCategory;

use super::BankAccount;

#[test]
fn groups_four_characters() {
    let cases = [
        ("1", "1"),
        ("1234", "1234"),
        ("12345", "1234 5"),
        ("GE29NB0000000101904917", "GE29 NB00 0000 0101 9049 17"),
        ("ge29nb", "ge29 nb"),
    ];
    for (value, grouped) in cases {
        let account = BankAccount::new(value.to_owned()).unwrap();
        assert_eq!(account.as_str(), value);
        assert_eq!(account.grouped(), grouped);
    }
}

#[test]
fn accepts_the_length_limit() {
    let value = "1".repeat(BankAccount::MAX_LEN);
    assert!(BankAccount::new(value).is_ok());
}

#[test]
fn rejects_malformed_values() {
    let cases = [
        String::new(),
        "1".repeat(BankAccount::MAX_LEN + 1),
        "GE29 NB00".to_owned(),
        "GE29-NB00".to_owned(),
        "GE29\u{00A0}NB00".to_owned(),
        "١٢٣".to_owned(),
        "GE29\u{202E}NB00".to_owned(),
    ];
    for value in cases {
        assert_eq!(BankAccount::new(value), Err(ErrorCategory::MalformedInput));
    }
}

#[test]
fn debug_output_has_no_value() {
    let account = BankAccount::new("GE29NB0000000101904917".to_owned()).unwrap();
    assert_eq!(format!("{account:?}"), "BankAccount(..)");
}

#[test]
fn a_decimal_draft_has_the_exact_wire_amount() {
    for (input, currency, minor) in [
        ("0,01", "GEL", 1),
        ("1", "JPY", 1),
        ("12.5", "KWD", 12_500),
        ("184467440737095516.15", "USD", u64::MAX),
    ] {
        let claim =
            crate::PaymentClaim::from_draft(input, currency, "Anna", "GE99", "Books").unwrap();
        assert_eq!(claim.amount.minor(), minor);
    }
}

#[test]
fn a_decimal_draft_never_rounds_or_wraps() {
    for (input, currency) in [
        ("0", "GEL"),
        ("1.0", "JPY"),
        ("1,000", "USD"),
        ("184467440737095516.16", "USD"),
        ("18446744073709551616", "JPY"),
    ] {
        assert_eq!(
            crate::PaymentClaim::from_draft(input, currency, "Anna", "GE99", "Books"),
            Err(ErrorCategory::MalformedInput)
        );
    }
}
