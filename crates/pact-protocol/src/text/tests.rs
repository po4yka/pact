// SPDX-License-Identifier: MPL-2.0

use pact_types::ErrorCategory;

use super::CriticalText;

#[test]
fn keeps_the_exact_text() {
    for text in ["Nino", "Нино Беридзе", "Rent for December", "a  b", "ქ"] {
        let checked = CriticalText::new(text.to_owned()).unwrap();
        assert_eq!(checked.as_str(), text);
    }
}

#[test]
fn accepts_the_length_limit() {
    let text = "a".repeat(CriticalText::MAX_LEN);
    assert!(CriticalText::new(text).is_ok());
}

#[test]
fn rejects_malformed_text() {
    let long = "a".repeat(CriticalText::MAX_LEN + 1);
    // A two-byte character that ends past the limit.
    let long_multibyte = format!("{}é", "a".repeat(CriticalText::MAX_LEN - 1));
    let cases = [
        String::new(),
        " ".to_owned(),
        "\u{00A0}\u{2003}".to_owned(),
        long,
        long_multibyte,
        "a\nb".to_owned(),
        "a\tb".to_owned(),
        "a\u{0}b".to_owned(),
        "a\u{7F}b".to_owned(),
        "a\u{85}b".to_owned(),
        "a\u{061C}b".to_owned(),
        "a\u{200E}b".to_owned(),
        "a\u{200F}b".to_owned(),
        "a\u{2028}b".to_owned(),
        "a\u{2029}b".to_owned(),
        "a\u{202A}b".to_owned(),
        "a\u{202E}b".to_owned(),
        "a\u{2066}b".to_owned(),
        "a\u{2069}b".to_owned(),
    ];
    for text in cases {
        assert_eq!(CriticalText::new(text), Err(ErrorCategory::MalformedInput));
    }
}

#[test]
fn debug_output_has_no_text() {
    let text = CriticalText::new("secret purpose".to_owned()).unwrap();
    assert_eq!(format!("{text:?}"), "CriticalText(..)");
}
