// SPDX-License-Identifier: MPL-2.0

//! The pairing in person between two saved trial sessions.

use super::{
    Arc, Hooks, Ordering, Phone, TrialDecision, TrialError, TrialExchange, TrialIntent,
    TrialPairingChoice as Choice, TrialStatus, TrialStore, draft, name,
};
use crate::{
    TrialIntentKind as Kind, TrialPairing, TrialPairingStage as Stage, TrialPermission,
    error::Result,
    identity::{Card, Enrollment},
};
use pact_protocol::CriticalText;
use pact_trust::RelationshipPolicy;
use pact_types::{PolicyVersion, RelationshipId, RoutingReference};

/// Each step opens the journal again, as after a lock or a restart.
impl Phone {
    fn start(&self, choice: Choice) -> Result<TrialPairing> {
        let device = name(&format!("p{}", self.key));
        self.open().start_pairing(device, choice)
    }

    fn join(&self, choice: Choice, first: &TrialPairing) -> Result<TrialPairing> {
        let device = name(&format!("p{}", self.key));
        self.open()
            .join_pairing(device, choice, first.packet.clone())
    }

    fn scan(&self, other: &TrialPairing) -> Result<TrialPairing> {
        self.open().receive_pairing(other.packet.clone())
    }

    fn confirm(&self) -> Result<TrialPairing> {
        self.open().confirm_pairing(self.native())
    }

    fn saved(&self) -> TrialPairing {
        self.open().current_pairing().unwrap().unwrap()
    }

    fn count(&self) -> usize {
        self.open().contacts().unwrap().len()
    }
}

/// Runs the pairing until the last code of the initiator.
fn until_last(a: &Phone, b: &Phone, choices: [Choice; 2]) -> Result<TrialPairing> {
    let [own, other] = choices;
    let first = a.start(own)?;
    a.scan(&b.join(other, &first)?)?;
    b.scan(&a.confirm()?)?;
    a.scan(&b.confirm()?)?;
    a.confirm()
}

fn change(id: &[u8]) -> Choice {
    Choice::ChangeRelationship {
        relationship_id: id.to_vec(),
    }
}

fn replace(id: &[u8]) -> Choice {
    Choice::ReplaceContact {
        relationship_id: id.to_vec(),
    }
}

fn all_permissions() -> Vec<TrialPermission> {
    [
        (Kind::ContactCheck, true),
        (Kind::ClaimConfirmation, true),
        (Kind::ActionApproval, false),
        (Kind::DeviceAdmission, false),
        (Kind::DeviceRevocation, false),
        (Kind::DetailsConfirmation, true),
        (Kind::PaymentOpinion, true),
    ]
    .map(|(kind, deferred)| TrialPermission { kind, deferred })
    .to_vec()
}

/// Checks the two codes with the offers and the first review.
fn exchange_offers(a: &Phone, b: &Phone) {
    let first = a.start(Choice::NewContact).unwrap();
    assert!(first.initiator && first.stage == Stage::Offer);
    assert_eq!(
        (first.peer_name.clone(), first.permissions.len()),
        (None, 0)
    );
    assert_eq!(a.saved(), first);
    let second = b.join(Choice::NewContact, &first).unwrap();
    assert!(!second.initiator && !second.peer_verified);
    assert_eq!(second.peer_name.as_deref(), Some("Phone P1"));
    assert_eq!(second.permissions, vec![]);
    let review = a.scan(&second).unwrap();
    assert_eq!((review.stage, review.prompts), (Stage::Review, 4));
    assert!(!review.peer_verified && review.packet.is_empty());
    assert_eq!(review.permissions, all_permissions());
}

/// Checks the codes with the signed messages. No phone has a contact yet.
fn exchange_messages(a: &Phone, b: &Phone) {
    let third = a.confirm().unwrap();
    assert_eq!(third.stage, Stage::Confirmation);
    assert_eq!(a.saved(), third);
    let review = b.scan(&third).unwrap();
    assert_eq!((review.stage, review.prompts), (Stage::Review, 6));
    assert!(review.peer_verified);
    assert_eq!(review.permissions, all_permissions());
    let fourth = b.confirm().unwrap();
    let finish = a.scan(&fourth).unwrap();
    assert_eq!((finish.stage, finish.prompts), (Stage::Finish, 2));
    assert!(finish.peer_verified);
    assert_eq!((a.count(), b.count()), (0, 0));
}

