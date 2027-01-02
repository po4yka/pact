// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialIntent};
use crate::{
    TrialContactLink, TrialFactStatus, TrialFactSubject, TrialIntroduction, TrialTrustState,
};

struct Circle {
    broker: Phone,
    secondary: Phone,
    contact: Phone,
    link: Vec<u8>,
    original: Vec<u8>,
}

impl Circle {
    fn paired() -> Self {
        let (broker, secondary, contact) = (Phone::new(1), Phone::new(2), Phone::new(3));
        let link = broker.link(&secondary).unwrap();
        let original = broker.link(&contact).unwrap();
        Self {
            broker,
            secondary,
            contact,
            link,
            original,
        }
    }
    fn admit(&self) {
        let proof = self
            .secondary
            .open()
            .device_proof(self.link.clone(), self.secondary.native())
            .unwrap();
        let event = self
            .broker
            .open()
            .admit_device(self.link.clone(), proof, self.broker.native())
            .unwrap();
        self.secondary.open().accept_device(event).unwrap();
    }
    fn final_packet(&self) -> TrialIntroduction {
        self.admit();
        let request = self.start().unwrap();
        let tasks = self.broker.open().recovery_tasks().unwrap();
        assert_eq!(tasks.len(), 1);
        assert_eq!(tasks[0].kind, crate::TrialRecoveryKind::Introduction);
        assert_eq!(tasks[0].relationship_id, Vec::<u8>::new());
        assert_eq!(self.start().unwrap().packet, request.packet);
        let consent = accept(&self.contact, &self.original, request, 1);
        let disclosure = accept(&self.broker, &self.link, consent, 2);
        let offer = accept(&self.secondary, &self.link, disclosure, 3);
        let forward = accept(&self.broker, &self.link, offer, 4);
        let reply = accept(&self.contact, &self.original, forward, 5);
        let proof = accept(&self.secondary, &self.link, reply, 6);
        for phone in [&self.secondary, &self.contact] {
            assert_eq!(phone.open().contacts().unwrap().len(), 1);
            assert_eq!(phone.open().introduced_contacts().unwrap().len(), 0);
        }
        accept(&self.contact, &self.original, proof, 7)
    }

    fn start(&self) -> crate::error::Result<TrialIntroduction> {
        self.broker.open().introduce_contact(
            self.link.clone(),
            self.original.clone(),
            self.broker.native(),
        )
    }
}

fn accept(phone: &Phone, id: &[u8], input: TrialIntroduction, step: u32) -> TrialIntroduction {
    assert_eq!(input.step, step);
    assert!(!input.packet.is_empty() && input.packet.len() <= 65_536);
    let preview = phone
        .open()
        .preview_introduction(id.to_vec(), input.packet.clone())
        .unwrap();
    assert_eq!(preview.step, step);
    assert_eq!(preview.packet.len(), 0);
    let output = phone
        .open()
        .advance_introduction(id.to_vec(), input.packet.clone(), phone.native())
        .unwrap();
    let retry = phone
        .open()
        .advance_introduction(id.to_vec(), input.packet, phone.native())
        .unwrap();
    assert_eq!(output.packet, retry.packet);
    assert_eq!(
        output.packet,
        phone.open().current_introduction().unwrap().unwrap().packet
    );
    output
}

#[test]
fn introduced_contacts_activate_only_after_direct_challenges_and_work_after_restart() {
    let f = Circle::paired();
    assert!(f.start().is_err());
    let ack = f.final_packet();
    assert_eq!(f.contact.open().device_links().unwrap().len(), 1);
    assert_eq!(f.secondary.open().introduced_contacts().unwrap().len(), 0);
    let done = accept(&f.secondary, &f.link, ack, 8);
    assert_eq!(done.step, 9);
    assert_eq!(done.packet.len(), 0);
    for phone in [&f.secondary, &f.contact, &f.broker] {
        phone.open().cancel_introduction().unwrap();
        assert!(phone.open().current_introduction().unwrap().is_none());
        assert_eq!(phone.open().contacts().unwrap().len(), 2);
    }
    direct_request(&f);
}

