// SPDX-License-Identifier: MPL-2.0

//! The committed local journal. No method takes a decision or a pin from native code.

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
}

/// One contact with operations in commit order.
#[derive(uniffi::Record)]
pub struct JournalContact {
    /// Local label. Never an identifier.
    pub label: String,
    /// Current restriction.
    pub access: JournalAccess,
    /// Private operation states.
    pub operations: Vec<JournalOperation>,
}

impl From<ContactView> for JournalContact {
    fn from(view: ContactView) -> Self {
        Self {
            label: view.label,
            access: match view.access {
                Access::Active => JournalAccess::Active,
                Access::Suspended => JournalAccess::Suspended,
                Access::Revoked => JournalAccess::Revoked,
            },
            operations: view
                .operations
                .into_iter()
                .map(|op| JournalOperation {
                    incoming: op.incoming,
                    deadline: op.deadline,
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