#[test]
fn both_phones_restart_between_the_steps_and_trust_only_after_the_last_check() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    exchange_offers(&a, &b);
    exchange_messages(&a, &b);
    let fifth = a.confirm().unwrap();
    assert_eq!((fifth.stage, a.count(), b.count()), (Stage::Complete, 1, 0));
    assert_eq!(a.saved(), fifth);
    let done = b.scan(&fifth).unwrap();
    assert_eq!((done.stage, b.count()), (Stage::Complete, 1));
    assert!(b.open().current_pairing().unwrap().is_none());
    let (own, other) = (fifth.contact.unwrap(), done.contact.unwrap());
    assert_eq!(own.relationship_id, other.relationship_id);
    assert_eq!(a.open().contacts().unwrap(), vec![own]);
    assert_eq!(b.open().contacts().unwrap(), vec![other]);
}

#[test]
fn a_repeated_scan_changes_nothing_and_the_last_code_stays_until_it_is_closed() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let first = a.start(Choice::NewContact).unwrap();
    let second = b.join(Choice::NewContact, &first).unwrap();
    let check = |phone: &Phone, code: &TrialPairing| {
        let before = phone.store.load().unwrap();
        let view = phone.scan(code).unwrap();
        assert_eq!(view, phone.saved());
        assert_eq!(phone.store.load().unwrap(), before);
    };
    check(&b, &first);
    a.scan(&second).unwrap();
    check(&a, &second);
    let third = a.confirm().unwrap();
    check(&a, &second);
    b.scan(&third).unwrap();
    let fourth = b.confirm().unwrap();
    check(&b, &third);
    a.scan(&fourth).unwrap();
    let fifth = a.confirm().unwrap();
    check(&a, &fourth);
    b.scan(&fifth).unwrap();
    assert_eq!(b.scan(&fifth).unwrap_err(), TrialError::Stale);
    assert_eq!(b.count(), 1);
    assert_eq!(a.start(Choice::NewContact).unwrap_err(), TrialError::Stale);
    assert_eq!(a.saved(), fifth);
    a.open().close_pairing().unwrap();
    assert!(a.open().current_pairing().unwrap().is_none());
    assert_eq!(a.count(), 1);
}

/// A wrong code closes the session. The saved step stays for the right code.
fn refuses(phone: &Phone, code: &TrialPairing) {
    let before = phone.store.load().unwrap();
    assert!(phone.scan(code).is_err());
    assert_eq!(phone.store.load().unwrap(), before);
}

/// Refuses the code with one changed bit in different places.
fn refuses_changes(phone: &Phone, code: &TrialPairing) {
    let length = code.packet.len();
    for index in [0, 3, length / 3, length / 2, length.saturating_sub(1)] {
        let mut changed = code.clone();
        changed.packet[index] ^= 1;
        refuses(phone, &changed);
    }
    let mut longer = code.clone();
    longer.packet.push(0);
    refuses(phone, &longer);
}

#[test]
fn a_changed_reflected_or_foreign_code_does_not_change_the_saved_step() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let (c, d) = (Phone::new(3), Phone::new(4));
    let first = a.start(Choice::NewContact).unwrap();
    let foreign = d.join(Choice::NewContact, &c.start(Choice::NewContact).unwrap());
    refuses(&a, &foreign.unwrap());
    refuses(&a, &first);
    let mut changed = first.clone();
    changed.packet[40] ^= 1;
    assert!(b.join(Choice::NewContact, &changed).is_err());
    let second = b.join(Choice::NewContact, &first).unwrap();
    assert!(d.join(Choice::NewContact, &second).is_err());
    refuses_changes(&a, &second);
    a.scan(&second).unwrap();
    let third = a.confirm().unwrap();
    refuses_changes(&b, &third);
    refuses(&d, &third);
    b.scan(&third).unwrap();
    let fourth = b.confirm().unwrap();
    refuses_changes(&a, &fourth);
    refuses(&a, &third);
    a.scan(&fourth).unwrap();
    let fifth = a.confirm().unwrap();
    refuses_changes(&b, &fifth);
    refuses(&b, &fourth);
    assert_eq!(b.count(), 0);
    b.scan(&fifth).unwrap();
    assert_eq!(b.count(), 1);
}