fn direct_request(f: &Circle) {
    let id = f
        .secondary
        .open()
        .introduced_contacts()
        .unwrap()
        .pop()
        .unwrap();
    assert_eq!(
        f.contact.open().introduced_contacts().unwrap(),
        vec![id.clone()]
    );
    assert_ne!(id, f.original);
    for saved in f.contact.open().snapshot(None).unwrap().contacts {
        assert_eq!(saved.introduced, saved.contact.relationship_id == id);
    }
    for (sender, responder) in [(&f.secondary, &f.contact), (&f.contact, &f.secondary)] {
        let packet = sender
            .selected(&id)
            .request(TrialIntent::ContactCheck)
            .unwrap();
        let receiver = responder.selected(&id);
        let review = receiver.review(packet).unwrap();
        assert_eq!(review.requester_trust, TrialTrustState::Introduced);
        let receiver = responder.open();
        let review = receiver.select(id.clone()).unwrap().review.unwrap();
        assert_eq!(review.requester_trust, TrialTrustState::Introduced);
        let reply = receiver
            .decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
        let result = sender.selected(&id).accept(reply).unwrap();
        assert_eq!(result.decision, Some(TrialDecision::Approve));
        assert_eq!(result.headline, Some(0));
        assert_eq!(
            result.facts[0].subject,
            TrialFactSubject::ContactLink {
                link: TrialContactLink::Introduced
            }
        );
        assert_eq!(result.facts[0].status, TrialFactStatus::NeedsAttention);
    }
}

#[test]
fn introduction_rejects_changed_packets_wrong_recipient_and_cancelled_consent() {
    let f = Circle::paired();
    f.admit();
    let request = f.start().unwrap().packet;
    let mut bad = request.clone();
    *bad.last_mut().unwrap() ^= 1;
    assert!(
        f.contact
            .open()
            .preview_introduction(f.original.clone(), bad)
            .is_err()
    );
    assert!(
        f.secondary
            .open()
            .advance_introduction(f.link.clone(), request.clone(), f.secondary.native())
            .is_err()
    );
    let consent = f
        .contact
        .open()
        .advance_introduction(f.original.clone(), request.clone(), f.contact.native())
        .unwrap();
    f.contact.open().cancel_introduction().unwrap();
    assert!(
        f.contact
            .open()
            .advance_introduction(f.original.clone(), request, f.contact.native())
            .is_err()
    );
    f.broker.open().revoke(f.original.clone()).unwrap();
    assert!(f.broker.open().current_introduction().unwrap().is_none());
    assert!(
        f.broker
            .open()
            .advance_introduction(f.link, consent.packet, f.broker.native())
            .is_err()
    );
    assert_eq!(f.secondary.open().contacts().unwrap().len(), 1);
}

#[test]
fn introduction_expires_on_either_clock_or_boot_and_failed_commit_returns_no_packet() {
    let f = Circle::paired();
    f.admit();
    f.broker.store.fail.store(true, Ordering::SeqCst);
    assert!(f.start().is_err());
    f.broker.store.fail.store(false, Ordering::SeqCst);
    assert!(f.broker.open().current_introduction().unwrap().is_none());
    let request = f.start().unwrap();
    let consent = accept(&f.contact, &f.original, request, 1);
    f.contact.store.boot.store(1, Ordering::SeqCst);
    assert!(f.contact.open().current_introduction().unwrap().is_none());
    f.broker.clock.store(300_000, Ordering::SeqCst);
    assert!(f.broker.open().current_introduction().unwrap().is_none());
    assert!(
        f.broker
            .open()
            .advance_introduction(f.link, consent.packet, f.broker.native())
            .is_err()
    );
}

#[test]
fn only_in_person_contacts_can_be_introduced_to_another_phone() {
    let f = Circle::paired();
    accept(&f.secondary, &f.link, f.final_packet(), 8);
    f.contact.open().cancel_introduction().unwrap();
    let original = f
        .contact
        .open()
        .introduced_contacts()
        .unwrap()
        .pop()
        .unwrap();
    let secondary = Phone::new(4);
    let link = secondary.link(&f.contact).unwrap();
    let next = Circle {
        broker: f.contact,
        secondary,
        contact: f.secondary,
        link,
        original,
    };
    next.admit();
    assert!(matches!(next.start(), Err(super::TrialError::Rejected)));
    assert!(next.broker.open().current_introduction().unwrap().is_none());
}

#[test]
fn unrelated_changes_preserve_the_final_packet_and_relevant_changes_clear_it() {
    let f = Circle::paired();
    let ack = f.final_packet();
    let other = Phone::new(4).link(&f.contact).unwrap();
    let unrelated = f.broker.link(&Phone::new(5)).unwrap();
    f.contact
        .open()
        .start_rotation(other, f.contact.native())
        .unwrap();
    f.broker.open().revoke(unrelated).unwrap();
    assert_eq!(
        f.broker
            .open()
            .current_introduction()
            .unwrap()
            .unwrap()
            .step,
        5
    );
    let saved = f.contact.open().current_introduction().unwrap().unwrap();
    assert_eq!(saved.packet, ack.packet);
    accept(&f.secondary, &f.link, saved, 8);
    let new_id = f
        .contact
        .open()
        .introduced_contacts()
        .unwrap()
        .pop()
        .unwrap();
    f.contact.open().revoke(new_id).unwrap();
    assert!(f.contact.open().current_introduction().unwrap().is_none());
}

