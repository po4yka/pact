// SPDX-License-Identifier: MPL-2.0

//! Self-revocations, the waiting list, the own identity and the anchors.

use pact_trust::self_revocation_input;

use super::*;
use crate::admission::tests as vectors;

const SELF: &str = "self-revocation";

fn revocation(bytes: &[u8]) -> SelfRevocation {
    SelfRevocation::decode(DOMAIN, bytes).unwrap()
}

/// A different self-revocation of the same device whose signature is not valid.
pub(super) fn forged(n: u8) -> Vec<u8> {
    let mut bytes = item(SELF);
    *bytes.last_mut().unwrap() ^= n;
    bytes
}

#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_self_revocation_ends_the_relationship_without_a_new_head() {
    let mut phone = Phone::paired();
    phone.begin(B).unwrap();
    let head = phone.pending(B).head;
    assert_eq!(phone.receive(&item(SELF)), Ok(Received::Applied));
    phone.restart();
    assert_eq!(
        phone.accesses(),
        [Access::Active, Access::Revoked, Access::Active]
    );
    assert_eq!(phone.pending(B).head, head);
    assert_eq!(phone.approve(B), Err(STALE));
    phone.restart();
    let records = phone.records();
    assert_eq!(phone.receive(&item(SELF)), Ok(Received::Duplicate));
    assert_eq!(
        phone.receive(&item("revocation endorsed by B")),
        Err(INVALID)
    );
    assert_eq!(phone.records(), records);
    assert_eq!(phone.receive(&item("revocation")), Ok(Received::Applied));
    assert_eq!(
        phone.accesses(),
        [Access::Active, Access::Revoked, Access::Revoked]
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_self_revocation_needs_its_form_its_key_and_the_policy_path() {
    let phone = Phone::paired();
    for (input, expected) in [
        (item("self-revocation with a recipient"), MALFORMED),
        (item("self-revocation by the approval key"), INVALID),
        (capsule(&item(SELF)), MALFORMED),
        ([&[0x82, 0], item(SELF).as_slice()].concat(), MALFORMED),
        ([item(SELF).as_slice(), &[0]].concat(), MALFORMED),
        (Vec::new(), MALFORMED),
        (vec![0; MAX_INPUT + 1], MALFORMED),
        (forged(1), INVALID),
    ] {
        assert_eq!(phone.receive(&input), Err(expected));
    }
    assert_eq!(phone.accesses(), TRUSTED);

    let phone = Phone::empty();
    let peer = peer(
        B,
        "state without self-revocation",
        "policy without self-revocation",
    );
    store_contact(&phone.vault, &peer, relationship(B), B, NOW).unwrap();
    assert_eq!(phone.receive(&item(SELF)), Err(INVALID));
    assert_eq!(phone.access(B), Access::Active);
}

/// The event arrives before the contact is known, and the phone restarts between the steps.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_waiting_self_revocation_applies_when_the_device_pairs() {
    let mut phone = Phone::empty();
    for _ in 0..2 {
        assert_eq!(phone.receive(&item(SELF)), Ok(Received::Waiting));
        phone.restart();
        assert_eq!(phone.records(), 1);
    }
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    assert_eq!(phone.book().waiting(), [revocation(&item(SELF))]);
    phone.pair(B);
    assert_eq!(phone.access(B), Access::Revoked);
    assert_eq!(phone.begin(B), Err(INVALID));
    phone.restart();
    assert_eq!(phone.access(A), Access::Active);
    assert_eq!(phone.access(B), Access::Revoked);
    assert_eq!(phone.book().waiting().len(), 0);
    assert_eq!(phone.receive(&item(SELF)), Ok(Received::Duplicate));
}

/// Events that no key signed fill the list. The user deletes one, and the real event then has its place.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_full_waiting_list_refuses_an_event_until_the_user_deletes_one() {
    let mut phone = Phone::empty();
    for n in 1..=16 {
        assert_eq!(phone.receive(&forged(n)), Ok(Received::Waiting));
    }
    assert_eq!(phone.receive(&item(SELF)), Ok(Received::WaitingListFull));
    assert_eq!(phone.receive(&forged(3)), Ok(Received::Waiting));
    assert_eq!(phone.records(), 16);
    let first = revocation(&forged(1));
    assert_eq!(delete_waiting(&phone.vault, &first, NOW), Ok(true));
    assert_eq!(delete_waiting(&phone.vault, &first, NOW), Ok(false));
    phone.restart();
    assert_eq!(phone.book().waiting().len(), 15);
    assert_eq!(phone.receive(&item(SELF)), Ok(Received::Waiting));
    assert_eq!(
        delete_waiting(&phone.vault, &revocation(&forged(2)), NOW),
        Ok(true)
    );
    assert_eq!(phone.receive(&forged(1)), Ok(Received::Waiting));
    phone.restart();
    phone.pair(B);
    assert_eq!(phone.access(B), Access::Revoked);
    assert_eq!(phone.book().waiting().len(), 0);
}

