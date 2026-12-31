// SPDX-License-Identifier: MPL-2.0

use super::*;

const CAROL: u8 = 0x70;

fn known(party: &Party) -> KnownDevice {
    KnownDevice {
        member: party.offer().member,
        device: party.bundle().device,
        bundle_hash: party.offer().bundle,
        bundle: party.bundle().clone(),
        biometric: party.biometric().cloned(),
        relationship: relationship(),
        routes: [
            RoutingReference::from_bytes([0xf0; 32]),
            RoutingReference::from_bytes([0xf1; 32]),
        ],
        state: party.head().state_hash,
        active: true,
    }
}

fn with(seed: u8, change: impl FnOnce(&mut Offer), devices: Vec<DeviceEntry>) -> Party {
    let bundle = bundle(seed);
    let mut offer = offer(seed, &bundle);
    change(&mut offer);
    Party::new(DOMAIN, offer, bundle, None, state(devices), POLICY).unwrap()
}

#[test]
fn a_new_contact_must_be_unknown() {
    let boris = device(BORIS).party;
    let carol = device(CAROL).party;
    let stored = [known(&boris)];
    let check = |peer: &Party| Action::NewContact.check(peer, &stored);
    assert_eq!(check(&carol), Ok(()));
    assert_eq!(check(&boris), Err(INVALID));
    let own = vec![entry(&bundle(CAROL))];
    let member = with(CAROL, |o| o.member = boris.offer().member, own.clone());
    let route = with(CAROL, |o| o.route = stored[0].routes[1], own);
    let listed = with(
        CAROL,
        |_| {},
        vec![entry(boris.bundle()), entry(carol.bundle())],
    );
    for peer in [member, route, listed] {
        assert_eq!(check(&peer), Err(INVALID));
    }
    let mut shared = bundle(CAROL);
    shared.approval = boris.bundle().management.clone();
    shared.device = shared.derived_device(DOMAIN).unwrap().unwrap();
    let key = Party::new(
        DOMAIN,
        offer(CAROL, &shared),
        shared.clone(),
        None,
        state(vec![entry(&shared)]),
        POLICY,
    )
    .unwrap();
    assert_eq!(check(&key), Err(INVALID));
}

#[test]
fn the_values_of_an_ended_contact_stay_refused() {
    let boris = device(BORIS).party;
    let ended = KnownDevice {
        active: false,
        ..known(&boris)
    };
    assert_eq!(Action::NewContact.check(&boris, &[ended]), Err(INVALID));
}

#[test]
fn a_replacement_needs_a_new_device_and_the_selected_contact() {
    let boris = device(BORIS).party;
    let stored = [known(&boris)];
    let replace = Action::ReplaceContact {
        member: boris.offer().member,
    };
    let own = vec![entry(&bundle(CAROL))];
    let same_person = with(CAROL, |o| o.member = boris.offer().member, own);
    for peer in [device(CAROL).party, same_person.clone()] {
        assert_eq!(replace.check(&peer, &stored), Ok(()));
    }
    assert_eq!(replace.check(&boris, &stored), Err(INVALID));
    let unknown = Action::ReplaceContact {
        member: MemberReference::from_bytes([9; 32]),
    };
    assert_eq!(unknown.check(&device(CAROL).party, &stored), Err(INVALID));
    let dave = device(0xa0).party;
    let stored = [known(&boris), known(&dave)];
    let other = Action::ReplaceContact {
        member: dave.offer().member,
    };
    assert_eq!(other.check(&same_person, &stored), Err(INVALID));
}

#[test]
fn a_new_relationship_needs_the_stored_device_and_state() {
    let boris = device(BORIS).party;
    let stored = known(&boris);
    let change = Action::ChangeRelationship {
        member: stored.member,
        device: stored.device,
    };
    let check =
        |peer: &Party, stored: &KnownDevice| change.check(peer, core::slice::from_ref(stored));
    assert_eq!(check(&boris, &stored), Ok(()));
    assert_eq!(check(&device(CAROL).party, &stored), Err(INVALID));
    let own = vec![entry(boris.bundle())];
    let route = with(BORIS, |o| o.route = stored.routes[0], own.clone());
    let member = with(
        BORIS,
        |o| o.member = MemberReference::from_bytes([9; 32]),
        own,
    );
    let state = with(
        BORIS,
        |_| {},
        vec![entry(boris.bundle()), entry(&bundle(CAROL))],
    );
    for peer in [route, member, state] {
        assert_eq!(check(&peer, &stored), Err(INVALID));
    }
    let revoked = KnownDevice {
        active: false,
        ..stored
    };
    assert_eq!(check(&boris, &revoked), Err(INVALID));
}

