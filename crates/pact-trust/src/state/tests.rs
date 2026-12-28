// SPDX-License-Identifier: MPL-2.0

use super::*;

const DOMAIN: Domain = Domain::PRODUCTION;
const MALFORMED: ErrorCategory = ErrorCategory::MalformedInput;

fn entry(id: u8, management: bool, approval: ApprovalPermission) -> DeviceEntry {
    DeviceEntry {
        device: DeviceId::from_bytes([id; 32]),
        bundle: KeyBundleHash::from_bytes([id; 64]),
        management,
        approval,
    }
}

fn state(devices: Vec<DeviceEntry>) -> TrustState {
    TrustState {
        version: TrustStateVersion::new(1).unwrap(),
        policy: IdentityPolicy {
            self_revocation: true,
        }
        .hash(DOMAIN)
        .unwrap(),
        devices,
    }
}

#[test]
fn an_identity_policy_has_two_values() {
    for self_revocation in [false, true] {
        let policy = IdentityPolicy { self_revocation };
        let bytes = policy.encode(DOMAIN).unwrap();
        assert_eq!(IdentityPolicy::decode(DOMAIN, &bytes), Ok(policy));
    }
    let bytes = IdentityPolicy {
        self_revocation: true,
    }
    .encode(DOMAIN)
    .unwrap();
    let end = bytes.len() - 1;
    for (index, value) in [(end, 2), (end - 1, 2), (0, 0x83), (3, b'X')] {
        let mut case = bytes.clone();
        case[index] = value;
        assert_eq!(IdentityPolicy::decode(DOMAIN, &case), Err(MALFORMED));
    }
}

#[test]
fn a_state_keeps_its_devices_in_order() {
    let state = state(vec![
        entry(1, true, ApprovalPermission::All),
        entry(2, false, ApprovalPermission::ContactCheck),
        entry(3, false, ApprovalPermission::None),
    ]);
    let bytes = state.encode(DOMAIN).unwrap();
    assert_eq!(TrustState::decode(DOMAIN, &bytes), Ok(state.clone()));
    assert!(
        state
            .device(DeviceId::from_bytes([2; 32]))
            .unwrap()
            .is_active()
    );
    assert!(
        !state
            .device(DeviceId::from_bytes([3; 32]))
            .unwrap()
            .is_active()
    );
    assert_eq!(state.device(DeviceId::from_bytes([4; 32])), None);
}

#[test]
fn a_state_without_devices_or_out_of_order_is_malformed() {
    let device = |id| entry(id, true, ApprovalPermission::All);
    for devices in [
        vec![],
        vec![device(2), device(1)],
        vec![device(1), device(1)],
        (1..=17).map(device).collect(),
    ] {
        assert_eq!(state(devices).encode(DOMAIN), Err(MALFORMED));
    }
    let full = state((1..=16).map(device).collect());
    let bytes = full.encode(DOMAIN).unwrap();
    assert!(bytes.len() <= TrustState::MAX_LEN);
    assert_eq!(TrustState::decode(DOMAIN, &bytes), Ok(full));
}

#[test]
fn a_changed_state_is_malformed() {
    let bytes = state(vec![entry(1, true, ApprovalPermission::All)])
        .encode(DOMAIN)
        .unwrap();
    let end = bytes.len() - 1;
    let version = 2 + "Pact/TrustState/1".len() + 1;
    let scope = version + 1 + 66 + 2;
    for (index, value) in [(end, 3), (end - 1, 2), (version, 0), (scope, 1)] {
        let mut case = bytes.clone();
        case[index] = value;
        assert_eq!(TrustState::decode(DOMAIN, &case), Err(MALFORMED), "{index}");
    }
    assert_eq!(TrustState::decode(DOMAIN, &bytes[..end]), Err(MALFORMED));
}