/// Another device of this person revokes this phone, or two events conflict. Each relationship of this phone then ends or stops, also one that it stores later.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn the_own_identity_limits_each_relationship() {
    let boris = boris();
    for (device, events, expected) in [
        (C, vec!["revocation"], Access::Revoked),
        (B, vec![SELF], Access::Revoked),
        (A, vec!["revocation"], Access::Active),
        (
            A,
            vec!["revocation", "permission change"],
            Access::Suspended,
        ),
    ] {
        for first in [true, false] {
            let mut phone = Phone::empty();
            store_own(&phone.vault, own_vector_identity(device), NOW).unwrap();
            let store =
                |phone: &Phone| store_contact(&phone.vault, &boris, relationship("b"), "b", NOW);
            if first {
                store(&phone).unwrap();
            }
            for name in &events {
                phone.receive(&item(name)).unwrap();
            }
            phone.restart();
            if !first {
                store(&phone).unwrap();
            }
            assert_eq!(phone.access("b"), expected, "{device} {events:?}");
            let own = responder(&phone.book(), &Intent::ContactCheck);
            assert_eq!(own.is_ok(), expected == Access::Active);
        }
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn an_anchor_is_stored_once_and_belongs_to_one_person() {
    let phone = Phone::paired();
    let records = phone.records();
    store_own(&phone.vault, own(), NOW).unwrap();
    phone.pair(A);
    assert_eq!(phone.records(), records);
    assert_eq!(phone.journal().contacts().count(), 3);

    let store = |peer: &Party| store_contact(&phone.vault, peer, relationship("x"), "x", NOW);
    assert_eq!(
        store_own(&phone.vault, own_with(bundle(BORIS)), NOW),
        Err(STALE)
    );
    let no_device = Pin { own: None, ..own() };
    assert_eq!(store_own(&phone.vault, no_device, NOW), Err(MALFORMED));
    let other_state = first_state(vec![entry(&bundle(BORIS))]);
    let same_member = party(member(), bundle(BORIS), other_state, POLICY);
    assert_eq!(store(&same_member), Err(STALE));
    let stranger = MemberReference::from_bytes([0xee; 32]);
    let same_device = party(stranger, core(A), state("state"), policy());
    assert_eq!(store(&same_device), Err(INVALID));
    let own_device = first_state(vec![entry(&bundle(ANNA))]);
    assert_eq!(
        store(&party(stranger, bundle(ANNA), own_device, POLICY)),
        Err(INVALID)
    );
    assert_eq!(phone.records(), records);
    store(&boris()).unwrap();
}

/// A self-revocation of the new device of the vectors.
pub(super) fn of_the_new_device() -> Vec<u8> {
    let head = (
        pact_types::TrustStateVersion::new(1).unwrap(),
        state("state").hash(DOMAIN).unwrap(),
    );
    let message = self_revocation_input(DOMAIN, &core(NEW), head).unwrap();
    let signed = vectors::sign(vectors::NEW, &message);
    let event = SelfRevocation::new(DOMAIN, signed).unwrap();
    event.encode().unwrap()
}

/// Stores another person with the new device of the vectors.
pub(super) fn pair_stranger(phone: &Phone, self_revocation: bool) -> Result<()> {
    let device = core(NEW);
    let policy = IdentityPolicy { self_revocation };
    let state = TrustState {
        policy: policy.hash(DOMAIN).unwrap(),
        ..first_state(vec![entry(&device)])
    };
    let member = MemberReference::from_bytes([0xee; 32]);
    let stranger = party(member, device, state, policy);
    store_contact(&phone.vault, &stranger, relationship("s"), "s", NOW)
}

/// The mark is on the bundle. The new device of the vectors belongs to two persons here: one admitted it, and the other paired with it. The policy of one person is sufficient.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn a_self_revocation_has_an_effect_for_each_person_with_the_device() {
    let event = of_the_new_device();
    for path in [true, false] {
        let mut phone = Phone::paired();
        phone.receive(&item("admission")).unwrap();
        pair_stranger(&phone, path).unwrap();
        assert_eq!(phone.access("s"), Access::Active);
        assert_eq!(phone.receive(&event), Ok(Received::Applied));
        phone.restart();
        assert_eq!(phone.access("s"), Access::Revoked);
        let book = phone.book();
        for known in [A, NEW] {
            let contact = book.contact(hash_of(known)).unwrap();
            assert!(contact.trusted(hash_of(NEW)).is_none());
        }
        assert_eq!(phone.receive(&event), Ok(Received::Duplicate));
    }

    let phone = Phone::paired();
    phone.receive(&item("admission")).unwrap();
    assert_eq!(phone.receive(&event), Ok(Received::Applied));
    assert_eq!(pair_stranger(&phone, true), Err(INVALID));

    let phone = Phone::empty();
    pair_stranger(&phone, true).unwrap();
    assert_eq!(phone.receive(&event), Ok(Received::Applied));
    phone.pair(A);
    assert_eq!(phone.receive(&item("admission")), Err(INVALID));
}
