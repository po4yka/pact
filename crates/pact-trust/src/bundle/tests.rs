// SPDX-License-Identifier: MPL-2.0

use super::*;

/// The points G, 2G and 3G of P-256.
const POINTS: [&str; 3] = [
    concat!(
        "046b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296",
        "4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5",
    ),
    concat!(
        "047cf27b188d034f7e8a52380304b51ac3c08969e277f21b35a60b48fc47669978",
        "07775510db8ed040293d9ac69f7430dbba7dade63ce982299e04b79d227873d1",
    ),
    concat!(
        "045ecbe4d1a6330a44c8f7ef951d4bf165e6c6b721efada985fb41661bc6e7fd6c",
        "8734640c4998ff7e374b06ce1a64a2ecd82ab036384fb83d9a79b127a27d5032",
    ),
];

fn point(index: usize) -> [u8; 65] {
    let bytes: Vec<u8> = POINTS[index]
        .as_bytes()
        .chunks(2)
        .map(|pair| u8::from_str_radix(core::str::from_utf8(pair).unwrap(), 16).unwrap())
        .collect();
    bytes.try_into().unwrap()
}

fn keys(classic: usize, quantum: u8) -> SigningKeys {
    SigningKeys::new(&point(classic), &[quantum; 2592], 1).unwrap()
}

/// A bundle with the device ID that its keys give in production.
fn bundle() -> DeviceKeyBundle {
    let mut bundle = DeviceKeyBundle {
        device: DeviceId::from_bytes([1; 32]),
        epoch: DeviceEpoch::new(1),
        management: keys(0, 1),
        approval: keys(1, 2),
        encryption_version: 1,
        encryption: vec![3; 1216],
        confirmation: None,
        policy: PolicyVersion::new(1),
    };
    bundle.device = bundle.derived_device(Domain::PRODUCTION).unwrap().unwrap();
    bundle
}

fn changed(change: impl FnOnce(&mut DeviceKeyBundle)) -> DeviceKeyBundle {
    let mut bundle = bundle();
    change(&mut bundle);
    bundle
}

#[test]
fn a_core_decodes_to_the_same_bundle() {
    for bundle in [
        bundle(),
        changed(|b| b.confirmation = Some(point(2))),
        changed(|b| b.epoch = DeviceEpoch::new(300)),
    ] {
        let bytes = bundle.encode().unwrap();
        assert!(bytes.len() <= DeviceKeyBundle::MAX_LEN);
        assert_eq!(DeviceKeyBundle::decode(&bytes), Ok(bundle));
    }
}

#[test]
fn a_core_with_a_wrong_value_or_a_repeated_key_is_malformed() {
    let cases = [
        changed(|b| b.epoch = DeviceEpoch::new(0)),
        changed(|b| b.policy = PolicyVersion::new(0)),
        changed(|b| b.encryption_version = 0),
        changed(|b| b.encryption = vec![3; 1215]),
        changed(|b| b.approval = keys(0, 2)),
        changed(|b| b.approval = keys(1, 1)),
        changed(|b| b.confirmation = Some(point(0))),
        changed(|b| b.confirmation = Some(point(1))),
        changed(|b| b.confirmation = Some([4; 65])),
    ];
    for case in cases {
        assert_eq!(case.encode(), Err(ErrorCategory::MalformedInput));
    }
}

#[test]
fn a_changed_core_is_malformed() {
    let bytes = bundle().encode().unwrap();
    let mut trailing = bytes.clone();
    trailing.push(0);
    let mut profile = bytes.clone();
    let end = profile.len() - 2;
    profile[end] = 3;
    let mut version = bytes.clone();
    version[1] = 2;
    let mut count = bytes.clone();
    count[0] = 0x88;
    for case in [
        &trailing,
        &profile,
        &version,
        &count,
        &bytes[..100].to_vec(),
    ] {
        assert_eq!(
            DeviceKeyBundle::decode(case),
            Err(ErrorCategory::MalformedInput)
        );
    }
    let long = vec![0x89; DeviceKeyBundle::MAX_LEN + 1];
    assert_eq!(
        DeviceKeyBundle::decode(&long),
        Err(ErrorCategory::MalformedInput)
    );
}

#[test]
fn signing_keys_need_a_point_and_a_version() {
    let invalid = Err(ErrorCategory::MalformedInput);
    assert_eq!(SigningKeys::new(&[4; 65], &[1; 2592], 1), invalid);
    assert_eq!(SigningKeys::new(&point(0), &[1; 2591], 1), invalid);
    assert_eq!(SigningKeys::new(&point(0), &[1; 2592], 0), invalid);
}

#[test]
fn a_hash_covers_the_purpose_and_the_core() {
    let first = bundle();
    let domain = Domain::PRODUCTION;
    let management = first.signing_hash(domain, KeyPurpose::DeviceManagementSigning);
    let approval = first.signing_hash(domain, KeyPurpose::ApprovalSigning);
    assert_ne!(management, approval);
    assert_eq!(
        first.signing_hash(domain, KeyPurpose::RecipientEncryption),
        Err(ErrorCategory::UnsupportedCapability)
    );
    let second = changed(|b| b.epoch = DeviceEpoch::new(2));
    assert_ne!(first.hash(domain), second.hash(domain));
    assert_ne!(
        approval,
        second.signing_hash(domain, KeyPurpose::ApprovalSigning)
    );
}

