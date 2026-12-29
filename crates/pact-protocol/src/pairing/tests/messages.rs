// SPDX-License-Identifier: MPL-2.0

use super::*;

struct Pair {
    anna: Device,
    boris: Device,
    first: Exchange,
    second: Exchange,
}

fn exchange(role: Role, own: &Device, peer: &Device) -> Exchange {
    Exchange::new(
        role,
        own.party.clone(),
        peer.party.clone(),
        relationship(),
        policy(),
    )
    .unwrap()
}

fn pair() -> Pair {
    let (anna, boris) = (device(ANNA), device(BORIS));
    Pair {
        first: exchange(Role::Initiator, &anna, &boris),
        second: exchange(Role::Responder, &boris, &anna),
        anna,
        boris,
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn two_devices_confirm_the_same_transcript() {
    let Pair {
        anna,
        boris,
        first,
        second,
    } = pair();
    let ours = challenge(1);
    let theirs = challenge(2);
    let message = Signed::new(&first.confirmation(&ours).unwrap(), &anna.management);
    let (opened, received) =
        Exchange::respond(boris.party.clone(), anna.party.clone(), &message.payload()).unwrap();
    assert_eq!(opened.transcript(), first.transcript());
    assert_eq!(opened.transcript(), second.transcript());
    assert_eq!(opened.policy(), &policy());
    assert_eq!(opened.relationship(), relationship());
    let message = Signed::new(&opened.confirmation(&theirs).unwrap(), &boris.management);
    let returned = first.verify_confirmation(&message.payload()).unwrap();
    for (from, to, keys) in [
        (&first, &opened, &anna.approval),
        (&opened, &first, &boris.approval),
    ] {
        let message = Signed::new(&from.possession().unwrap(), keys);
        assert_eq!(to.verify_possession(&message.payload()), Ok(()));
    }
    let message = Signed::new(
        &opened.acknowledgment(&received).unwrap(),
        &boris.management,
    );
    assert_eq!(
        first.verify_acknowledgment(&message.payload(), &ours),
        Ok(())
    );
    let message = Signed::new(&first.acknowledgment(&returned).unwrap(), &anna.management);
    assert_eq!(
        opened.verify_acknowledgment(&message.payload(), &theirs),
        Ok(())
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_reflected_message_is_refused() {
    let Pair { anna, first, .. } = pair();
    let ours = challenge(1);
    let confirmation = Signed::new(&first.confirmation(&ours).unwrap(), &anna.management);
    let possession = Signed::new(&first.possession().unwrap(), &anna.approval);
    let acknowledgment = Signed::new(&first.acknowledgment(&ours).unwrap(), &anna.management);
    assert_eq!(
        first.verify_confirmation(&confirmation.payload()).err(),
        Some(INVALID)
    );
    assert_eq!(first.verify_possession(&possession.payload()), Err(INVALID));
    assert_eq!(
        first.verify_acknowledgment(&acknowledgment.payload(), &ours),
        Err(INVALID)
    );
}

/// The peer signs its own role 1 in a message of the responder.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_signed_message_with_the_role_of_the_verifier_is_refused() {
    let Pair {
        boris,
        first,
        second,
        ..
    } = pair();
    let ours = challenge(1);
    let role = |message: &[u8]| {
        let mut message = message.to_vec();
        let index = message.len() - 1 - 34 - 1;
        assert_eq!(message[index], 2);
        message[index] = 1;
        Signed::new(&message, &boris.management)
    };
    let confirmation = role(&second.confirmation(&ours).unwrap());
    assert_eq!(
        first.verify_confirmation(&confirmation.payload()).err(),
        Some(INVALID)
    );
    let acknowledgment = role(&second.acknowledgment(&ours).unwrap());
    assert_eq!(
        first.verify_acknowledgment(&acknowledgment.payload(), &ours),
        Err(INVALID)
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn possession_needs_the_approval_keys() {
    let Pair {
        boris,
        first,
        second,
        ..
    } = pair();
    let bytes = second.possession().unwrap();
    let management = Signed::new(&bytes, &boris.management);
    assert_eq!(first.verify_possession(&management.payload()), Err(INVALID));
    let approval = Signed::new(&bytes, &boris.approval);
    assert_eq!(first.verify_possession(&approval.payload()), Ok(()));
    let evidence = Payload {
        evidence: Some(&[0]),
        ..approval.payload()
    };
    assert_eq!(first.verify_possession(&evidence), Err(INVALID));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn an_acknowledgment_needs_the_sent_challenge() {
    let Pair {
        boris,
        first,
        second,
        ..
    } = pair();
    let ours = challenge(1);
    let message = Signed::new(
        &second.acknowledgment(&challenge(3)).unwrap(),
        &boris.management,
    );
    assert_eq!(
        first.verify_acknowledgment(&message.payload(), &ours),
        Err(INVALID)
    );
    let short = SecretBytes::from_vec(vec![1; 31]).unwrap();
    assert_eq!(second.acknowledgment(&short).err(), Some(MALFORMED));
    assert_eq!(second.confirmation(&short).err(), Some(MALFORMED));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn one_kind_does_not_replace_another() {
    let Pair {
        boris,
        first,
        second,
        ..
    } = pair();
    let ours = challenge(1);
    let confirmation = Signed::new(&second.confirmation(&ours).unwrap(), &boris.management);
    let acknowledgment = Signed::new(&second.acknowledgment(&ours).unwrap(), &boris.management);
    assert!(
        first
            .verify_confirmation(&acknowledgment.payload())
            .is_err()
    );
    assert!(first.verify_possession(&confirmation.payload()).is_err());
    assert!(
        first
            .verify_acknowledgment(&confirmation.payload(), &ours)
            .is_err()
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_message_of_another_pairing_is_refused() {
    let Pair {
        anna, boris, first, ..
    } = pair();
    let others = [
        Exchange::new(
            Role::Initiator,
            anna.party.clone(),
            boris.party.clone(),
            RelationshipId::from_bytes([0x67; 32]),
            policy(),
        ),
        Exchange::new(
            Role::Initiator,
            anna.party.clone(),
            boris.party.clone(),
            relationship(),
            RelationshipPolicy::new(PolicyVersion::new(1), &[1], &[], false).unwrap(),
        ),
    ];
    for other in others {
        let other = other.unwrap();
        assert_ne!(other.transcript_hash(), first.transcript_hash());
        let theirs = exchange(Role::Responder, &boris, &anna);
        let message = Signed::new(
            &other.confirmation(&challenge(1)).unwrap(),
            &anna.management,
        );
        assert_eq!(
            theirs.verify_confirmation(&message.payload()).err(),
            Some(INVALID)
        );
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn swapped_routes_are_refused() {
    let Pair { anna, boris, .. } = pair();
    let swap = |device: &Device, route| {
        let mut offer = device.party.offer().clone();
        offer.route = route;
        Party::new(
            DOMAIN,
            offer,
            device.party.bundle().clone(),
            None,
            device.party.state().clone(),
            POLICY,
        )
        .unwrap()
    };
    let swapped = Exchange::new(
        Role::Initiator,
        swap(&anna, boris.party.offer().route),
        swap(&boris, anna.party.offer().route),
        relationship(),
        policy(),
    )
    .unwrap();
    let message = Signed::new(
        &swapped.confirmation(&challenge(1)).unwrap(),
        &anna.management,
    );
    let result = Exchange::respond(boris.party.clone(), anna.party.clone(), &message.payload());
    assert_eq!(result.err(), Some(INVALID));
}

#[test]
fn a_changed_confirmation_is_malformed_or_invalid() {
    let Pair {
        anna, boris, first, ..
    } = pair();
    let bytes = first.confirmation(&challenge(1)).unwrap();
    let respond = |message: &[u8]| {
        let payload = Payload {
            message,
            classic: &[0; 64],
            quantum: &[0; 4627],
            evidence: None,
        };
        Exchange::respond(boris.party.clone(), anna.party.clone(), &payload).err()
    };
    assert_eq!(respond(&bytes), Some(INVALID));
    assert_eq!(respond(&bytes[..bytes.len() - 1]), Some(MALFORMED));
    assert_eq!(respond(&vec![0x8b; 2049]), Some(MALFORMED));
    let mut label = bytes.to_vec();
    label[3] = b'X';
    assert_eq!(respond(&label), Some(MALFORMED));
    let mut version = bytes.to_vec();
    version[21] = 2;
    assert_eq!(respond(&version), Some(MALFORMED));
}

#[test]
fn a_relationship_of_zero_bytes_is_refused() {
    let result = Exchange::new(
        Role::Initiator,
        device(ANNA).party,
        device(BORIS).party,
        RelationshipId::from_bytes([0; 32]),
        policy(),
    );
    assert_eq!(result.err(), Some(INVALID));
}

/// Starts an exchange of Anna with this peer.
fn start(peer: Party) -> Option<ErrorCategory> {
    let anna = device(ANNA).party;
    Exchange::new(Role::Initiator, anna, peer, relationship(), policy()).err()
}

#[test]
fn a_peer_with_a_repeated_offer_value_is_refused() {
    let anna = device(ANNA).party;
    let boris = device(BORIS).party;
    assert_eq!(start(boris.clone()), None);
    let changes: [fn(&mut Offer, &Offer); 4] = [
        |offer, own| offer.nonce = own.nonce,
        |offer, own| offer.member = own.member,
        |offer, own| offer.route = own.route,
        |offer, _| offer.pairing = PairingId::from_bytes([0x22; 32]),
    ];
    for change in changes {
        let mut offer = boris.offer().clone();
        change(&mut offer, anna.offer());
        let peer = Party::new(
            DOMAIN,
            offer,
            boris.bundle().clone(),
            None,
            boris.state().clone(),
            POLICY,
        )
        .unwrap();
        assert_eq!(start(peer), Some(INVALID));
    }
}

#[test]
fn a_peer_with_a_repeated_key_or_device_is_refused() {
    let anna = device(ANNA).party;
    let boris = device(BORIS).party;
    let mut shared = boris.bundle().clone();
    shared.encryption.clone_from(&anna.bundle().encryption);
    shared.device = shared.derived_device(DOMAIN).unwrap().unwrap();
    let peer = Party::new(
        DOMAIN,
        offer(BORIS, &shared),
        shared.clone(),
        None,
        state(vec![entry(&shared)]),
        POLICY,
    )
    .unwrap();
    assert_eq!(start(peer), Some(INVALID));
    let same_device = DeviceEntry {
        bundle: KeyBundleHash::from_bytes([1; 64]),
        ..entry(anna.bundle())
    };
    for listed in [entry(anna.bundle()), same_device] {
        let peer = Party::new(
            DOMAIN,
            boris.offer().clone(),
            boris.bundle().clone(),
            None,
            state(vec![listed, entry(boris.bundle())]),
            POLICY,
        )
        .unwrap();
        assert_eq!(start(peer), Some(INVALID));
    }
}
