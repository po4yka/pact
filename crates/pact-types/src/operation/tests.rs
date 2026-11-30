// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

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
