// SPDX-License-Identifier: MPL-2.0

//! The wait of a remote contact (ADR-053, check 3).

use super::{Ordering, Phone, TrialDecision, TrialIntent, draft, remote, request_types};
use crate::{
    TrialError, TrialIntentKind as Kind, TrialRequestAccess, journal::reading, signer::local_time,
};

const DAY: u64 = 86_400_000;
const HOUR: u64 = 3_600_000;
/// The UTC time of the fake clock at its start.
const BASE: u64 = 1_800_000_000_000;

fn pair() -> (Phone, Phone) {
    (Phone::new(1), Phone::new(2))
}

fn at(phones: &[&Phone], millis: u64) {
    for phone in phones {
        phone.clock.store(millis, Ordering::SeqCst);
    }
}

/// Moves the UTC clock without the elapsed time. The value is signed.
fn shift(phone: &Phone, millis: i64) {
    phone
        .hooks
        .utc_shift
        .store(millis.cast_unsigned(), Ordering::SeqCst);
}

fn restart(phone: &Phone) {
    phone.store.boot.fetch_add(1, Ordering::SeqCst);
}

fn access(phone: &Phone, id: &[u8]) -> TrialRequestAccess {
    phone.open().request_access(id.to_vec()).unwrap()
}

fn waiting(phone: &Phone, id: &[u8], opens: u64) {
    assert_eq!(
        access(phone, id),
        TrialRequestAccess {
            kinds: vec![Kind::ContactCheck],
            opens_millis: Some(opens),
        }
    );
    let refused = phone
        .selected(id)
        .request_terms(request_types::number(), false);
    assert_eq!(
        refused,
        Err(TrialError::NotOpen {
            opens_millis: opens
        })
    );
}

fn open(phone: &Phone, id: &[u8]) {
    assert_eq!(
        access(phone, id),
        TrialRequestAccess {
            kinds: vec![
                Kind::ContactCheck,
                Kind::ClaimConfirmation,
                Kind::DetailsConfirmation,
                Kind::PaymentOpinion,
            ],
            opens_millis: None,
        }
    );
}

#[test]
fn the_other_requests_open_one_day_after_the_acceptance() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    at(&[&a, &b], DAY - 1000);
    waiting(&a, &id, BASE + DAY);
    waiting(&b, &id, BASE + DAY);
    assert_eq!(
        a.selected(&id).request_payment(draft()),
        Err(TrialError::NotOpen {
            opens_millis: BASE + DAY
        })
    );
    a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    a.selected(&id).cancel_pending().unwrap();
    let packet = a.selected(&id).request_deferred().unwrap();
    b.selected(&id).review(packet).unwrap();
    let peer = b.open();
    let review = peer.select(id.clone()).unwrap().review.unwrap();
    let reply = peer.decide(review.operation_id, TrialDecision::Approve);
    let result = a.selected(&id).accept(reply.unwrap()).unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Approve));

    at(&[&a, &b], DAY + 1000);
    open(&a, &id);
    for deferred in [false, true] {
        for terms in [request_types::number(), request_types::opinion()] {
            request_types::exchange(&a, &b, &id, terms, deferred, TrialDecision::Approve);
        }
    }
    let packet = a.selected(&id).request_payment(draft()).unwrap();
    b.selected(&id).review(packet).unwrap();
    a.selected(&id).cancel_pending().unwrap();
    let action = crate::TrialReviewTerms::ActionApproval {
        action: crate::TrialAction {
            kind: crate::TrialActionKind::CollectChild,
            subject: "Child".into(),
            place: "School".into(),
            at_utc: "2027-01-02 10:00".into(),
        },
    };
    assert_eq!(
        a.selected(&id).request_action(action),
        Err(TrialError::Rejected)
    );
}

/// Before its own end the receiver refuses each early type, and keeps no review
/// and no decision.
#[test]
fn each_phone_counts_from_its_own_acceptance() {
    let (a, b) = pair();
    let id = remote::contact_later(&a, &b, HOUR);
    at(&[&a, &b], DAY + 1000);
    open(&a, &id);
    waiting(&b, &id, BASE + HOUR + DAY);
    let refused = |packet: Vec<u8>| {
        assert_eq!(
            b.selected(&id).review(packet),
            Err(TrialError::NotOpen {
                opens_millis: BASE + HOUR + DAY
            })
        );
    };
    refused(a.selected(&id).request_payment(draft()).unwrap());
    a.selected(&id).cancel_pending().unwrap();
    let details = a
        .selected(&id)
        .request_terms(request_types::number(), false);
    refused(details.unwrap());
    a.selected(&id).cancel_pending().unwrap();
    let packet = a
        .selected(&id)
        .request_terms(request_types::opinion(), true)
        .unwrap();
    refused(packet.clone());
    let receiver = b.open();
    assert!(receiver.select(id.clone()).unwrap().review.is_none());
    assert!(receiver.history().unwrap().is_empty());

    at(&[&a, &b], DAY + HOUR - 1000);
    refused(packet.clone());

    at(&[&a, &b], DAY + HOUR + 1000);
    open(&b, &id);
    b.selected(&id).review(packet).unwrap();
}

/// The clock does not go back here, so only the stored reading of the wait can
/// close it. The delivery window alone refuses an earlier clock.
#[test]
fn the_answer_to_a_request_checks_the_wait_again() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    at(&[&a, &b], DAY + 1000);
    let packet = a
        .selected(&id)
        .request_terms(request_types::opinion(), true)
        .unwrap();
    let peer = b.selected(&id);
    let review = peer.review(packet).unwrap();
    peer.run(|s| {
        s.journal.pins[0].wait.as_mut().unwrap().last = BASE + 2 * DAY;
        Ok(())
    })
    .unwrap();
    assert_eq!(
        peer.decide(review.operation_id, TrialDecision::Approve),
        Err(TrialError::NotOpen {
            opens_millis: BASE + 2 * DAY
        })
    );
}

