// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use super::*;

#[test]
fn each_category_has_a_distinct_name() {
    for (index, category) in ErrorCategory::ALL.iter().enumerate() {
        assert_eq!(category.to_string(), category.as_str());
        for other in &ErrorCategory::ALL[index + 1..] {
            assert_ne!(category.as_str(), other.as_str());
        }
    }
}

#[test]
fn the_names_are_the_terms_of_the_specification() {
    let names = ErrorCategory::ALL.map(ErrorCategory::as_str);
    assert_eq!(
        names,
        [
            "unsupported capability",
            "locked",
            "cancelled",
            "invalid evidence",
            "stale state",
            "storage failure",
            "malformed input",
            "internal failure",
            "outcome unknown",
        ]
    );
}

#[test]
fn a_length_error_is_malformed_input() {
    let error = LengthError::new(32, 31);
    assert_eq!(error.expected(), 32);
    assert_eq!(error.actual(), 31);
    assert_eq!(error.to_string(), "expected 32 bytes, found 31 bytes");
    assert_eq!(ErrorCategory::from(error), ErrorCategory::MalformedInput);
}