#[test]
fn a_step_out_of_order_or_a_second_pairing_is_stale() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    assert_eq!(a.confirm().unwrap_err(), TrialError::Stale);
    let first = a.start(Choice::NewContact).unwrap();
    assert_eq!(a.confirm().unwrap_err(), TrialError::Stale);
    assert_eq!(a.start(Choice::NewContact).unwrap_err(), TrialError::Stale);
    let other = c.start(Choice::NewContact).unwrap();
    assert_eq!(
        a.join(Choice::NewContact, &other).unwrap_err(),
        TrialError::Stale
    );
    let second = b.join(Choice::NewContact, &first).unwrap();
    a.open().close_pairing().unwrap();
    assert_eq!(a.scan(&second).unwrap_err(), TrialError::Stale);
    let again = a.start(Choice::NewContact).unwrap();
    assert_ne!(again.packet, first.packet);
    refuses(&a, &second);
    b.open().close_pairing().unwrap();
    a.link(&b).unwrap();
    assert_eq!((a.count(), b.count()), (1, 1));
}

#[test]
fn a_failed_commit_or_a_lock_in_a_prompt_repeats_only_that_step() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let first = a.start(Choice::NewContact).unwrap();
    a.scan(&b.join(Choice::NewContact, &first).unwrap())
        .unwrap();
    let hooks = Arc::new(Hooks::default());
    let mut native = a.native();
    native.hooks = Arc::clone(&hooks);
    let store = Box::new(a.store.clone());
    let locked = Arc::new(TrialExchange::persistent(native, 2, store).unwrap());
    hooks.exchange.set(Arc::clone(&locked)).ok();
    hooks.lock_on_sign.store(true, Ordering::SeqCst);
    assert_eq!(
        locked.confirm_pairing(a.native()).unwrap_err(),
        TrialError::Cancelled
    );
    assert_eq!(a.saved().stage, Stage::Review);
    b.scan(&a.confirm().unwrap()).unwrap();
    a.scan(&b.confirm().unwrap()).unwrap();
    let exchange = a.open();
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(exchange.confirm_pairing(a.native()).is_err());
    a.store.fail.store(false, Ordering::SeqCst);
    assert_eq!((a.saved().stage, a.count()), (Stage::Finish, 0));
    let fifth = a.confirm().unwrap();
    let exchange = b.open();
    b.store.fail.store(true, Ordering::SeqCst);
    assert!(exchange.receive_pairing(fifth.packet.clone()).is_err());
    b.store.fail.store(false, Ordering::SeqCst);
    assert_eq!((b.saved().stage, b.count()), (Stage::Confirmation, 0));
    b.scan(&fifth).unwrap();
    assert_eq!(b.count(), 1);
}

#[test]
fn the_keys_of_another_phone_cannot_sign_the_pairing() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let first = a.start(Choice::NewContact).unwrap();
    a.scan(&b.join(Choice::NewContact, &first).unwrap())
        .unwrap();
    assert!(a.open().confirm_pairing(b.native()).is_err());
    assert_eq!(a.saved().stage, Stage::Review);
}

#[test]
fn a_stored_contact_needs_an_explicit_choice() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let first = b.start(Choice::NewContact).unwrap();
    assert!(a.join(Choice::NewContact, &first).is_err());
    assert!(a.join(replace(&id), &first).is_err());
    let other = c.start(Choice::NewContact).unwrap();
    assert!(a.join(change(&id), &other).is_err());
    for choice in [change(&[7; 32]), replace(&[7; 32])] {
        assert_eq!(a.start(choice).unwrap_err(), TrialError::Stale);
    }
    assert_eq!(a.start(change(&[7; 31])).unwrap_err(), TrialError::Rejected);
    assert_eq!(a.open().contacts().unwrap()[0].relationship_id, id);
}

