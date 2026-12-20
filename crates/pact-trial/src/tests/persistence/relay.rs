// SPDX-License-Identifier: MPL-2.0

use super::{Phone, TrialDecision, draft};
use crate::{trial_file, trial_read_file};
use std::{fs, io::Write, path::Path, thread, time::Duration};

/// With a simulator pair, wait for the original bytes from both native adapters.
/// In the host suite, exercise the same exchange through the Rust adapter alone.
fn transfer(name: &str, packet: Vec<u8>) -> Vec<u8> {
    let file = trial_file(packet, false).unwrap();
    assert!(trial_read_file(file[..file.len().strict_sub(1)].to_vec()).is_err());
    let root = Path::new("pact-test-relay");
    let received = if root.is_dir() {
        let input = root.join(format!("{name}.pact"));
        let output = root.join(format!("{name}.returned"));
        fs::File::create_new(&input)
            .unwrap()
            .write_all(&file)
            .unwrap();
        fs::File::create_new(root.join(format!("{name}.ready"))).unwrap();
        for _ in 0..1500 {
            if output.exists() {
                break;
            }
            thread::sleep(Duration::from_millis(100));
        }
        let returned = fs::read(output).unwrap();
        assert_eq!(file, returned);
        returned
    } else {
        file
    };
    let result = trial_read_file(received).unwrap();
    assert!(!result.revocation);
    result.packet
}

#[test]
fn payment_after_reopen_with_a_third_contact_and_replay() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let other = a.link(&c).unwrap();
    let sent = a.selected(&id).request_payment(draft()).unwrap();
    assert_eq!(
        a.open().select(id.clone()).unwrap().outgoing,
        Some(sent.clone())
    );
    let request = transfer("request", sent);
    assert!(c.selected(&other).review(request.clone()).is_err());
    let review = b.selected(&id).review(request.clone()).unwrap();
    let peer = b.open();
    let renewed = peer.select(id.clone()).unwrap().review.unwrap();
    assert_ne!(review.operation_id, renewed.operation_id);
    let answer = peer
        .decide(renewed.operation_id, TrialDecision::Approve)
        .unwrap();
    assert_eq!(
        b.open().select(id.clone()).unwrap().reply,
        Some(answer.clone())
    );
    let reply = transfer("reply", answer);
    assert!(a.selected(&other).accept(reply.clone()).is_err());
    a.selected(&id).accept(reply.clone()).unwrap();
    assert!(a.selected(&id).accept(reply).is_err());
    assert!(b.selected(&id).review(request).is_err());
    assert!(a.open().recovery_tasks().unwrap().is_empty());
}

#[test]
fn cancelling_offline_does_not_cancel_a_remote_review_or_accept_its_late_reply() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let sent = a.selected(&id).request_payment(draft()).unwrap();
    let peer = b.selected(&id);
    let review = peer.review(trial_read_file(sent).unwrap().packet).unwrap();
    a.selected(&id).cancel_pending().unwrap();
    let reply = peer
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    assert!(a.selected(&id).accept(reply).is_err());
    assert!(a.open().recovery_tasks().unwrap().is_empty());
    assert!(b.open().select(id).unwrap().reply.is_some());
}