#[test]
fn a_relationship_policy_permits_only_its_lists() {
    let policy = RelationshipPolicy::new(PolicyVersion::new(3), &[1, 2, 4], &[1], true).unwrap();
    let bytes = policy.encode(DOMAIN).unwrap();
    assert_eq!(
        RelationshipPolicy::decode(DOMAIN, &bytes),
        Ok(policy.clone())
    );
    assert_eq!(policy.version(), PolicyVersion::new(3));
    assert!(policy.confirmation_required());
    assert_eq!(policy.intents(), [1, 2, 4]);
    assert_eq!(policy.deferred(), [1]);
    for (intent, deferred, permitted) in [
        (1, false, true),
        (1, true, true),
        (2, false, true),
        (2, true, false),
        (3, false, false),
        (4, false, true),
        (4, true, false),
        (0, false, false),
    ] {
        assert_eq!(policy.permits(intent, deferred), permitted);
    }
}

#[test]
fn a_relationship_policy_permits_a_type_of_adr_0053_only_when_it_lists_it() {
    let policy = |intents: &[u64], deferred: &[u64]| {
        let policy =
            RelationshipPolicy::new(PolicyVersion::new(1), intents, deferred, false).unwrap();
        let bytes = policy.encode(DOMAIN).unwrap();
        assert_eq!(
            RelationshipPolicy::decode(DOMAIN, &bytes),
            Ok(policy.clone())
        );
        policy
    };
    let without = policy(&[1, 2, 3, 4, 5], &[1, 2]);
    let with = policy(&[1, 2, 3, 4, 5, 7, 8, 9], &[1, 2, 8, 9]);
    for (intent, deferred, permitted) in [
        (7, false, true),
        (7, true, false),
        (8, false, true),
        (8, true, true),
        (9, false, true),
        (9, true, true),
    ] {
        assert!(!without.permits(intent, deferred), "{intent}");
        assert_eq!(with.permits(intent, deferred), permitted, "{intent}");
    }
}

#[test]
fn only_types_1_2_8_and_9_can_be_deferred() {
    for intent in 1..=9 {
        let policy = RelationshipPolicy::new(PolicyVersion::new(1), &[intent], &[intent], false);
        assert_eq!(policy.is_ok(), [1, 2, 8, 9].contains(&intent), "{intent}");
    }
}

#[test]
fn a_relationship_policy_refuses_a_wrong_list() {
    let cases: [(u64, &[u64], &[u64]); 11] = [
        (0, &[1], &[]),
        (1, &[], &[]),
        (1, &[0, 1], &[]),
        (1, &[6], &[]),
        (1, &[2, 1], &[]),
        (1, &[1, 1], &[]),
        (1, &[1], &[2]),
        (1, &[1, 3], &[3]),
        (1, &[1, 2], &[2, 1]),
        (1, &[7], &[7]),
        (1, &[10], &[]),
    ];
    for (version, intents, deferred) in cases {
        assert_eq!(
            RelationshipPolicy::new(PolicyVersion::new(version), intents, deferred, false),
            Err(MALFORMED)
        );
    }
    let bytes = RelationshipPolicy::new(PolicyVersion::new(1), &[1, 2], &[1, 2], false)
        .unwrap()
        .encode(DOMAIN)
        .unwrap();
    let end = bytes.len() - 1;
    for (index, value) in [(end, 2), (end - 1, 3), (end - 4, 1), (0, 0x81)] {
        let mut case = bytes.clone();
        case[index] = value;
        assert_eq!(RelationshipPolicy::decode(DOMAIN, &case), Err(MALFORMED));
    }
}

#[cfg(feature = "trial")]
#[test]
fn an_item_of_one_domain_is_malformed_in_the_other() {
    let policy = RelationshipPolicy::new(PolicyVersion::new(1), &[1], &[], false).unwrap();
    let bytes = policy.encode(DOMAIN).unwrap();
    assert_eq!(
        RelationshipPolicy::decode(Domain::TRIAL, &bytes),
        Err(MALFORMED)
    );
    assert_ne!(policy.hash(DOMAIN), policy.hash(Domain::TRIAL));
}