#[test]
fn a_changed_relationship_ends_the_earlier_one_and_keeps_its_history() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let old = a.link(&b).unwrap();
    a.open()
        .set_contact_alias(old.clone(), Some("Work".into()))
        .unwrap();
    a.open().set_circle_member(old.clone(), true).unwrap();
    let packet = a.selected(&old).request_payment(draft()).unwrap();
    let first = a.start(change(&old)).unwrap();
    assert_eq!(first.replaced_name.as_deref(), Some("Work"));
    a.open().close_pairing().unwrap();
    let last = until_last(&a, &b, [change(&old), change(&old)]).unwrap();
    assert_eq!(b.open().contacts().unwrap()[0].relationship_id, old);
    let end = b.scan(&last).unwrap();
    let new = end.contact.unwrap().relationship_id;
    assert_ne!(old, new);
    let replaced = (end.replaced_name.as_deref(), end.blocks_replaced);
    assert_eq!(replaced, (Some("Phone ALICE"), false));
    for phone in [&a, &b] {
        assert_eq!(phone.count(), 1);
        assert!(phone.open().select(old.clone()).is_err());
        assert_eq!(phone.open().saved_devices().unwrap().len(), 1);
    }
    let contact = a.open().contacts().unwrap().remove(0);
    assert_eq!(contact.local_alias.as_deref(), Some("Work"));
    assert!(a.open().circle_members().unwrap().iter().all(|m| !m.member));
    let history = a.open().history().unwrap();
    assert_eq!(history.len(), 1);
    let ended = (&history[0].relationship_id, history[0].status);
    assert_eq!(ended, (&old, TrialStatus::Cancelled));
    assert!(b.selected(&new).review(packet).is_err());
    let again = a.link_as(&b, change(&new)).unwrap();
    let request = b
        .selected(&again)
        .request(TrialIntent::ContactCheck)
        .unwrap();
    a.selected(&again).review(request).unwrap();
    a.open().revoke(again.clone()).unwrap();
    a.open().remove_device(again).unwrap();
    assert_eq!(a.open().history().unwrap().len(), 0);
}

/// A modified phone without the contact, with another name on its card.
fn rename(phone: &Phone, contact: &[u8]) {
    phone.open().remove_device(contact.to_vec()).unwrap();
    let change = |s: &mut crate::session::Session| {
        let profile = s.journal.profile.as_mut().unwrap();
        let card = Card::read(&profile.card)?;
        profile.card = Card::encode(
            card.member().as_bytes(),
            card.approval_keys(),
            &card.management,
            &card.encryption,
            &CriticalText::new("Another name".into()).unwrap(),
        )?;
        Ok(())
    };
    phone.open().run(change).unwrap();
}

#[test]
fn a_changed_relationship_needs_the_same_name_on_the_card() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    rename(&b, &id);
    let first = a.start(change(&id)).unwrap();
    refuses(&a, &b.join(Choice::NewContact, &first).unwrap());
    for phone in [&a, &b] {
        phone.open().close_pairing().unwrap();
    }
    let first = b.start(Choice::NewContact).unwrap();
    assert_eq!(
        a.join(change(&id), &first).unwrap_err(),
        TrialError::Rejected
    );
    assert_eq!(a.open().contacts().unwrap()[0].relationship_id, id);
}

/// Makes the first code again with a relationship or a route of the past.
fn forge(phone: &Phone, relationship: [u8; 32], route: Option<RoutingReference>) -> TrialPairing {
    phone.start(Choice::NewContact).unwrap();
    let change = |s: &mut crate::session::Session| {
        let card = Card::read(&s.journal.profile.as_ref().unwrap().card)?;
        let meeting = s.journal.meeting.as_mut().unwrap();
        meeting.forge(&card, RelationshipId::from_bytes(relationship), route)
    };
    phone.open().run(change).unwrap();
    phone.saved()
}

/// The fingerprint of a device is its ID, so a copied ID would show the
/// fingerprint of another person.
#[test]
fn a_copied_device_id_with_other_keys_is_refused() {
    let (a, b, victim) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let card = |phone: &Phone| {
        let read =
            |s: &mut crate::session::Session| Card::read(&s.journal.profile.as_ref().unwrap().card);
        phone.open().run(read).unwrap()
    };
    victim.open().create_identity(name("Victim"));
    let copied = card(&victim).device;
    a.start(Choice::NewContact).unwrap();
    let own = card(&a);
    let send = |device| {
        let mut forged = Card::read(&own.bytes).unwrap();
        forged.device = device;
        let change = move |s: &mut crate::session::Session| {
            let meeting = s.journal.meeting.as_mut().unwrap();
            meeting.forge(&forged, RelationshipId::from_bytes([7; 32]), None)
        };
        a.open().run(change).unwrap();
        b.join(Choice::NewContact, &a.saved())
    };
    assert!(send(copied).is_err());
    assert!(b.open().current_pairing().unwrap().is_none());
    send(own.device).unwrap();

    let mut bytes = own.bytes.clone();
    bytes[3..35].copy_from_slice(copied.as_bytes());
    assert!(Card::read(&bytes).is_err());
    let next = own.successor(&card(&victim).encryption).unwrap();
    assert!(next.device == own.device && next.hash != own.hash);
}