#[test]
fn outgoing_instructions_show_the_recipient_without_changing_the_preview() {
    let f = Circle::paired();
    f.admit();
    let mut input = f.start().unwrap();
    for (phone, id) in [
        (&f.contact, &f.original),
        (&f.broker, &f.link),
        (&f.secondary, &f.link),
    ] {
        let recipient = phone.selected(id).contact().unwrap().unwrap();
        let preview = phone
            .open()
            .preview_introduction(id.clone(), input.packet.clone())
            .unwrap();
        assert_ne!(preview.peer_id, recipient.device_id);
        let retry_packet = input.packet.clone();
        let step = input.step;
        input = accept(phone, id, input, step);
        let retry = phone
            .open()
            .advance_introduction(id.clone(), retry_packet.clone(), phone.native())
            .unwrap();
        let saved = phone.open().current_introduction().unwrap().unwrap();
        for view in [&input, &retry, &saved] {
            assert_eq!(view.peer_id, recipient.device_id);
            assert_eq!(view.peer_name, recipient.device_name);
        }
        let replay = phone
            .open()
            .preview_introduction(id.clone(), retry_packet)
            .unwrap();
        assert_eq!(replay.peer_id, preview.peer_id);
    }
}

#[test]
fn a_lost_final_packet_can_be_recovered_only_with_fresh_consent() {
    let f = Circle::paired();
    let lost = f.final_packet();
    let pinned = f.contact.open().introduced_contacts().unwrap();
    let waiting = f.contact.selected(&pinned[0]).request_deferred().unwrap();
    for phone in [&f.broker, &f.contact, &f.secondary] {
        phone.clock.store(300_000, Ordering::SeqCst);
        phone.store.boot.store(1, Ordering::SeqCst);
        assert!(phone.open().current_introduction().unwrap().is_none());
    }
    assert!(
        f.secondary
            .open()
            .advance_introduction(f.link.clone(), lost.packet, f.secondary.native())
            .is_err()
    );
    retry_after_loss(&f);
    assert_eq!(f.secondary.open().introduced_contacts().unwrap(), pinned);
    assert_eq!(f.contact.open().introduced_contacts().unwrap(), pinned);
    assert_eq!(
        f.contact.open().select(pinned[0].clone()).unwrap().outgoing,
        Some(waiting.clone())
    );
    let device = f.secondary.selected(&pinned[0]);
    let review = device.review(waiting).unwrap();
    let response = device
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    assert_eq!(
        f.contact
            .selected(&pinned[0])
            .accept(response)
            .unwrap()
            .decision,
        Some(TrialDecision::Approve)
    );
}

#[test]
fn a_new_introduction_cannot_reopen_a_blocked_secondary() {
    let f = Circle::paired();
    let _ = f.final_packet();
    let pin = f
        .contact
        .open()
        .introduced_contacts()
        .unwrap()
        .pop()
        .unwrap();
    f.contact.open().revoke(pin).unwrap();
    f.broker.open().cancel_introduction().unwrap();
    let request = f.start().unwrap();
    assert!(
        f.contact
            .open()
            .preview_introduction(f.original, request.packet)
            .is_err()
    );
}

fn retry_after_loss(f: &Circle) {
    let consent = accept(&f.contact, &f.original, f.start().unwrap(), 1);
    let disclosure = accept(&f.broker, &f.link, consent, 2);
    let offer = accept(&f.secondary, &f.link, disclosure, 3);
    let forward = accept(&f.broker, &f.link, offer, 4);
    let reply = accept(&f.contact, &f.original, forward, 5);
    let proof = accept(&f.secondary, &f.link, reply, 6);
    let ack = accept(&f.contact, &f.original, proof, 7);
    accept(&f.secondary, &f.link, ack, 8);
}

#[test]
fn a_retried_acknowledgement_preserves_an_unanswered_first_rotation_offer() {
    let f = Circle::paired();
    let _ = f.final_packet();
    let id = f
        .contact
        .open()
        .introduced_contacts()
        .unwrap()
        .pop()
        .unwrap();
    let offer = f
        .contact
        .open()
        .start_rotation(id.clone(), f.contact.native())
        .unwrap();
    for phone in [&f.broker, &f.secondary] {
        phone.open().cancel_introduction().unwrap();
    }
    retry_after_loss(&f);
    let saved = f.contact.open().current_rotation(id.clone()).unwrap();
    assert_eq!(offer.packet, saved.packet);
    assert!(f.contact.open().select(id.clone()).is_err());
    f.secondary
        .open()
        .advance_rotation(id, saved.packet, f.secondary.native())
        .unwrap();
}