#[test]
fn another_device_of_a_contact_needs_the_stored_state() {
    let member = device(BORIS).party.offer().member;
    let both = vec![entry(&bundle(BORIS)), entry(&bundle(CAROL))];
    let first = with(BORIS, |_| {}, both.clone());
    let second = with(CAROL, |o| o.member = member, both);
    let stored = [known(&first)];
    let state = first.state().clone();
    let add = Action::AddDevice {
        member,
        state: &state,
    };
    assert_eq!(add.check(&second, &stored), Ok(()));
    assert_eq!(add.check(&first, &stored), Err(INVALID));
    assert_eq!(Action::NewContact.check(&second, &stored), Err(INVALID));
    let alone = with(CAROL, |o| o.member = member, vec![entry(&bundle(CAROL))]);
    assert_eq!(add.check(&alone, &stored), Err(INVALID));
    let stranger = with(CAROL, |_| {}, state.devices.clone());
    assert_eq!(add.check(&stranger, &stored), Err(INVALID));
}

#[test]
fn a_stored_relationship_is_refused() {
    let stored = [known(&device(BORIS).party)];
    assert_eq!(
        refuse_known_relationship(relationship(), &stored),
        Err(INVALID)
    );
    let fresh = RelationshipId::from_bytes([0x67; 32]);
    assert_eq!(refuse_known_relationship(fresh, &stored), Ok(()));
}

/// A seed for biometric keys that no device of these tests has.
const FINGER: u8 = 0xc0;

#[test]
fn a_biometric_key_of_a_stored_contact_is_refused() {
    let boris = with_biometric(&device(BORIS).party, FINGER);
    let stored = [known(&boris)];
    let carol = device(CAROL).party;
    let check = |peer: &Party| Action::NewContact.check(peer, &stored);
    assert_eq!(check(&with_biometric(&carol, FINGER + 1)), Ok(()));
    for seed in [FINGER, BORIS, BORIS + 1] {
        assert_eq!(check(&with_biometric(&carol, seed)), Err(INVALID));
    }
    let mut reused = bundle(CAROL);
    reused.approval = Keys(FINGER).public();
    reused.device = reused.derived_device(DOMAIN).unwrap().unwrap();
    let own = vec![entry(&reused)];
    let offer = offer(CAROL, &reused);
    let peer = Party::new(DOMAIN, offer, reused, None, state(own), POLICY).unwrap();
    assert_eq!(check(&peer), Err(INVALID));
}

#[test]
fn only_a_meeting_changes_the_biometric_key_of_a_contact() {
    let plain = device(BORIS).party;
    let first = with_biometric(&plain, FINGER);
    let second = with_biometric(&plain, FINGER + 1);
    let change = Action::ChangeRelationship {
        member: plain.offer().member,
        device: plain.bundle().device,
    };
    for stored in [&plain, &first, &second] {
        let known = [known(stored)];
        for peer in [&plain, &first, &second] {
            assert_eq!(change.check(peer, &known), Ok(()));
            let expected = if peer == stored { Ok(()) } else { Err(INVALID) };
            assert_eq!(change.check_remote(peer, &known, Path::Remote), expected);
            assert_eq!(
                change.check_remote(peer, &known, Path::InPerson),
                Err(INVALID)
            );
        }
    }
}

#[test]
fn a_remote_pairing_adds_a_biometric_key_only_with_a_new_contact() {
    let member = device(BORIS).party.offer().member;
    let both = vec![entry(&bundle(BORIS)), entry(&bundle(CAROL))];
    let first = with(BORIS, |_| {}, both.clone());
    let second = with(CAROL, |o| o.member = member, both);
    let stored = [known(&first)];
    let state = first.state().clone();
    let add = Action::AddDevice {
        member,
        state: &state,
    };
    let keyed = with_biometric(&second, FINGER);
    assert_eq!(add.check(&keyed, &stored), Ok(()));
    assert_eq!(add.check_remote(&second, &stored, Path::Remote), Ok(()));
    assert_eq!(
        add.check_remote(&second, &stored, Path::InPerson),
        Err(INVALID)
    );
    assert_eq!(
        add.check_remote(&keyed, &stored, Path::Remote),
        Err(INVALID)
    );
    let carol = with_biometric(&device(CAROL).party, FINGER);
    let new = Action::NewContact.check_remote(&carol, &stored, Path::Remote);
    assert_eq!(new, Ok(()));
    let replace = Action::ReplaceContact { member };
    assert_eq!(replace.check(&carol, &stored), Ok(()));
    let replaced = replace.check_remote(&carol, &stored, Path::Remote);
    assert_eq!(replaced, Err(INVALID));
}
