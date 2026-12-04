// SPDX-License-Identifier: MPL-2.0

use pact_types::ErrorCategory;

use super::iso4217::CURRENCIES;
use super::{Amount, Currency, FormattingRules};

const V1: FormattingRules = FormattingRules::V1;

fn amount(minor: u64, code: &str) -> String {
    Amount::new(minor, Currency::from_code(code, V1).unwrap())
        .unwrap()
        .format(V1)
}

#[test]
fn formats_the_examples_of_the_design() {
    // docs/DESIGN.md §6.1.
    assert_eq!(amount(50_000, "GEL"), "500.00\u{00A0}GEL");
    assert_eq!(amount(100_000, "GEL"), "1000.00\u{00A0}GEL");
    assert_eq!(amount(2_500_000, "GEL"), "25\u{202F}000.00\u{00A0}GEL");
    assert_eq!(amount(1_500, "JPY"), "1500\u{00A0}JPY");
    assert_eq!(amount(12_500, "KWD"), "12.500\u{00A0}KWD");
}

#[test]
fn formats_the_edges() {
    assert_eq!(amount(5, "GEL"), "0.05\u{00A0}GEL");
    assert_eq!(amount(999_999, "GEL"), "9999.99\u{00A0}GEL");
    assert_eq!(amount(1_000_000, "GEL"), "10\u{202F}000.00\u{00A0}GEL");
    assert_eq!(amount(12_345, "JPY"), "12\u{202F}345\u{00A0}JPY");
    assert_eq!(
        amount(123_456_789, "JPY"),
        "123\u{202F}456\u{202F}789\u{00A0}JPY"
    );
    assert_eq!(
        amount(1_234_567_890_123, "CLF"),
        "123\u{202F}456\u{202F}789.0123\u{00A0}CLF"
    );
    assert_eq!(
        amount(u64::MAX, "USD"),
        "184\u{202F}467\u{202F}440\u{202F}737\u{202F}095\u{202F}516.15\u{00A0}USD"
    );
    assert_eq!(
        amount(u64::MAX, "JPY"),
        "18\u{202F}446\u{202F}744\u{202F}073\u{202F}709\u{202F}551\u{202F}615\u{00A0}JPY"
    );
}

#[test]
fn rejects_a_currency_without_a_minor_unit() {
    for code in ["XAU", "XAG", "XDR", "XTS", "XXX"] {
        assert_eq!(
            Currency::from_code(code, V1),
            Err(ErrorCategory::UnsupportedCapability)
        );
    }
}

#[test]
fn rejects_an_unknown_code() {
    for code in [
        "", "gel", "Gel", "GE", "GELL", "AAA", "ZZZ", "HRK", " GEL", "GEL\u{0}",
    ] {
        assert_eq!(
            Currency::from_code(code, V1),
            Err(ErrorCategory::MalformedInput)
        );
    }
}

#[test]
fn the_table_is_sorted_and_well_formed() {
    assert!(CURRENCIES.windows(2).all(|pair| pair[0].0 < pair[1].0));
    for (code, minor_unit) in CURRENCIES {
        assert_eq!(code.len(), 3);
        assert!(code.bytes().all(|byte| byte.is_ascii_uppercase()));
        assert!(minor_unit.is_none_or(|unit| unit <= 4));
        let currency = Currency::from_code(code, V1);
        match minor_unit {
            Some(unit) => assert_eq!(currency.unwrap().minor_unit(), unit),
            None => assert_eq!(currency, Err(ErrorCategory::UnsupportedCapability)),
        }
    }
}

#[test]
fn the_table_has_the_reference_minor_units() {
    for (code, unit) in [
        ("GEL", 2),
        ("EUR", 2),
        ("RUB", 2),
        ("USD", 2),
        ("JPY", 0),
        ("KWD", 3),
    ] {
        assert_eq!(Currency::from_code(code, V1).unwrap().minor_unit(), unit);
    }
}

#[test]
fn debug_output_has_no_amount() {
    let amount = Amount::new(50_000, Currency::from_code("GEL", V1).unwrap()).unwrap();
    assert_eq!(format!("{amount:?}"), "Amount(..)");
}

#[test]
fn rejects_an_amount_of_zero() {
    let currency = Currency::from_code("GEL", V1).unwrap();
    assert_eq!(Amount::new(0, currency), Err(ErrorCategory::MalformedInput));
    assert_eq!(
        Amount::new(1, currency).map(|a| a.format(V1)),
        Ok("0.01\u{00A0}GEL".to_owned())
    );
}