#[test]
fn a_meeting_that_completes_a_remote_contact_needs_new_values() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let old = super::remote::contact(&a, &b);
    let route = |s: &mut crate::session::Session| {
        let pin = s.journal.pins.first().unwrap();
        Ok(Enrollment::read(&pin.received)?.route)
    };
    let route = b.open().run(route).unwrap();
    a.open().remove_device(old.clone()).unwrap();
    let first = forge(&a, [7; 32], Some(route));
    assert!(b.join(Choice::NewContact, &first).is_err());
    a.open().close_pairing().unwrap();
    let id = old.clone().try_into().unwrap();
    let second = b.join(Choice::NewContact, &forge(&a, id, None));
    a.scan(&second.unwrap()).unwrap();
    refuses(&b, &a.confirm().unwrap());
    assert_eq!(b.open().contacts().unwrap()[0].relationship_id, old);
    b.open().close_pairing().unwrap();
    assert_ne!(a.link(&b).unwrap(), old);
    assert_eq!((a.count(), b.count()), (1, 1));
}

/// The modified phone sends the relationship in its confirmation. The other
/// phone refuses it and keeps the step before it.
fn refuses_relationship(modified: &Phone, phone: &Phone, relationship: [u8; 32]) {
    let first = forge(modified, relationship, None);
    modified
        .scan(&phone.join(Choice::NewContact, &first).unwrap())
        .unwrap();
    let third = modified.confirm().unwrap();
    let before = phone.store.load().unwrap();
    assert_eq!(phone.scan(&third).unwrap_err(), TrialError::Rejected);
    assert_eq!(phone.store.load().unwrap(), before);
    assert_eq!(phone.count(), 0);
}

#[test]
fn a_relationship_of_a_failed_pairing_is_refused_in_a_later_pairing() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let last = until_last(&a, &b, [Choice::NewContact, Choice::NewContact]).unwrap();
    let id = last.contact.unwrap().relationship_id;
    b.open().close_pairing().unwrap();
    refuses_relationship(&c, &b, id.try_into().unwrap());
}

#[test]
fn a_relationship_that_the_phone_made_as_initiator_is_refused_after_the_contact_is_removed() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = b.link(&a).unwrap();
    b.open().remove_device(id.clone()).unwrap();
    assert_eq!(b.count(), 0);
    refuses_relationship(&c, &b, id.try_into().unwrap());
}

/// A journal of an earlier build has no used relationships.
#[test]
fn a_removed_contact_from_an_earlier_build_keeps_its_relationship_used() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let forget = |s: &mut crate::session::Session| {
        s.journal.used.clear();
        Ok(())
    };
    b.open().run(forget).unwrap();
    b.open().remove_device(id.clone()).unwrap();
    refuses_relationship(&c, &b, id.try_into().unwrap());
}

#[test]
fn an_exact_copy_of_the_accepted_confirmation_is_a_resend() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let first = a.start(Choice::NewContact).unwrap();
    a.scan(&b.join(Choice::NewContact, &first).unwrap())
        .unwrap();
    let third = a.confirm().unwrap();
    let review = b.scan(&third).unwrap();
    let before = b.store.load().unwrap();
    assert_eq!(b.scan(&third).unwrap(), review);
    assert_eq!(b.store.load().unwrap(), before);
    a.scan(&b.confirm().unwrap()).unwrap();
    let done = b.scan(&a.confirm().unwrap()).unwrap();
    let own = a.open().contacts().unwrap()[0].relationship_id.clone();
    assert_eq!(done.contact.unwrap().relationship_id, own);
}

#[test]
fn a_new_relationship_after_a_key_change_ends_the_selection_and_keeps_the_used_values() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let old = a.link(&b).unwrap();
    a.open().start_device_rotation(false).unwrap();
    super::rotation::rotate(&a, &b, &old);
    let e = a.open();
    let first = e.start_pairing(name("Alice"), change(&old)).unwrap();
    let second = b.join(change(&old), &first).unwrap();
    e.receive_pairing(second.packet).unwrap();
    b.scan(&e.confirm_pairing(a.native()).unwrap()).unwrap();
    e.receive_pairing(b.confirm().unwrap().packet).unwrap();
    e.select(old.clone()).unwrap();
    let fifth = e.confirm_pairing(a.native()).unwrap();
    assert_eq!(e.contacts().unwrap().len(), 1);
    let new = b.scan(&fifth).unwrap().contact.unwrap().relationship_id;
    assert_ne!(new, old);
    for phone in [&a, &b] {
        let kept = |s: &mut crate::session::Session| Ok(!s.journal.pins[0].rotation.is_empty());
        assert!(phone.open().run(kept).unwrap());
    }
    a.open().close_pairing().unwrap();
    super::rotation::rotate(&a, &b, &new);
    a.selected(&new).request(TrialIntent::ContactCheck).unwrap();
}

