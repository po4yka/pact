// SPDX-License-Identifier: MPL-2.0

//! Error categories of the core.

use core::error::Error;
use core::fmt;

/// The typed error categories of the FFI (`docs/ARCHITECTURE.md` §15.6).
///
/// A category carries no request data, so it is safe in a log. Each category
/// is a rejection of the operation: no caller reacts to an error with a
/// weaker algorithm, a software key, or a different library
/// (`docs/CRYPTOGRAPHY.md` §3.6).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ErrorCategory {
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

impl ErrorCategory {
    /// All categories, in the order of `docs/ARCHITECTURE.md` §15.6.
    pub const ALL: [Self; 8] = [
        Self::UnsupportedCapability,
        Self::Locked,
        Self::Cancelled,
        Self::InvalidEvidence,
        Self::StaleState,
        Self::StorageFailure,
        Self::MalformedInput,
        Self::InternalFailure,
    ];

    /// The fixed English name of the category in the specification.
    #[must_use]
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::UnsupportedCapability => "unsupported capability",
            Self::Locked => "locked",
            Self::Cancelled => "cancelled",
            Self::InvalidEvidence => "invalid evidence",
            Self::StaleState => "stale state",
            Self::StorageFailure => "storage failure",
            Self::MalformedInput => "malformed input",
            Self::InternalFailure => "internal failure",
        }
    }
}

impl fmt::Display for ErrorCategory {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

impl Error for ErrorCategory {}

/// A byte string does not have the fixed length of the identifier.
///
/// The error contains the two lengths only. It does not contain the bytes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct LengthError {
    expected: usize,
    actual: usize,
}

impl LengthError {
    pub(crate) const fn new(expected: usize, actual: usize) -> Self {
        Self { expected, actual }
    }

    /// The length that the identifier type requires, in bytes.
    #[must_use]
    pub const fn expected(&self) -> usize {
        self.expected
    }

    /// The length of the rejected byte string, in bytes.
    #[must_use]
    pub const fn actual(&self) -> usize {
        self.actual
    }
}

impl fmt::Display for LengthError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "expected {} bytes, found {} bytes",
            self.expected, self.actual
        )
    }
}

impl Error for LengthError {}

impl From<LengthError> for ErrorCategory {
    fn from(_: LengthError) -> Self {
        Self::MalformedInput
    }
}

#[cfg(test)]
mod tests {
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
}
