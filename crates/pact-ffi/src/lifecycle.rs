// SPDX-License-Identifier: MPL-2.0

use crate::{PactError, boundary::guard};

/// The native flow may have transient stages in addition to durable journal phases.
/// An interrupted authorization always requires another review.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum OperationStage {
    /// Local terms under construction.
    Draft,
    /// Terms available for review.
    Prepared,
    /// A system prompt has no durable result yet.
    AwaitingAuthorization,
    /// The decision has a durable result. Delivery is a separate check.
    Committed,
    /// The transfer still needs a live route and deadline check.
    AwaitingDelivery,
    /// A saved incoming request needs a review.
    AwaitingReview,
    /// A submitted request has no response yet.
    AwaitingReply,
    /// The operation has a confirmed result.
    Completed,
    /// A signed refusal is a final decision.
    Declined,
    /// The user stopped the operation.
    Cancelled,
    /// The deadline has passed.
    Expired,
    /// The authority has been revoked.
    Revoked,
    /// Resolve the trust state before a new operation.
    Suspended,
    /// A write might have committed. Inspect storage before continuing.
    OutcomeUnknown,
}

/// Navigation guidance only. It grants no permission to sign, trust or send.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum JournalNextAction {
    /// Review the terms from the start.
    Review,
    /// Check for a reply.
    WaitForReply,
    /// Recheck the saved transfer without creating another decision.
    RetryDelivery,
    /// Read the saved result.
    Inspect,
    /// No follow-up is available.
    None,
    /// Read the durable state under a new lease.
    ReopenVault,
    /// Check the trust history.
    ResolveTrust,
}

impl OperationStage {
    pub(crate) const fn guidance(self) -> JournalNextAction {
        match self {
            Self::Draft | Self::Prepared | Self::AwaitingAuthorization | Self::AwaitingReview => {
                JournalNextAction::Review
            }
            Self::Committed | Self::Completed | Self::Declined | Self::Revoked => {
                JournalNextAction::Inspect
            }
            Self::AwaitingDelivery => JournalNextAction::RetryDelivery,
            Self::AwaitingReply => JournalNextAction::WaitForReply,
            Self::Cancelled | Self::Expired => JournalNextAction::None,
            Self::Suspended => JournalNextAction::ResolveTrust,
            Self::OutcomeUnknown => JournalNextAction::ReopenVault,
        }
    }
}

/// Returns the next screen for an interrupted or saved operation.
///
/// # Errors
/// Returns a typed failure if the FFI boundary cannot complete the call.
#[uniffi::export]
pub fn operation_guidance(stage: OperationStage) -> Result<JournalNextAction, PactError> {
    guard(|| Ok(stage.guidance()))
}