#[test]
fn a_replaced_contact_ends_in_the_commit_that_adds_the_new_phone() {
    let (a, b, new) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let old = a.link(&b).unwrap();
    a.selected(&old).request_payment(draft()).unwrap();
    let last = until_last(&new, &a, [Choice::NewContact, replace(&old)]).unwrap();
    assert_eq!(a.saved().replaced_name.as_deref(), Some("Phone BORIS"));
    let exchange = a.open();
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(exchange.receive_pairing(last.packet.clone()).is_err());
    a.store.fail.store(false, Ordering::SeqCst);
    assert_eq!(a.open().contacts().unwrap()[0].relationship_id, old);
    let id = a.scan(&last).unwrap().contact.unwrap().relationship_id;
    let contacts = a.open().contacts().unwrap();
    assert_eq!(contacts.len(), 1);
    assert_eq!(contacts[0].relationship_id, id);
    let saved = a.open().saved_devices().unwrap();
    assert_eq!(saved.iter().filter(|device| device.blocked).count(), 1);
    let history = a.open().history().unwrap();
    assert!(history.iter().all(|row| row.status == TrialStatus::Revoked));
    assert!(a.link(&b).is_err());
}

#[test]
fn a_linked_phone_and_a_blocked_contact_cannot_get_a_new_relationship() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let first = a.start(change(&id)).unwrap();
    assert_eq!(first.stage, Stage::Offer);
    a.open().revoke(id.clone()).unwrap();
    assert!(a.open().current_pairing().unwrap().is_none());
    assert_eq!(a.start(change(&id)).unwrap_err(), TrialError::Stale);

    let (c, d) = (Phone::new(3), Phone::new(4));
    let id = c.link(&d).unwrap();
    let proof = d.open().device_proof(id.clone(), d.native()).unwrap();
    c.open()
        .admit_device(id.clone(), proof, c.native())
        .unwrap();
    for choice in [change(&id), replace(&id)] {
        assert_eq!(c.start(choice).unwrap_err(), TrialError::Rejected);
    }
}

/// Pairs two phones in person with a policy of these intent types. Returns the
/// contact and the permissions that the responder reviewed.
pub(super) fn meet_with_policy(
    a: &Phone,
    b: &Phone,
    intents: &[u64],
) -> (Vec<u8>, Vec<TrialPermission>) {
    let first = a.start(Choice::NewContact).unwrap();
    a.open()
        .run(|s| {
            let version = PolicyVersion::new(1);
            let policy = RelationshipPolicy::new(version, intents, &[], false)?;
            s.journal.meeting.as_mut().unwrap().limit(policy);
            Ok(())
        })
        .unwrap();
    a.scan(&b.join(Choice::NewContact, &first).unwrap())
        .unwrap();
    let review = b.scan(&a.confirm().unwrap()).unwrap();
    a.scan(&b.confirm().unwrap()).unwrap();
    let done = b.scan(&a.confirm().unwrap()).unwrap();
    (done.contact.unwrap().relationship_id, review.permissions)
}

#[test]
fn the_accepted_policy_limits_the_requests_of_both_phones() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let (id, permissions) = meet_with_policy(&a, &b, &[1]);
    let only = TrialPermission {
        kind: Kind::ContactCheck,
        deferred: false,
    };
    assert_eq!(permissions, vec![only]);
    for phone in [&a, &b] {
        let payment = phone.selected(&id).request_payment(draft());
        assert_eq!(payment, Err(TrialError::Rejected));
        let later = phone.selected(&id).request_deferred();
        assert_eq!(later, Err(TrialError::Rejected));
    }
    let request = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let peer = b.selected(&id);
    let review = peer.review(request).unwrap();
    let reply = peer.decide(review.operation_id, TrialDecision::Approve);
    a.selected(&id).accept(reply.unwrap()).unwrap();
}

#[test]
fn a_session_without_a_store_cannot_pair() {
    let a = TrialExchange::new(Phone::new(1).native(), 1).unwrap();
    assert_eq!(
        a.start_pairing(name("a"), Choice::NewContact).unwrap_err(),
        TrialError::Unavailable
    );
}