#[test]
fn the_device_id_is_the_hash_of_the_keys() {
    let domain = Domain::PRODUCTION;
    let first = bundle();
    assert!(first.hash(domain).is_ok());
    let other_keys = [
        changed(|b| b.management = keys(2, 7)),
        changed(|b| b.approval = keys(2, 8)),
        changed(|b| b.encryption = vec![4; 1216]),
        changed(|b| b.encryption_version = 2),
        changed(|b| b.confirmation = Some(point(2))),
    ];
    for copy in other_keys {
        assert_ne!(copy.derived_device(domain).unwrap(), Some(first.device));
        assert_eq!(copy.hash(domain), Err(ErrorCategory::MalformedInput));
        assert_eq!(
            copy.signing_hash(domain, KeyPurpose::DeviceManagementSigning),
            Err(ErrorCategory::MalformedInput)
        );
    }
    let epoch = changed(|b| b.epoch = DeviceEpoch::new(2));
    assert_eq!(epoch.derived_device(domain), Ok(Some(first.device)));
}

#[cfg(feature = "trial")]
#[test]
fn the_device_id_of_the_trial_does_not_come_from_the_keys() {
    let random = changed(|b| b.device = DeviceId::from_bytes([1; 32]));
    assert_eq!(random.derived_device(Domain::TRIAL), Ok(None));
    assert!(random.hash(Domain::TRIAL).is_ok());
}

#[test]
fn one_key_in_any_place_connects_two_bundles() {
    let other = DeviceKeyBundle {
        device: DeviceId::from_bytes([9; 32]),
        management: keys(2, 7),
        approval: SigningKeys::new(&negated(0), &[8; 2592], 1).unwrap(),
        encryption: vec![9; 1216],
        ..bundle()
    };
    assert!(!bundle().shares_key(&other));
    let shared: [fn(&mut DeviceKeyBundle); 5] = [
        |b| b.management = keys(1, 7),
        |b| b.management = keys(2, 2),
        |b| b.approval = keys(0, 8),
        |b| b.confirmation = Some(point(0)),
        |b| b.encryption = vec![3; 1216],
    ];
    for change in shared {
        let mut case = other.clone();
        change(&mut case);
        assert!(bundle().shares_key(&case));
        assert!(case.shares_key(&bundle()));
    }
}

/// The point with the same X and the other Y.
fn negated(index: usize) -> [u8; 65] {
    let prime = [
        0xff, 0xff, 0xff, 0xff, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff, 0xff,
        0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff_u8,
    ];
    let mut point = point(index);
    let mut borrow = false;
    for (byte, prime) in point[33..].iter_mut().zip(prime).rev() {
        let (value, first) = prime.overflowing_sub(*byte);
        let (value, second) = value.overflowing_sub(u8::from(borrow));
        *byte = value;
        borrow = first || second;
    }
    point
}

#[test]
fn a_biometric_bundle_has_one_encoding_and_its_own_purpose() {
    let biometric = keys(2, 7);
    let bytes = biometric.encode_biometric().unwrap();
    assert!(bytes.len() <= SigningKeys::MAX_BIOMETRIC_LEN);
    assert_eq!(SigningKeys::decode_biometric(&bytes), Ok(biometric.clone()));
    let mut purpose = bytes.clone();
    let end = purpose.len() - 2;
    assert_eq!(purpose[end], 4);
    purpose[end] = 2;
    let trailing = [bytes.as_slice(), &[0]].concat();
    let long = vec![0x85; SigningKeys::MAX_BIOMETRIC_LEN + 1];
    for case in [&purpose, &trailing, &long, &bytes[..100].to_vec()] {
        assert_eq!(
            SigningKeys::decode_biometric(case),
            Err(ErrorCategory::MalformedInput)
        );
    }
    let first = bundle();
    let domain = Domain::PRODUCTION;
    let hash = first.biometric_hash(domain, &biometric).unwrap();
    let ordinary = changed(|b| b.approval = biometric.clone());
    assert_eq!(
        ordinary.biometric_hash(domain, &biometric),
        Err(ErrorCategory::MalformedInput)
    );
    let confirmed = changed(|b| b.confirmation = Some(*biometric.classic()));
    assert_eq!(
        confirmed.biometric_hash(domain, &biometric),
        Err(ErrorCategory::MalformedInput)
    );
    assert_ne!(
        Ok(hash),
        first.signing_hash(domain, KeyPurpose::ApprovalSigning)
    );
    assert_eq!(
        first.signing_hash(domain, KeyPurpose::BiometricApprovalSigning),
        Err(ErrorCategory::UnsupportedCapability)
    );
}
