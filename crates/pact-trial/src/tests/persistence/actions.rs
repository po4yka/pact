// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialError};
use crate::{
    TrialAction, TrialActionKind, TrialFactSubject, TrialIntentKind, TrialReviewTerms,
    trial_action_preview,
};

fn action() -> TrialAction {
    TrialAction {
        kind: TrialActionKind::CollectChild,
        subject: "Ana".into(),
        place: "Main gate".into(),
        at_utc: "2027-04-07 15:45".into(),
    }
}

#[test]
fn each_proposal_keeps_its_signed_terms_across_restarts_and_restores() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let target = a.link(&c).unwrap();
    let device = a.open().device_target(target).unwrap();
    let cases = [
        (
            TrialIntentKind::ActionApproval,
            TrialReviewTerms::ActionApproval {
                action: trial_action_preview(action()).unwrap(),
            },
            TrialDecision::Approve,
        ),
        (
            TrialIntentKind::DeviceAdmission,
            TrialReviewTerms::DeviceAdmission {
                device: device.clone(),
            },
            TrialDecision::Decline,
        ),
        (
            TrialIntentKind::DeviceRevocation,
            TrialReviewTerms::DeviceRevocation { device },
            TrialDecision::Approve,
        ),
    ];
    exchange(&a, &b, &id, &cases);
    assert_eq!(a.open().contacts().unwrap().len(), 2);
    assert_eq!(b.open().contacts().unwrap().len(), 1);
    check_restore(&a, &cases);
}

type Case = (TrialIntentKind, TrialReviewTerms, TrialDecision);
fn exchange(a: &Phone, b: &Phone, id: &[u8], cases: &[Case]) {
    for (kind, terms, decision) in cases {
        let request = a.selected(id).request_action(terms.clone()).unwrap();
        assert_eq!(
            a.open().select(id.to_vec()).unwrap().outgoing.as_ref(),
            Some(&request)
        );
        let review = b.selected(id).review(request.clone()).unwrap();
        assert_eq!(&review.terms, terms);
        let receiver = b.open();
        let again = receiver.select(id.to_vec()).unwrap().review.unwrap();
        assert_eq!(&again.terms, terms);
        let reply = receiver.decide(again.operation_id, *decision).unwrap();
        let result = a.selected(id).accept(reply).unwrap();
        assert_eq!(result.decision, Some(*decision));
        assert!(result.facts.iter().any(|fact| fact.subject
            == TrialFactSubject::Meaning {
                intent: *kind,
                decision: Some(*decision)
            }));
        assert!(b.selected(id).review(request).is_err());
        for phone in [a, b] {
            let row = phone.open().history().unwrap().remove(0);
            assert_eq!(row.kind, *kind);
            assert_eq!(row.extra.as_ref(), Some(terms));
            assert!(!row.is_payment);
        }
    }
}

fn check_restore(a: &Phone, cases: &[Case]) {
    let d = Phone::new(4);
    let archive = a.open().export_archive(true).unwrap();
    d.open()
        .restore_archive(
            archive.file().unwrap(),
            archive.take_recovery_key().unwrap(),
            "New".into(),
        )
        .unwrap();
    let data = d.open().recovered_data().unwrap();
    assert_eq!(data.history.len(), cases.len());
    for (row, (kind, terms, _)) in data.history.iter().zip(cases.iter().rev()) {
        assert_eq!(row.kind, *kind);
        assert_eq!(row.extra.as_ref(), Some(terms));
    }
    for phone in [a, &d] {
        phone
            .clock
            .store(pact_trust::TERMS_MILLIS, Ordering::SeqCst);
    }
    for rows in [
        a.open().history().unwrap(),
        d.open().recovered_data().unwrap().history,
    ] {
        for (row, (kind, _, _)) in rows.iter().zip(cases.iter().rev()) {
            assert_eq!(row.kind, *kind);
            assert!(row.extra.is_none());
        }
    }
}

