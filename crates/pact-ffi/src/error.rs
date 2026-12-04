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
    /// The durable commit succeeded, but a later step failed. The call
    /// releases no result. The next open shows if the change is in effect.
    OutcomeUnknown,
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
            Self::OutcomeUnknown => ErrorCategory::OutcomeUnknown,
        }
    }

    /// The category of an error that a native provider returned. Only the
    /// core knows that a commit succeeded, so a provider that reports an
    /// unknown outcome failed internally.
    #[must_use]
    pub(crate) const fn provider_category(self) -> ErrorCategory {
        match self {
            Self::OutcomeUnknown => ErrorCategory::InternalFailure,
            other => other.category(),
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
            ErrorCategory::OutcomeUnknown => Self::OutcomeUnknown,
        }
    }
}

impl fmt::Display for PactError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.category().as_str())
    }
}

impl Error for PactError {}

/// A native provider failed outside its typed error, for example with an
/// unexpected exception. The core treats it as an internal failure, never as
/// a success.
impl From<uniffi::UnexpectedUniFFICallbackError> for PactError {
    fn from(_error: uniffi::UnexpectedUniFFICallbackError) -> Self {
        // The reason of the native error is not kept: it can contain request
        // data.
        Self::InternalFailure
    }
}

#[cfg(test)]
mod tests;
