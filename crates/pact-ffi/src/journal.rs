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

/// Storage counts include local event data only. They disclose no identifiers.
#[derive(uniffi::Record)]
pub struct JournalCapacity {
    /// Stored events, including replay evidence.
    pub events: u32,
    /// Maximum number of committed events.
    pub event_limit: u32,
    /// Additional slots held for answers and revocations.
    pub reserved_events: u32,
    /// Encoded bytes before encryption.
    pub bytes: u32,
    /// Maximum encoded bytes.
    pub byte_limit: u32,
    /// Additional bytes held for completion and revocation.
    pub reserved_bytes: u32,
    /// Packet bytes available for manual removal.
    pub removable_bytes: u32,
    /// Retention in days after a packet deadline.
    pub retention_days: u32,
    /// Either count, with reservations, reached 90 percent.
    pub near_limit: bool,
}

impl From<pact_vault::journal::Capacity> for JournalCapacity {
    fn from(value: pact_vault::journal::Capacity) -> Self {
        Self {
            events: value.events,
            event_limit: value.event_limit,
            reserved_events: value.reserved_events,
            bytes: value.bytes,
            byte_limit: value.byte_limit,
            reserved_bytes: value.reserved_bytes,
            removable_bytes: value.removable_bytes,
            retention_days: pact_vault::journal::RETENTION_DAYS,
            near_limit: value.near_limit,
        }
    }
}

#[cfg(test)]
#[test]
fn local_retention_matches_the_release_policy() {
    assert_eq!(
        u64::from(pact_vault::journal::RETENTION_DAYS).saturating_mul(86_400_000),
        pact_trust::TERMS_MILLIS,
    );
}
