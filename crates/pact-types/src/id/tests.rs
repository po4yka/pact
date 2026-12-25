// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use super::*;
use crate::error::ErrorCategory;

#[test]
fn an_identifier_keeps_its_exact_bytes() {
    let mut bytes = [0_u8; 32];
    for (index, byte) in bytes.iter_mut().enumerate() {
        *byte = u8::try_from(index).unwrap();
    }
    let id = RequestId::from_bytes(bytes);
    assert_eq!(id.as_bytes(), &bytes);
    assert_eq!(RequestId::try_from(bytes.as_slice()), Ok(id));
}

#[test]
fn the_lengths_follow_the_specification() {
    assert_eq!(RequestId::LEN, 32);
    assert_eq!(DeviceId::LEN, 32);
    assert_eq!(OperationId::LEN, 32);
    assert_eq!(Challenge::LEN, 32);
    assert_eq!(PairingId::LEN, 32);
    assert_eq!(KeyHandle::LEN, 32);
    assert_eq!(RoutingReference::LEN, 32);
    assert_eq!(KeyBundleHash::LEN, 64);
    assert_eq!(PayloadHash::LEN, 64);
    assert_eq!(TrustStateHash::LEN, 64);
}

#[test]
fn a_short_or_long_byte_string_is_rejected() {
    for length in [0_usize, 31, 33, 64] {
        let bytes = vec![0_u8; length];
        let error = DeviceId::try_from(bytes.as_slice()).unwrap_err();
        assert_eq!(error.expected(), 32);
        assert_eq!(error.actual(), length);
        assert_eq!(ErrorCategory::from(error), ErrorCategory::MalformedInput);
    }
    assert!(KeyBundleHash::try_from([0_u8; 32].as_slice()).is_err());
    assert!(KeyBundleHash::try_from([0_u8; 64].as_slice()).is_ok());
}

#[test]
fn the_debug_output_does_not_contain_the_bytes() {
    let id = OperationId::from_bytes([0xAB; 32]);
    let text = format!("{id:?}");
    assert_eq!(text, "OperationId(..)");
    assert!(!text.to_lowercase().contains("ab"));
    assert!(!text.contains("171"));
}

#[test]
fn different_bytes_are_different_identifiers() {
    let first = RequestId::from_bytes([1; 32]);
    let second = RequestId::from_bytes([2; 32]);
    assert_ne!(first, second);
    assert_eq!(first, RequestId::from_bytes([1; 32]));
}

#[test]
fn a_counter_keeps_its_value_and_its_order() {
    let earlier = SessionGeneration::new(7);
    let later = SessionGeneration::new(8);
    assert_eq!(earlier.get(), 7);
    assert!(earlier < later);
    assert_eq!(DeviceEpoch::new(u64::MAX).get(), u64::MAX);
    assert_eq!(PolicyVersion::new(3), PolicyVersion::new(3));
    assert_ne!(
        CancellationGeneration::new(0),
        CancellationGeneration::new(1)
    );
}

#[test]
fn a_trust_state_version_starts_at_one() {
    assert_eq!(TrustStateVersion::new(0), None);
    let first = TrustStateVersion::new(1).unwrap();
    assert_eq!(first.get(), 1);
    assert!(first < TrustStateVersion::new(2).unwrap());
    assert_eq!(TrustStateVersion::new(u64::MAX).unwrap().get(), u64::MAX);
}
