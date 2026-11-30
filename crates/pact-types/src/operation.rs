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
    /// Decryption of capsules.
    RecipientEncryption,
}

#[cfg(test)]
mod tests {
    use super::*;

    fn token() -> OperationToken {
        OperationToken {
            operation_id: OperationId::from_bytes([1; 32]),
            session_generation: SessionGeneration::new(2),
            device_epoch: DeviceEpoch::new(3),
            policy_version: PolicyVersion::new(4),
            immutable_payload_hash: PayloadHash::from_bytes([5; 64]),
            cancellation_generation: CancellationGeneration::new(6),
        }
    }

    #[test]
    fn a_token_is_equal_to_its_copy() {
        assert_eq!(token(), token());
    }

    #[test]
    fn a_change_of_one_field_makes_a_different_token() {
        let current = token();
        let changed = [
            OperationToken {
                operation_id: OperationId::from_bytes([9; 32]),
                ..current
            },
            OperationToken {
                session_generation: SessionGeneration::new(9),
                ..current
            },
            OperationToken {
                device_epoch: DeviceEpoch::new(9),
                ..current
            },
            OperationToken {
                policy_version: PolicyVersion::new(9),
                ..current
            },
            OperationToken {
                immutable_payload_hash: PayloadHash::from_bytes([9; 64]),
                ..current
            },
            OperationToken {
                cancellation_generation: CancellationGeneration::new(9),
                ..current
            },
        ];
        for other in changed {
            assert_ne!(other, current);
        }
    }

    #[test]
    fn the_debug_output_does_not_contain_the_identifier_or_the_hash() {
        let text = format!("{:?}", token());
        assert!(text.contains("OperationId(..)"));
        assert!(text.contains("PayloadHash(..)"));
    }
}
