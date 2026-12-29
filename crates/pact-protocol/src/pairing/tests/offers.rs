// SPDX-License-Identifier: MPL-2.0

use super::*;

#[test]
fn a_commitment_has_one_encoding() {
    for role in [Role::Initiator, Role::Responder] {
        let commitment = device(ANNA).party.commitment(role).unwrap();
        let bytes = commitment.encode().unwrap();
        assert!(bytes.len() <= Commitment::MAX_LEN);
        assert_eq!(Commitment::decode(&bytes), Ok(commitment));
        for (index, value) in [(0, 0x83), (1, 2), (2, 0), (2, 3), (3, 0x57)] {
            let mut case = bytes.clone();
            case[index] = value;
            assert_eq!(Commitment::decode(&case), Err(MALFORMED));
        }
        let mut trailing = bytes;
        trailing.push(0);
        assert_eq!(Commitment::decode(&trailing), Err(MALFORMED));
    }
}

#[test]
fn an_offer_has_one_encoding_and_a_short_name() {
    let offer = device(ANNA).party.offer().clone();
    let bytes = offer.encode(DOMAIN).unwrap();
    assert_eq!(Offer::decode(DOMAIN, &bytes), Ok(offer.clone()));
    let named = |length: usize| Offer {
        name: CriticalText::new("n".repeat(length)).unwrap(),
        biometric: Some(offer.bundle),
        ..offer.clone()
    };
    let longest = named(64).encode(DOMAIN).unwrap();
    assert!(longest.len() <= Offer::MAX_LEN);
    assert_eq!(Offer::decode(DOMAIN, &longest), Ok(named(64)));
    assert_eq!(named(65).encode(DOMAIN), Err(MALFORMED));
    let mut control = bytes.clone();
    let name_end = control.len() - 2;
    control[name_end] = b'\n';
    let mut absent = bytes.clone();
    *absent.last_mut().unwrap() = 0xf7;
    let mut label = bytes;
    label[3] = b'X';
    for case in [control, absent, label] {
        assert_eq!(Offer::decode(DOMAIN, &case), Err(MALFORMED));
    }
}

#[test]
fn a_peer_must_send_the_committed_offer() {
    let anna = device(ANNA).party;
    let package = anna.package().unwrap();
    let commitment = anna.commitment(Role::Initiator).unwrap();
    assert_eq!(Party::receive(DOMAIN, &commitment, &package), Ok(anna));
    let other = device(BORIS).party.package().unwrap();
    assert_eq!(Party::receive(DOMAIN, &commitment, &other), Err(INVALID));
    let pairing = Commitment {
        pairing: PairingId::from_bytes([0x22; 32]),
        ..commitment
    };
    assert_eq!(Party::receive(DOMAIN, &pairing, &package), Err(INVALID));
    for change in [
        Package {
            bundle: other.bundle,
            ..package.clone()
        },
        Package {
            state: other.state,
            ..package.clone()
        },
        Package {
            policy: IdentityPolicy {
                self_revocation: false,
            }
            .encode(DOMAIN)
            .unwrap(),
            ..package
        },
    ] {
        assert_eq!(Party::receive(DOMAIN, &commitment, &change), Err(INVALID));
    }
}

#[test]
fn a_bundle_cannot_copy_the_device_id_of_another_device() {
    let anna = device(ANNA).party;
    let commitment = anna.commitment(Role::Initiator).unwrap();
    let copy = DeviceKeyBundle {
        device: bundle(BORIS).device,
        ..bundle(ANNA)
    };
    let package = Package {
        bundle: copy.encode().unwrap(),
        ..anna.package().unwrap()
    };
    assert_eq!(
        Party::receive(DOMAIN, &commitment, &package),
        Err(MALFORMED)
    );
}

#[test]
fn a_state_must_list_the_device_with_a_permission() {
    let bundle = bundle(ANNA);
    let join = |devices| {
        Party::new(
            DOMAIN,
            offer(ANNA, &bundle),
            bundle.clone(),
            None,
            state(devices),
            POLICY,
        )
    };
    let own = entry(&bundle);
    let contact_check = DeviceEntry {
        management: false,
        approval: ApprovalPermission::ContactCheck,
        ..own
    };
    assert!(join(vec![contact_check]).is_ok());
    for entry in [
        DeviceEntry {
            management: false,
            approval: ApprovalPermission::None,
            ..own
        },
        DeviceEntry {
            bundle: KeyBundleHash::from_bytes([1; 64]),
            ..own
        },
        DeviceEntry {
            device: DeviceId::from_bytes([1; 32]),
            ..own
        },
    ] {
        assert_eq!(join(vec![entry]), Err(INVALID));
    }
}

#[test]
fn the_offer_binds_the_biometric_bundle() {
    let plain = device(ANNA).party;
    let anna = with_biometric(&plain, 0xc0);
    let commitment = anna.commitment(Role::Initiator).unwrap();
    let package = anna.package().unwrap();
    assert!(package.biometric.as_ref().unwrap().len() <= SigningKeys::MAX_BIOMETRIC_LEN);
    assert_eq!(Party::receive(DOMAIN, &commitment, &package), Ok(anna));
    let other = with_biometric(&plain, 0xc1).package().unwrap().biometric;
    for biometric in [None, other] {
        let changed = Package {
            biometric,
            ..package.clone()
        };
        let received = Party::receive(DOMAIN, &commitment, &changed);
        assert_eq!(received, Err(INVALID));
    }
    let unexpected = Package {
        biometric: package.biometric.clone(),
        ..plain.package().unwrap()
    };
    let commitment = plain.commitment(Role::Initiator).unwrap();
    assert_eq!(
        Party::receive(DOMAIN, &commitment, &unexpected),
        Err(INVALID)
    );
}

#[test]
fn a_biometric_key_has_no_other_purpose_in_the_pairing() {
    let anna = device(ANNA).party;
    for seed in [ANNA, ANNA + 1] {
        let keys = Keys(seed).public();
        let hash = anna.bundle().biometric_hash(DOMAIN, &keys);
        assert_eq!(hash, Err(MALFORMED));
    }
    let boris = device(BORIS).party;
    let own = with_biometric(&anna, 0xc0);
    assert_eq!(own.refuse_repeated(&with_biometric(&boris, 0xc1)), Ok(()));
    for (first, second) in [
        (own.clone(), with_biometric(&boris, 0xc0)),
        (with_biometric(&anna, BORIS), boris.clone()),
        (anna, with_biometric(&boris, ANNA + 1)),
    ] {
        assert_eq!(first.refuse_repeated(&second), Err(INVALID));
    }
}
