// SPDX-License-Identifier: MPL-2.0

//! The typed error of the FFI.

use std::error::Error;
use std::fmt;

use pact_types::ErrorCategory;

/// The typed error of each exported call (`docs/ARCHITECTURE.md` §15.6).
///
/// The variants are the categories of [`ErrorCategory`]. An error has no
/// fields, so it cannot carry request data to a log of the application.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Error)]
pub enum PactError {
    /// The device, the platform provider, or the core does not have the
    /// required capability.
    UnsupportedCapability,
    /// The vault or the session is locked.
    Locked,
    /// The operation was cancelled. No result is accepted or released.
    Cancelled,
    /// A signature, an attestation, or a different proof is not valid.
    InvalidEvidence,
    /// The operation refers to a state that is not current.
    StaleState,
    /// The durable state could not be read or committed.
    StorageFailure,
    /// The input is not a permitted encoding or is over a limit.
    MalformedInput,
    /// The core failed internally. The operation has no result.
    InternalFailure,
}

impl PactError {
    /// The category of the error in the core.
    #[must_use]
    pub const fn category(self) -> ErrorCategory {
        match self {
            Self::UnsupportedCapability => ErrorCategory::UnsupportedCapability,
            Self::Locked => ErrorCategory::Locked,
            Self::Cancelled => ErrorCategory::Cancelled,
            Self::InvalidEvidence => ErrorCategory::InvalidEvidence,
            Self::StaleState => ErrorCategory::StaleState,
            Self::StorageFailure => ErrorCategory::StorageFailure,
            Self::MalformedInput => ErrorCategory::MalformedInput,
            Self::InternalFailure => ErrorCategory::InternalFailure,
        }
    }
}

impl From<ErrorCategory> for PactError {
    fn from(category: ErrorCategory) -> Self {
        match category {
            ErrorCategory::UnsupportedCapability => Self::UnsupportedCapability,
            ErrorCategory::Locked => Self::Locked,
            ErrorCategory::Cancelled => Self::Cancelled,
            ErrorCategory::InvalidEvidence => Self::InvalidEvidence,
            ErrorCategory::StaleState => Self::StaleState,
            ErrorCategory::StorageFailure => Self::StorageFailure,
            ErrorCategory::MalformedInput => Self::MalformedInput,
            ErrorCategory::InternalFailure => Self::InternalFailure,
        }
    }
}

impl fmt::Display for PactError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.category().as_str())
    }
}

impl Error for PactError {}

#[cfg(test)]
mod tests {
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
    }
}