#[test]
fn revoking_the_responder_closes_the_proposal_but_keeps_the_target_active() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let responder = a.link(&b).unwrap();
    let target = a.link(&c).unwrap();
    let device = a.open().device_target(target.clone()).unwrap();
    let proposal = TrialReviewTerms::DeviceRevocation {
        device: device.clone(),
    };
    a.selected(&responder)
        .request_action(proposal.clone())
        .unwrap();
    a.open().revoke(responder).unwrap();
    assert_eq!(a.open().device_target(target).unwrap(), device);
    let rows = a.open().history().unwrap();
    assert_eq!(rows.len(), 2);
    assert_eq!(rows[1].extra.as_ref(), Some(&proposal));

    let archive = a.open().export_archive(false).unwrap();
    let restored = Phone::new(4);
    restored
        .open()
        .restore_archive(
            archive.file().unwrap(),
            archive.take_recovery_key().unwrap(),
            "New".into(),
        )
        .unwrap();
    for phone in [&a, &restored] {
        phone
            .clock
            .store(pact_trust::TERMS_MILLIS, Ordering::SeqCst);
    }
    for history in [
        a.open().history().unwrap(),
        restored.open().recovered_data().unwrap().history,
    ] {
        assert_eq!(history.len(), 2);
        assert_eq!(history[0].kind, TrialIntentKind::ContactCheck);
        assert_eq!(history[1].kind, TrialIntentKind::DeviceRevocation);
        for row in history {
            assert_eq!(row.status, crate::TrialStatus::Revoked);
            assert!(row.extra.is_none());
        }
    }
}

#[test]
fn invalid_drafts_cannot_trigger_a_signature_or_downgrade_to_a_check() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let exchange = a.selected(&id);
    let mut invalid = action();
    invalid.place.push('\u{202e}');
    assert_eq!(
        trial_action_preview(invalid.clone()),
        Err(TrialError::Rejected)
    );
    for terms in [
        TrialReviewTerms::ContactCheck,
        TrialReviewTerms::ClaimConfirmation {
            payment: super::draft(),
        },
        TrialReviewTerms::ActionApproval { action: invalid },
    ] {
        assert_eq!(exchange.request_action(terms), Err(TrialError::Rejected));
    }
    assert!(exchange.history().unwrap().is_empty());
    let mut valid = action();
    valid.kind = TrialActionKind::HandOverKeys;
    assert_eq!(format!("{valid:?}"), "TrialAction(..)");
    let terms = TrialReviewTerms::ActionApproval { action: valid };
    let request = exchange.request_action(terms.clone()).unwrap();
    assert_eq!(b.selected(&id).review(request).unwrap().terms, terms);
}

#[test]
fn a_proposal_requires_the_active_target_and_its_exact_bundle() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let target = a.link(&c).unwrap();
    let device = a.open().device_target(target.clone()).unwrap();
    assert_eq!(format!("{device:?}"), "TrialDeviceTarget(..)");
    let mut wrong = device.clone();
    wrong.bundle_hash = a.open().device_target(id.clone()).unwrap().bundle_hash;
    assert_eq!(
        a.selected(&id)
            .request_action(TrialReviewTerms::DeviceAdmission { device: wrong }),
        Err(TrialError::Rejected)
    );
    let mut malformed = device.clone();
    malformed.device_id = malformed.device_id.replace(' ', "");
    assert_eq!(
        a.selected(&id)
            .request_action(TrialReviewTerms::DeviceRevocation { device: malformed }),
        Err(TrialError::Rejected)
    );
    a.open().revoke(target.clone()).unwrap();
    assert_eq!(a.open().device_target(target), Err(TrialError::Stale));
    assert_eq!(
        a.selected(&id)
            .request_action(TrialReviewTerms::DeviceRevocation { device }),
        Err(TrialError::Stale)
    );
    assert_eq!(a.open().history().unwrap().len(), 1);
}

#[test]
fn revocation_during_a_proposal_stops_the_second_signature_on_both_devices() {
    for incoming in [false, true] {
        let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
        let id = a.link(&b).unwrap();
        let target = a.link(&c).unwrap();
        let device = a.open().device_target(target.clone()).unwrap();
        let proposal = TrialReviewTerms::DeviceAdmission { device };
        let phone = if incoming { &b } else { &a };
        let native = phone.native();
        let calls = native.log.clone();
        let hooks = native.hooks.clone();
        let exchange =
            crate::TrialExchange::persistent(native, 2, Box::new(phone.store.clone())).unwrap();
        exchange.select(id.clone()).unwrap();
        let outcome = if incoming {
            let packet = a.selected(&id).request_action(proposal).unwrap();
            let review = exchange.review(packet).unwrap();
            assert!(hooks.revoke_on_sign.set((phone.open(), id)).is_ok());
            exchange.decide(review.operation_id, TrialDecision::Approve)
        } else {
            assert!(hooks.revoke_on_sign.set((phone.open(), target)).is_ok());
            exchange.request_action(proposal)
        };
        assert_eq!(calls.lock().unwrap().as_slice(), &[('c', 1, 2)]);
        assert_eq!(outcome, Err(TrialError::Stale));
    }
}
