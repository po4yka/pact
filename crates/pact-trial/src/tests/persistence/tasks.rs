// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialDecision, TrialIntent};
use crate::TrialRecoveryKind as Kind;

fn only(phone: &Phone, id: &[u8], kind: Kind) {
    let tasks = phone.open().recovery_tasks().unwrap();
    assert_eq!(tasks.len(), 1);
    assert_eq!(tasks[0].kind, kind);
    assert_eq!(tasks[0].relationship_id, id);
}

#[test]
fn recovery_follows_committed_work_after_reopen_and_drops_closed_routes() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let stale = a.open();
    let request = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    assert!(stale.recovery_tasks().is_err());
    only(&a, &id, Kind::ResendRequest);
    let review = b.selected(&id).review(request).unwrap();
    only(&b, &id, Kind::Review);
    let receiver = b.open();
    let renewed = receiver.select(id.clone()).unwrap().review.unwrap();
    assert_ne!(review.operation_id, renewed.operation_id);
    let reply = receiver
        .decide(renewed.operation_id, TrialDecision::Decline)
        .unwrap();
    only(&b, &id, Kind::ResendReply);
    a.selected(&id).accept(reply).unwrap();
    assert!(a.open().recovery_tasks().unwrap().is_empty());
    b.open().revoke(id).unwrap();
    assert!(b.open().recovery_tasks().unwrap().is_empty());
}

#[test]
fn cancelled_and_expired_requests_never_offer_another_handoff() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    for cancel in [true, false] {
        a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
        if cancel {
            a.selected(&id).cancel_pending().unwrap();
        } else {
            a.clock.store(300_000, Ordering::SeqCst);
        }
        assert!(a.open().recovery_tasks().unwrap().is_empty());
    }
    a.open().start_rotation(id.clone(), a.native()).unwrap();
    only(&a, &id, Kind::Rotation);
}
