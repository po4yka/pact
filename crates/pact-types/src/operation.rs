// SPDX-License-Identifier: MPL-2.0

//! The token that binds an asynchronous step to its operation.

use crate::id::{
    CancellationGeneration, DeviceEpoch, OperationId, PayloadHash, PolicyVersion, SessionGeneration,
};

/// The token of one operation (`docs/ARCHITECTURE.md` §15.4).
///
/// After each asynchronous return, Rust compares the token of the step with
/// the current token of the operation. The final commit does the same
/// comparison atomically with the state change. Two tokens are equal only if
/// each field is equal.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct OperationToken {
    /// The identifier of the operation.
    pub operation_id: OperationId,
    /// The generation of the unlocked session that prepared the operation.
    pub session_generation: SessionGeneration,
    /// The epoch of this device when the operation was prepared.
    pub device_epoch: DeviceEpoch,
    /// The version of the policy that the operation was prepared under.
    pub policy_version: PolicyVersion,
    /// The hash of the exact immutable object of the operation.
    pub immutable_payload_hash: PayloadHash,
    /// The cancellation generation of the operation.
    pub cancellation_generation: CancellationGeneration,
}

/// The purpose of a private key that the platform holds
/// (`docs/CRYPTOGRAPHY.md` §4.1).
///
/// One key has one purpose. A key that signs approvals does not change the
/// trusted set.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum KeyPurpose {
    /// Change of the trusted set and the policy.
    DeviceManagementSigning,
    /// Approval of specific intents.
    ApprovalSigning,
    /// Approval of specific intents with a key that works only with the current
    /// biometric set of the device (ADR-054).
    BiometricApprovalSigning,
    /// Decryption of capsules.
    RecipientEncryption,
}

#[cfg(test)]
mod tests;