#[test]
fn the_end_of_the_wait_is_exact() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    at(&[&a], DAY - 1);
    waiting(&a, &id, BASE + DAY);
    at(&[&a], DAY);
    open(&a, &id);
}

/// After a restart only UTC is available (ADR-053, Limits).
#[test]
fn a_clock_moved_forward_needs_the_elapsed_time_until_a_restart() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    shift(&a, 2 * DAY.cast_signed());
    waiting(&a, &id, BASE + 3 * DAY);
    at(&[&a], DAY - 1000);
    assert!(access(&a, &id).opens_millis.is_some());
    restart(&a);
    open(&a, &id);

    restart(&b);
    at(&[&b], DAY - 1000);
    waiting(&b, &id, BASE + DAY);
    at(&[&b], DAY + 1000);
    open(&b, &id);
}

#[test]
fn a_clock_moved_back_keeps_the_wait_closed() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    at(&[&a], DAY + 1000);
    open(&a, &id);
    shift(&a, -2000);
    waiting(&a, &id, BASE + DAY);

    at(&[&b], 0);
    shift(&b, 2 * DAY.cast_signed());
    assert!(access(&b, &id).opens_millis.is_some());
    restart(&b);
    shift(&b, DAY.cast_signed() + 1000);
    waiting(&b, &id, BASE + 2 * DAY);
}

/// A remote contact has no wait for these types: it never gets them.
#[test]
fn a_remote_contact_never_gets_the_in_person_types() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    at(&[&a, &b], DAY + 1000);
    for intent in 3..=7 {
        let receiver = b.open();
        let checked = receiver.run(|s| {
            let now = reading(local_time(&receiver)?)?;
            s.journal.check_remote(&id, intent, now)
        });
        assert_eq!(checked, Err(TrialError::Rejected), "{intent}");
    }
}

#[test]
fn a_meeting_in_person_ends_the_wait_at_once() {
    let (a, b) = pair();
    let remote = remote::contact(&a, &b);
    at(&[&a, &b], HOUR);
    waiting(&a, &remote, BASE + DAY);
    let met = a.link(&b).unwrap();
    for phone in [&a, &b] {
        let contacts = phone.open().contacts().unwrap();
        assert_eq!(contacts.len(), 1);
        assert!(contacts[0].remote.is_none());
        assert_eq!(access(phone, &met).opens_millis, None);
    }
    request_types::exchange(
        &a,
        &b,
        &met,
        request_types::number(),
        true,
        TrialDecision::Approve,
    );
}

#[test]
fn a_second_phone_gets_no_remote_contact_from_the_first() {
    let (a, b) = pair();
    let (second, other) = (Phone::new(3), Phone::new(4));
    let link = a.link(&second).unwrap();
    let proof = second
        .open()
        .device_proof(link.clone(), second.native())
        .unwrap();
    let event = a
        .open()
        .admit_device(link.clone(), proof, a.native())
        .unwrap();
    second.open().accept_device(event).unwrap();
    let id = remote::contact(&a, &b);
    for time in [HOUR, DAY + 1000] {
        at(&[&a, &b, &second, &other], time);
        assert!(matches!(
            a.open()
                .introduce_contact(link.clone(), id.clone(), a.native()),
            Err(TrialError::Rejected)
        ));
    }
    let new = remote::contact(&a, &other);
    open(&a, &id);
    waiting(&a, &new, BASE + DAY + 1000 + DAY);
}

/// The trial does not group the phones of one person: each phone is a contact
/// with its own wait.
#[test]
fn a_second_phone_paired_during_the_wait_counts_from_its_own_acceptance() {
    let (a, b) = pair();
    let other = Phone::new(3);
    let first = remote::contact(&a, &b);
    at(&[&a, &other], HOUR);
    let second = remote::contact(&a, &other);
    waiting(&a, &first, BASE + DAY);
    waiting(&a, &second, BASE + HOUR + DAY);
    at(&[&a], DAY);
    open(&a, &first);
    waiting(&a, &second, BASE + HOUR + DAY);
    at(&[&a], DAY + HOUR);
    open(&a, &second);
}

/// Without a meeting, such a contact gets more types only after its removal on
/// both phones and a new remote pairing, which starts a full wait.
#[test]
fn a_contact_of_the_earlier_statement_keeps_contact_checks_only() {
    let (a, b) = pair();
    let id = remote::contact(&a, &b);
    a.open()
        .run(|s| {
            s.journal.pins[0].wait = None;
            Ok(())
        })
        .unwrap();
    at(&[&a, &b], DAY + 1000);
    assert_eq!(
        access(&a, &id),
        TrialRequestAccess {
            kinds: vec![Kind::ContactCheck],
            opens_millis: None,
        }
    );
    assert_eq!(
        a.selected(&id)
            .request_terms(request_types::number(), false),
        Err(TrialError::Rejected)
    );
    a.selected(&id).request(TrialIntent::ContactCheck).unwrap();

    a.open().remove_device(id.clone()).unwrap();
    b.open().remove_device(id).unwrap();
    let again = remote::contact(&a, &b);
    waiting(&a, &again, BASE + 2 * DAY + 1000);
    waiting(&b, &again, BASE + 2 * DAY + 1000);
    at(&[&a, &b], 2 * DAY + 1000);
    open(&a, &again);
}
