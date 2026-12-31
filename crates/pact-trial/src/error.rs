// SPDX-License-Identifier: MPL-2.0

//! The error of the trial path.

use pact_types::ErrorCategory;

/// Candidate of ADR-038, for debug and trial builds only. The error of a
/// trial call. Each error inside a call closes the exchange. A call that
/// fails before it reaches the session does not close it.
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
    /// A remote contact is in the wait of ADR-053. The request type opens
    /// later, and this phone sends no answer before that.
    NotOpen {
        /// The time when the request type opens, in UTC milliseconds.
        opens_millis: u64,
    },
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
