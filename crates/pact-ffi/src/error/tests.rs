// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use super::*;

#[test]
fn each_category_maps_to_one_error_and_back() {
    for category in ErrorCategory::ALL {
        let error = PactError::from(category);
        assert_eq!(error.category(), category);
        assert_eq!(error.to_string(), category.as_str());
    }
}

#[test]
fn the_mapping_keeps_the_meaning_of_each_category() {
    assert_eq!(
        PactError::from(ErrorCategory::UnsupportedCapability),
        PactError::UnsupportedCapability
    );
    assert_eq!(PactError::from(ErrorCategory::Locked), PactError::Locked);
    assert_eq!(
        PactError::from(ErrorCategory::Cancelled),
        PactError::Cancelled
    );
    assert_eq!(
        PactError::from(ErrorCategory::InvalidEvidence),
        PactError::InvalidEvidence
    );
    assert_eq!(
        PactError::from(ErrorCategory::StaleState),
        PactError::StaleState
    );
    assert_eq!(
        PactError::from(ErrorCategory::StorageFailure),
        PactError::StorageFailure
    );
    assert_eq!(
        PactError::from(ErrorCategory::MalformedInput),
        PactError::MalformedInput
    );
    assert_eq!(
        PactError::from(ErrorCategory::InternalFailure),
        PactError::InternalFailure
    );
    assert_eq!(
        PactError::from(ErrorCategory::OutcomeUnknown),
        PactError::OutcomeUnknown
    );
}

#[test]
fn a_provider_cannot_report_an_unknown_outcome() {
    assert_eq!(
        PactError::OutcomeUnknown.provider_category(),
        ErrorCategory::InternalFailure
    );
    for category in ErrorCategory::ALL {
        if category != ErrorCategory::OutcomeUnknown {
            assert_eq!(PactError::from(category).provider_category(), category);
        }
    }
}
