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
    b.open().apply_revocation(copy.event).unwrap();
    assert!(b.open().select(id).is_err());
    for i in [0, 12, bytes.len() - 1] {
        let mut damaged = bytes.clone();
        damaged[i] ^= 1;
        assert!(trial_read_emergency(damaged).is_err());
    }
    assert!(trial_read_emergency([bytes, vec![0]].concat()).is_err());
    assert!(trial_read_emergency(vec![0; 16385]).is_err());
}
