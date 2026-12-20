// SPDX-License-Identifier: MPL-2.0

use super::{Phone, TrialDecision, draft};
use crate::{
    trial_file, trial_radio_append, trial_radio_frame, trial_radio_key, trial_radio_open,
    trial_radio_seal, trial_read_file,
};

fn radio(file: &[u8]) -> Vec<u8> {
    let key = trial_radio_key().unwrap();
    assert!(trial_radio_seal("0".repeat(63), file.to_vec()).is_err());
    let sealed = trial_radio_seal(key.clone(), file.to_vec()).unwrap();
    let mut partial = Vec::new();
    let mut total = 0;
    loop {
        let offset = u32::try_from(partial.len()).unwrap();
        let frame = trial_radio_frame(sealed.clone(), offset, 188).unwrap();
        let progress = trial_radio_append(partial, frame, total).unwrap();
        partial = progress.partial;
        total = progress.total;
        if progress.complete {
            break;
        }
    }
    assert!(trial_radio_open(trial_radio_key().unwrap(), partial.clone()).is_err());
    let received = trial_radio_open(key, partial).unwrap();
    assert_eq!(file, received);
    received
}

#[test]
fn file_and_radio_use_the_same_pairing_and_replay_checks() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let request = a.selected(&id).request_payment(draft()).unwrap();
    assert!(trial_file(request.clone(), true).is_err());
    let bytes = radio(&trial_file(request.clone(), false).unwrap());
    let imported = trial_read_file(bytes).unwrap();
    assert!(!imported.revocation);
    let receiver = b.selected(&id);
    let review = receiver.review(imported.packet).unwrap();
    let reply = receiver
        .decide(review.operation_id, TrialDecision::Approve)
        .unwrap();
    let packet = trial_read_file(trial_file(reply.clone(), false).unwrap()).unwrap();
    a.selected(&id).accept(packet.packet).unwrap();
    assert!(a.selected(&id).accept(radio(&reply)).is_err());
    assert!(b.selected(&id).review(request).is_err());
}

#[test]
fn an_open_revocation_still_requires_both_pinned_signatures() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    a.link(&b).unwrap();
    let signed = a.open().self_revocation(a.native()).unwrap();
    let imported = trial_read_file(radio(&trial_file(signed, true).unwrap())).unwrap();
    assert!(imported.revocation);
    let mut invalid = imported.packet.clone();
    *invalid.last_mut().unwrap() ^= 1;
    assert!(b.apply_revocation(invalid).is_err());
    assert_eq!(b.open().contacts().unwrap().len(), 1);
    b.apply_revocation(imported.packet).unwrap();
    assert_eq!(b.open().contacts().unwrap().len(), 0);
}

#[test]
fn a_verified_revocation_only_applies_to_the_reviewed_device() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    c.link(&b).unwrap();
    let event = a.open().self_revocation(a.native()).unwrap();
    let other = c.open().self_revocation(c.native()).unwrap();
    let receiver = b.selected(&id);
    let peer = receiver.contact().unwrap().unwrap();
    let before = b.store.bytes.lock().unwrap().clone();
    let target = receiver.preview_revocation(event.clone()).unwrap();
    assert_eq!(target.relationship_id, id);
    assert_eq!(target.device_name, peer.device_name);
    assert_eq!(target.device_id, peer.device_id);
    assert_eq!(receiver.contact().unwrap().unwrap().relationship_id, id);
    assert_eq!(*b.store.bytes.lock().unwrap(), before);
    assert!(receiver.apply_revocation(other, target.clone()).is_err());
    let mut invalid = event.clone();
    *invalid.last_mut().unwrap() ^= 1;
    assert!(b.open().apply_revocation(invalid, target.clone()).is_err());
    let mut changed = target.clone();
    changed.device_name.push('!');
    assert!(b.open().apply_revocation(event.clone(), changed).is_err());
    assert_eq!(*b.store.bytes.lock().unwrap(), before);
    b.open().apply_revocation(event, target).unwrap();
    let contacts = b.open().contacts().unwrap();
    assert_eq!(contacts.len(), 1);
    assert_ne!(contacts[0].relationship_id, id);
}

#[test]
fn refuses_garbage_and_partial_objects() {
    for data in [vec![], vec![0x82], vec![0; 65_537], vec![0x82; 8193]] {
        assert!(trial_read_file(data).is_err());
    }
}

#[test]
fn other_signed_content_is_not_a_public_revocation() {
    let object = crate::capsule::signed(b"x", &[0; 64], &[0; 4627], None).unwrap();
    assert!(trial_file(object.clone(), true).is_err());
    assert!(trial_read_file(object.clone()).is_err());
    assert!(trial_radio_seal(trial_radio_key().unwrap(), object).is_err());
}

#[test]
fn invitation_selects_a_distinct_service_before_connecting() {
    use crate::trial_radio_service;
    let first = trial_radio_service("0".repeat(64)).unwrap();
    assert_eq!(first, "56b96890-9485-8f12-a428-52631f1ba475");
    assert_ne!(first, trial_radio_service("1".repeat(64)).unwrap());
    assert!(trial_radio_service("a".repeat(65)).is_err());
}

fn scan(kind: crate::TrialQrKind, bytes: &[u8]) -> Vec<u8> {
    use crate::{TrialQrDecoder, TrialQrEncoder, TrialQrKind};
    let frames = TrialQrEncoder::new(kind, bytes.to_vec()).unwrap();
    let wrong = TrialQrDecoder::new(if kind == TrialQrKind::Reply {
        TrialQrKind::Capsule
    } else {
        TrialQrKind::Reply
    });
    let scan = TrialQrDecoder::new(kind);
    let sequence: Vec<_> = (0..frames.total())
        .map(|_| frames.next_part().unwrap())
        .collect();
    for frame in sequence.into_iter().rev() {
        assert!(wrong.receive(frame.clone()).is_err());
        let progress = scan.receive(frame.clone()).unwrap();
        assert_eq!(progress, scan.receive(frame).unwrap());
    }
    let decoded = scan.message().unwrap().unwrap();
    assert_eq!(decoded, bytes);
    decoded
}

#[test]
fn direct_qr_round_trip_uses_the_same_replay_boundary_as_a_file() {
    use crate::TrialQrKind;
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let sent = a.selected(&id).request_payment(draft()).unwrap();
    let recipient = b.selected(&id);
    let review = recipient.review(scan(TrialQrKind::Capsule, &sent)).unwrap();
    let reply = recipient
        .decide(review.operation_id, TrialDecision::Decline)
        .unwrap();
    let result = a
        .selected(&id)
        .accept(scan(TrialQrKind::Reply, &reply))
        .unwrap();
    assert_eq!(result.decision, Some(TrialDecision::Decline));
    assert!(
        b.selected(&id)
            .review(trial_file(sent, false).unwrap())
            .is_err()
    );
    assert!(
        a.selected(&id)
            .accept(trial_file(reply, false).unwrap())
            .is_err()
    );
}
