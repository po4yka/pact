// SPDX-License-Identifier: MPL-2.0

//! The error of the trial path.

use pact_types::ErrorCategory;

/// Candidate of ADR-038, for debug and trial builds only. The error of a
/// trial call. An error other than `Unavailable` closes the exchange.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Error)]
pub enum TrialError {
    /// The input or a check failed.
    Rejected,
    /// The call does not fit the state of the exchange.
    Stale,
    /// The native side cannot do the operation.
    Unavailable,
    /// The exchange is locked or closed.
    Cancelled,
    /// The internal state is not usable.
    InternalFailure,
    /// The result of an operation is not known.
    OutcomeUnknown,
}

impl std::fmt::Display for TrialError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{self:?}")
    }
}

impl std::error::Error for TrialError {}

impl From<uniffi::UnexpectedUniFFICallbackError> for TrialError {
    fn from(_: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::Unavailable
    }
}

impl From<ErrorCategory> for TrialError {
    fn from(error: ErrorCategory) -> Self {
        match error {
            ErrorCategory::OutcomeUnknown => Self::OutcomeUnknown,
            ErrorCategory::StaleState => Self::Stale,
            ErrorCategory::UnsupportedCapability => Self::Unavailable,
            ErrorCategory::Cancelled | ErrorCategory::Locked => Self::Cancelled,
            ErrorCategory::InternalFailure | ErrorCategory::StorageFailure => Self::InternalFailure,
            _ => Self::Rejected,
        }
    }
}

pub(crate) type Result<T> = std::result::Result<T, TrialError>;
