// SPDX-License-Identifier: MPL-2.0

use super::{AfterCommit, Ordering, Phone, TrialError, TrialStatus, TrialStore, draft};
use crate::{TrialArchive, trial_check_archive, trial_payment_preview};

fn export() -> TrialArchive {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let e = a.selected(&id);
    e.request_payment(draft()).unwrap();
    e.cancel_pending().unwrap();
    e.request_payment(draft()).unwrap();
    e.export_archive(false).unwrap()
}

fn restore(phone: &Phone, archive: TrialArchive) {
    trial_check_archive(archive.file.clone()).unwrap();
    phone
        .open()
        .restore_archive(archive.file, archive.recovery_key, "New phone".into())
        .unwrap();
}

#[test]
fn restore_reopens_as_history_without_any_pins_or_live_requests() {
    let c = Phone::new(3);
    restore(&c, export());
    let e = c.open();
    assert!(e.has_identity().unwrap());
    assert_eq!(e.contacts().unwrap().len(), 0);
    assert_eq!(e.history().unwrap().len(), 0);
    let data = e.recovered_data().unwrap();
    assert_eq!(data.haptics, Some(false));
    assert_eq!(data.contacts.len(), 1);
    assert_eq!(data.contacts[0].device_name, super::name("Boris"));
    assert_eq!(data.history.len(), 1);
    let row = &data.history[0];
    assert_eq!(row.payment, Some(trial_payment_preview(draft()).unwrap()));
    assert_eq!(row.status, TrialStatus::Cancelled);
    assert_eq!(row.relationship_id.len(), 0);
    assert_eq!(row.device_id, data.contacts[0].device_id);
    let next = e.export_archive(true).unwrap();
    let other = Phone::new(4);
    restore(&other, next);
    assert_eq!(other.open().recovered_data().unwrap().haptics, Some(true));
    e.clear_recovered_data().unwrap();
    assert_eq!(c.open().recovered_data().unwrap().contacts.len(), 0);
}

#[test]
fn age_is_measured_from_creation_across_export_and_reboot() {
    for offset in [pact_trust::TERMS_MILLIS, pact_trust::TERMS_MILLIS - 1] {
        let c = Phone::new(3);
        c.clock.store(offset, Ordering::SeqCst);
        restore(&c, export());
        let before = c.open().recovered_data().unwrap();
        assert_eq!(
            before.history[0].payment.is_none(),
            offset == pact_trust::TERMS_MILLIS
        );
        c.clock.store(pact_trust::TERMS_MILLIS, Ordering::SeqCst);
        assert!(
            c.open().recovered_data().unwrap().history[0]
                .payment
                .is_none()
        );
        c.clock.store(0, Ordering::SeqCst);
        assert!(
            c.open().recovered_data().unwrap().history[0]
                .payment
                .is_none()
        );
    }
}

#[test]
fn no_partial_or_overwriting_import_even_after_a_failed_write() {
    let c = Phone::new(3);
    let TrialArchive { file, recovery_key } = export();
    let attempt = || {
        c.open()
            .restore_archive(file.clone(), recovery_key.clone(), "C".into())
    };
    c.store.fail.store(true, Ordering::SeqCst);
    assert!(attempt().is_err());
    assert_eq!(c.store.load().unwrap().len(), 0);
    c.store.fail.store(false, Ordering::SeqCst);
    *c.store.after_commit.lock().unwrap() = Some(AfterCommit::ReadFailure);
    assert!(matches!(attempt(), Err(TrialError::OutcomeUnknown)));
    let committed = c.store.load().unwrap();
    assert_eq!(c.open().recovered_data().unwrap().history.len(), 1);
    assert!(matches!(attempt(), Err(TrialError::Stale)));
    assert_eq!(c.store.load().unwrap(), committed);
}

#[test]
fn malformed_files_fail_before_the_prompt_or_before_any_mutation() {
    let c = Phone::new(3);
    let TrialArchive { file, recovery_key } = export();
    let reject = |bytes, key| {
        assert!(c.open().restore_archive(bytes, key, "C".into()).is_err());
        assert_eq!(c.store.load().unwrap().len(), 0);
    };
    for index in [0, 4, 6, 8, 37] {
        let mut damaged = file.clone();
        damaged[index] ^= 3;
        assert!(trial_check_archive(damaged.clone()).is_err());
        reject(damaged, recovery_key.clone());
    }
    let mut trailing = file.clone();
    trailing.push(0);
    assert!(trial_check_archive(trailing).is_err());
    reject(file.clone(), "a".repeat(64));
    reject(file[..file.len() - 1].to_vec(), recovery_key.clone());
    for index in [12, file.len() - 1] {
        let mut damaged = file.clone();
        damaged[index] ^= 1;
        trial_check_archive(damaged.clone()).unwrap();
        reject(damaged, recovery_key.clone());
    }
}

#[test]
fn authenticated_but_forbidden_last_item_rolls_back_every_record() {
    use pact_crypto::portable;

    let c = Phone::new(3);
    let key = portable::generate().unwrap();
    let header = |class, id| [&[0xa3, 0, class, 1, 0x58, 32][..], &[id; 32], &[2]].concat();
    let first = [header(1, 0), vec![0x81, 1]].concat();
    for item in [
        first.clone(),
        [header(2, 1), vec![0x83, 0x61, b'A', 0, 0x40]].concat(),
        [header(4, 2), vec![0x80]].concat(),
        [header(1, 2), vec![0x81, 1]].concat(),
        [header(2, 3), vec![0x82, 0x61, b'A', 2]].concat(),
    ] {
        let bytes = [vec![0x82], first.clone(), item].concat();
        let file = crate::archive::seal_test_records(&key, &bytes).unwrap();
        trial_check_archive(file.clone()).unwrap();
        let result = c
            .open()
            .restore_archive(file, portable::present(&key).unwrap(), "C".into());
        assert!(result.is_err());
        assert_eq!(c.store.load().unwrap().len(), 0);
    }
}

#[test]
fn terms_cannot_cross_the_retention_boundary_during_import() {
    let c = Phone::new(3);
    let archive = export();
    *c.store.after_commit.lock().unwrap() = Some(AfterCommit::Advance(
        c.clock.clone(),
        pact_trust::TERMS_MILLIS,
    ));
    let data = c
        .open()
        .restore_archive(archive.file, archive.recovery_key, "C".into())
        .unwrap();
    assert!(data.history[0].payment.is_none());
    c.clock.store(0, Ordering::SeqCst);
    assert!(
        c.open().recovered_data().unwrap().history[0]
            .payment
            .is_none()
    );
}

#[test]
fn a_clock_before_creation_removes_local_and_exported_terms() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    a.clock.store(1000, Ordering::SeqCst);
    let e = a.selected(&id);
    e.request_payment(draft()).unwrap();
    e.cancel_pending().unwrap();
    a.clock.store(999, Ordering::SeqCst);
    let archive = e.export_archive(false).unwrap();
    a.clock.store(1000, Ordering::SeqCst);
    assert!(a.open().history().unwrap()[0].payment.is_none());
    let c = Phone::new(3);
    c.clock.store(1000, Ordering::SeqCst);
    restore(&c, archive);
    assert!(
        c.open().recovered_data().unwrap().history[0]
            .payment
            .is_none()
    );
}
