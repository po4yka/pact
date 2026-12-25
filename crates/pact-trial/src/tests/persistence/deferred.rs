// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialError, TrialExchange, TrialStatus, draft};
use crate::{TrialFactStatus, TrialFactSubject, TrialFreshnessProfile, TrialReviewTerms};

const HOUR: u64 = 3_600_000;

#[test]
fn the_signed_day_survives_reboots_at_both_ends_and_reports_the_delay() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_payment_deferred(draft()).unwrap();
    a.clock.store(HOUR, Ordering::SeqCst);
    a.store.boot.store(1, Ordering::SeqCst);
    assert_eq!(
        a.open().select(id.clone()).unwrap().outgoing,
        Some(packet.clone())
    );
    b.clock.store(HOUR, Ordering::SeqCst);
    let review = b.selected(&id).review(packet.clone()).unwrap();
    assert_eq!(review.freshness, TrialFreshnessProfile::Deferred);
    assert!(matches!(
        review.terms,
        TrialReviewTerms::ClaimConfirmation { .. }
    ));
    b.store.boot.store(1, Ordering::SeqCst);
    b.clock.store(2 * HOUR, Ordering::SeqCst);
    let responder = b.open();
    let saved = responder.select(id.clone()).unwrap().review.unwrap();
    assert_eq!(saved.expires_at, review.expires_at);
    assert_eq!(saved.terms, review.terms);
    let reply = responder
        .decide(saved.operation_id, TrialDecision::Approve)
        .unwrap();
    b.store.boot.store(2, Ordering::SeqCst);
    assert_eq!(
        b.open().select(id.clone()).unwrap().reply,
        Some(reply.clone())
    );
    a.clock.store(3 * HOUR, Ordering::SeqCst);
    let result = a.selected(&id).accept(reply.clone()).unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Approve));
    assert!(result.facts.iter().any(|fact| {
        fact.status == TrialFactStatus::NeedsAttention
            && fact.subject
                == TrialFactSubject::Freshness {
                    profile: TrialFreshnessProfile::Deferred,
                    delay_seconds: Some(10800),
                }
    }));
    assert!(a.selected(&id).accept(reply).is_err());
    assert!(b.selected(&id).review(packet).is_err());
}

#[test]
fn delayed_delivery_and_retries_never_restart_the_deadline() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_deferred().unwrap();
    b.clock.store(24 * HOUR - 1, Ordering::SeqCst);
    let review = b.selected(&id).review(packet).unwrap();
    assert_eq!(review.freshness, TrialFreshnessProfile::Deferred);
    assert_eq!(review.terms, TrialReviewTerms::ContactCheck);
    for phone in [&a, &b] {
        phone.store.boot.store(1, Ordering::SeqCst);
        phone.clock.store(24 * HOUR, Ordering::SeqCst);
        let resume = phone.open().select(id.clone()).unwrap();
        assert!(resume.outgoing.is_none() && resume.review.is_none());
        assert_eq!(
            phone.open().history().unwrap()[0].status,
            TrialStatus::Expired
        );
    }
    assert!(
        b.selected(&id)
            .decide(review.operation_id, TrialDecision::Approve)
            .is_err()
    );
}

#[test]
fn rolling_back_utc_across_a_reboot_closes_even_a_deferred_operation() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_deferred().unwrap();
    a.clock.store(HOUR, Ordering::SeqCst);
    assert_eq!(a.open().select(id.clone()).unwrap().outgoing, Some(packet));
    a.store.boot.store(1, Ordering::SeqCst);
    a.clock.store(HOUR - 1, Ordering::SeqCst);
    assert!(a.open().select(id.clone()).unwrap().outgoing.is_none());
    a.clock.store(HOUR, Ordering::SeqCst);
    assert_eq!(a.open().history().unwrap()[0].status, TrialStatus::Expired);
}

#[test]
fn only_a_persistent_contact_can_sign_a_valid_deferred_draft() {
    let a = Phone::new(1);
    let ephemeral = TrialExchange::new(a.native(), 1).unwrap();
    assert_eq!(ephemeral.request_deferred(), Err(TrialError::Unavailable));
    assert_eq!(
        ephemeral.request_payment_deferred(draft()),
        Err(TrialError::Unavailable)
    );
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    let mut invalid = draft();
    invalid.amount.clear();
    assert_eq!(
        e.request_payment_deferred(invalid),
        Err(TrialError::Rejected)
    );
    assert!(e.history().unwrap().is_empty());
    let packet = e.request_payment_deferred(draft()).unwrap();
    b.clock.store(24 * HOUR, Ordering::SeqCst);
    assert!(b.selected(&id).review(packet).is_err());
}

#[test]
fn retirement_cutoff_applies_while_confirming_a_delayed_review() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    a.open().start_device_rotation(false).unwrap();
    a.clock.store(HOUR, Ordering::SeqCst);
    b.clock.store(HOUR, Ordering::SeqCst);
    let packet = b.selected(&id).request_deferred().unwrap();
    super::rotation::rotate(&a, &b, &id);
    a.clock.store(24 * HOUR - 1, Ordering::SeqCst);
    a.selected(&id).review(packet).unwrap();
    let native = a.native();
    native.hooks.advance_on_sign.set(24 * HOUR).unwrap();
    let prompts = native.log.clone();
    let responder = TrialExchange::persistent(native, 2, Box::new(a.store.clone())).unwrap();
    let review = responder.select(id.clone()).unwrap().review.unwrap();
    assert!(
        responder
            .decide(review.operation_id, TrialDecision::Approve)
            .is_err()
    );
    assert_eq!(prompts.lock().unwrap().len(), 1);
    assert!(a.open().select(id).unwrap().reply.is_none());
    assert_eq!(a.open().history().unwrap()[0].status, TrialStatus::Expired);
}
