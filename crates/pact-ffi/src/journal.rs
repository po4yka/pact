// SPDX-License-Identifier: MPL-2.0

//! The committed local journal. No method takes a decision or a pin from native code.

use crate::{JournalNextAction, OperationStage};
use pact_vault::journal::{Access, ContactView, Phase};

/// Current local access restriction, independent of a verification claim.
#[derive(uniffi::Enum)]
pub enum JournalAccess {
    /// No local restriction.
    Active,
    /// Operations are on hold.
    Suspended,
    /// Permanent revocation.
    Revoked,
}

/// Last committed state of an operation. No state permits signing by itself.
#[derive(uniffi::Enum)]
pub enum JournalPhase {
    /// Incoming request with no saved decision.
    AwaitingReview,
    /// Outgoing request with no saved answer.
    AwaitingReply,
    /// Approval committed.
    Approved,
    /// Refusal committed.
    Declined,
    /// Cancelled before a decision.
    Cancelled,
    /// Expiration committed.
    Expired,
    /// A trust change ended this operation.
    Invalidated,
}

/// The fields that the application can display after authorization.
#[derive(uniffi::Record)]
pub struct JournalOperation {
    /// True when this device received the request.
    pub incoming: bool,
    /// Request deadline in Unix seconds.
    pub deadline: u64,
    /// Last committed transition.
    pub phase: JournalPhase,
    /// Suggested navigation. A transfer still requires authorization and a fresh check.
    pub next_action: JournalNextAction,
    /// Cleanup removed the private packet bodies and kept the request ID.
    pub bodies_removed: bool,
}

/// One contact with operations in commit order.
#[derive(uniffi::Record)]
pub struct JournalContact {
    /// Local label. Never an identifier.
    pub label: String,
    /// Current restriction.
    pub access: JournalAccess,
    /// Ordered restrictions since the initial pin.
    pub trust_history: Vec<JournalAccess>,
    /// Private operation states.
    pub operations: Vec<JournalOperation>,
}

impl From<Access> for JournalAccess {
    fn from(access: Access) -> Self {
        match access {
            Access::Active => Self::Active,
            Access::Suspended => Self::Suspended,
            Access::Revoked => Self::Revoked,
        }
    }
}

impl From<ContactView> for JournalContact {
    fn from(view: ContactView) -> Self {
        Self {
            label: view.label,
            access: view.access.into(),
            trust_history: view.trust_history.into_iter().map(Into::into).collect(),
            operations: view
                .operations
                .into_iter()
                .map(|op| JournalOperation {
                    incoming: op.incoming,
                    deadline: op.deadline,
                    bodies_removed: op.bodies_removed,
                    next_action: match op.phase {
                        Phase::AwaitingReview => OperationStage::AwaitingReview,
                        Phase::AwaitingReply => OperationStage::AwaitingReply,
                        Phase::Approved | Phase::Declined if op.saved_reply => {
                            OperationStage::AwaitingDelivery
                        }
                        Phase::Approved => OperationStage::Completed,
                        Phase::Declined => OperationStage::Declined,
                        Phase::Expired => OperationStage::Expired,
                        Phase::Cancelled => OperationStage::Cancelled,
                        Phase::Invalidated if view.access == Access::Suspended => {
                            OperationStage::Suspended
                        }
                        Phase::Invalidated => OperationStage::Revoked,
                    }
                    .guidance(),
                    phase: match op.phase {
                        Phase::AwaitingReview => JournalPhase::AwaitingReview,
                        Phase::AwaitingReply => JournalPhase::AwaitingReply,
                        Phase::Approved => JournalPhase::Approved,
                        Phase::Declined => JournalPhase::Declined,
                        Phase::Expired => JournalPhase::Expired,
                        Phase::Cancelled => JournalPhase::Cancelled,
                        Phase::Invalidated => JournalPhase::Invalidated,
                    },
                })
                .collect(),
        }
    }
}
