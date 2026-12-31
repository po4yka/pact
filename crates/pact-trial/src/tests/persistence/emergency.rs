// SPDX-License-Identifier: MPL-2.0

use super::{Phone, TrialStore};
use crate::{TrialQrDecoder, TrialQrEncoder, TrialQrKind, trial_read_emergency};

#[test]
fn another_phone_can_recover_only_the_signed_event_from_paper() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let saved = a.store.load().unwrap();
    let signed = a.open().self_revocation(a.native()).unwrap();
    let bytes = a.open().emergency_copy(signed.clone()).unwrap();
    assert_eq!(saved, a.store.load().unwrap());
    assert!(b.open().emergency_copy(signed.clone()).is_err());
    let print = TrialQrEncoder::new(TrialQrKind::Emergency, bytes.clone()).unwrap();
    let scan = TrialQrDecoder::new(TrialQrKind::Emergency);
    let mut parts: Vec<_> = (0..print.total())
        .map(|_| print.next_part().unwrap())
        .collect();
    let last = parts.pop().unwrap();
    for part in parts.into_iter().rev() {
        assert!(!scan.receive(part).unwrap().complete);
    }
    let other = b.open().self_revocation(b.native()).unwrap();
    let mixed = TrialQrEncoder::new(
        TrialQrKind::Emergency,
        b.open().emergency_copy(other).unwrap(),
    )
    .unwrap();
    assert!(scan.receive(mixed.next_part().unwrap()).is_err());
    assert!(scan.message().unwrap().is_none());
    assert!(scan.receive(last).unwrap().complete);
    let copy = trial_read_emergency(scan.message().unwrap().unwrap()).unwrap();
    assert_eq!(copy.event, signed);
    assert_eq!(
        copy.device_id,
        b.open().select(id.clone()).unwrap().contact.device_id
    );
    b.apply_revocation(copy.event).unwrap();
    assert!(b.open().select(id).is_err());
    for i in [0, 12, bytes.len() - 1] {
        let mut damaged = bytes.clone();
        damaged[i] ^= 1;
        assert!(trial_read_emergency(damaged).is_err());
    }
    assert!(trial_read_emergency([bytes, vec![0]].concat()).is_err());
    assert!(trial_read_emergency(vec![0; 16385]).is_err());
}

/// The older form had the frame of a capsule: an array of the tag 0 and the signed map. That frame is refused. A contact that such an event blocked keeps the block, and takes a new event in its place.
#[test]
fn the_older_form_is_refused_and_a_new_event_replaces_its_block() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let event = a.open().self_revocation(a.native()).unwrap();
    let older = [vec![0x82, 0], event.clone()].concat();
    assert!(a.open().emergency_copy(older.clone()).is_err());
    assert!(b.apply_revocation(older.clone()).is_err());
    b.open().revoke(id).unwrap();
    b.open()
        .run(move |s| {
            s.journal.pins[0].evidence = older;
            Ok(())
        })
        .unwrap();
    b.apply_revocation(event.clone()).unwrap();
    assert_eq!(b.open().contacts().unwrap().len(), 0);
    b.open()
        .run(move |s| {
            assert_eq!(s.journal.pins[0].evidence, event);
            Ok(())
        })
        .unwrap();
}
