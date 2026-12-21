// SPDX-License-Identifier: MPL-2.0

use super::{
    Ordering, Phone, TrialDecision, TrialError, TrialExchange, TrialIntent, TrialStatus,
    TrialStore, draft, name,
};
use crate::{
    TrialRemoteAction,
    journal::{Journal, Secret},
    trial_check_archive, trial_payment_preview,
};
use pact_codec::Writer;
use pact_crypto::portable;
use zeroize::{Zeroize, Zeroizing};

const NOW: u64 = 1_800_000_000_000;

/// The outer layouts before trust logs. Use live identity and route material,
/// with the field order from the old codecs independent of `Journal::encode`.
fn historical(journal: &Journal, fields: u64, version: u64) -> super::Result<Secret> {
    let profile = journal.profile.as_ref().unwrap();
    let pin = &journal.pins[0];
    let mut w = Writer::with_cleanup(Zeroize::zeroize);
    w.array(fields)?;
    w.uint(version)?;
    w.bytes(&profile.card)?;
    w.bytes(profile.seed.as_slice())?;
    w.uint(0)?;
    w.array(1)?;
    if version >= 4 {
        w.array(2)?;
        w.array(0)?;
    }
    w.array(if version >= 5 { 9 } else { 8 })?;
    w.bytes(&pin.head)?;
    w.bytes(&pin.id)?;
    w.bytes(&pin.peer)?;
    w.bytes(&pin.sent)?;
    w.bytes(&pin.received)?;
    w.uint(0)?;
    w.bytes(&[])?;
    w.array(0)?;
    if version >= 5 {
        w.bytes(&pin.rotation.encode()?)?;
    }
    w.array(1)?;
    w.array(7)?;
    w.bytes(&pin.id)?;
    w.text("Phone BORIS")?;
    w.uint(1)?;
    w.uint(NOW)?;
    w.uint(4)?;
    w.uint(0)?;
    w.array(0)?;
    w.array(if version >= 4 { 2 } else { 1 })?;
    for (id, request) in &journal.seen {
        w.array(2)?;
        w.bytes(id)?;
        w.bytes(request)?;
    }
    write_extensions(&mut w, journal, version)?;
    Ok(Zeroizing::new(w.finish()))
}

fn write_extensions(w: &mut Writer, journal: &Journal, version: u64) -> super::Result<()> {
    if version >= 2 {
        w.array(1)?;
        w.bytes(&journal.links[0].event)?;
        w.bytes(&[])?;
    }
    if version >= 3 {
        w.bytes(&[0x83, 0x80, 0x80, 0x80])?;
        w.array(1)?;
        w.bytes(&journal.pins[0].id)?;
    }
    if version >= 4 {
        w.bytes(&journal.remote)?;
    }
    if version >= 5 {
        w.bytes(&journal.device_keys.encode()?)?;
    }
    Ok(())
}

fn reject_without_repair(phone: &Phone, bytes: &[u8]) {
    let original = std::mem::replace(&mut *phone.store.bytes.lock().unwrap(), bytes.to_vec());
    assert!(TrialExchange::persistent(phone.native(), 2, Box::new(phone.store.clone())).is_err());
    assert!(phone.store.load().unwrap() == bytes);
    *phone.store.bytes.lock().unwrap() = original;
}

fn check_layout(phone: &Phone, fields: u64, version: u64) {
    let original = Zeroizing::new(phone.store.load().unwrap());
    let journal = Journal::read(original.clone()).unwrap();
    let bytes = historical(&journal, fields, version).unwrap();
    assert!(
        original == bytes,
        "layout {version}, expected {} bytes, found {}, first difference {:?}",
        bytes.len(),
        original.len(),
        original.iter().zip(bytes.iter()).position(|(a, b)| a != b)
    );
    let mut wrong_version = bytes.to_vec();
    wrong_version[1] = 7;
    reject_without_repair(phone, &wrong_version);
    let mut truncated = bytes.to_vec();
    truncated.pop();
    reject_without_repair(phone, &truncated);
    let row = phone.open().history().unwrap().pop().unwrap();
    assert_eq!(row.status, TrialStatus::Cancelled);
    assert_eq!(row.relationship_id, journal.pins[0].id);
    assert!(row.incoming);
    assert!(phone.store.load().unwrap() == *original);
}

#[test]
fn historical_journal_layouts_keep_history_and_replay_state_across_extensions() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let receiver = a.selected(&id);
    receiver.review(packet.clone()).unwrap();
    receiver.cancel_pending().unwrap();
    b.selected(&id).cancel_pending().unwrap();
    let current = Journal::read(Zeroizing::new(a.store.load().unwrap())).unwrap();
    assert!(current.rows[0].history_ref.is_some());
    *a.store.bytes.lock().unwrap() = historical(&current, 7, 1).unwrap().to_vec();
    assert!(a.open().history().unwrap()[0].history_ref.is_none());
    check_layout(&a, 7, 1);
    assert!(a.selected(&id).review(packet).is_err());

    let proof = b.open().device_proof(id.clone(), b.native()).unwrap();
    a.open()
        .admit_device(id.clone(), proof, a.native())
        .unwrap();
    check_layout(&a, 9, 2);
    a.open().set_circle_member(id.clone(), true).unwrap();
    check_layout(&a, 11, 3);
    let remote = |action| {
        a.open()
            .remote_pair(action, vec![], name("Alice"), vec![], a.native())
            .unwrap()
    };
    let invite = remote(TrialRemoteAction::Create);
    check_layout(&a, 12, 4);
    assert_eq!(remote(TrialRemoteAction::Resume).packet, invite.packet);
    remote(TrialRemoteAction::Close);
    assert!(a.store.load().unwrap().starts_with(&[0x8b, 3]));
    a.open().start_device_rotation(false).unwrap();
    check_layout(&a, 13, 5);

    extend_to_trust_history(&a);
}

fn extend_to_trust_history(a: &Phone) {
    let link = a.open().trust_history().unwrap().pop().unwrap();
    let change = || {
        a.open().change_trust(
            link.primary_id.clone(),
            link.secondary_id.clone(),
            "checks".into(),
            a.native(),
        )
    };
    let before = a.store.load().unwrap();
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(change().is_err());
    a.store.fail.store(false, Ordering::SeqCst);
    assert!(a.store.load().unwrap() == before);
    assert_eq!(a.open().trust_history().unwrap()[0].version, 2);
    change().unwrap();
    let current = a.store.load().unwrap();
    assert!(current.starts_with(&[0x8e, 6]));
    assert_eq!(a.open().trust_history().unwrap()[0].version, 3);
    assert_eq!(a.open().device_rotation().unwrap().generation, 2);
    assert_eq!(a.open().circle_members().unwrap().len(), 1);
    assert_eq!(
        a.open().history().unwrap()[0].status,
        TrialStatus::Cancelled
    );
    a.open().clear_history().unwrap();
    let journal = Journal::read(Zeroizing::new(a.store.load().unwrap())).unwrap();
    let previous = Journal::read(Zeroizing::new(before)).unwrap();
    assert_eq!(journal.seen, previous.seen);
    assert!(journal.rows.is_empty());
}

/// Archive records from 4515ac0c, before source cards and typed actions.
fn old_records() -> super::Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(3)?;
    for (class, id) in [(1, 0), (2, 1), (3, 2)] {
        w.map(3)?;
        w.uint(0)?;
        w.uint(class)?;
        w.uint(1)?;
        w.bytes(&[id; 32])?;
        w.uint(2)?;
        match class {
            1 => {
                w.array(1)?;
                w.uint(0)?;
            }
            2 => {
                w.array(2)?;
                w.text("Phone BORIS")?;
                w.uint(1)?;
            }
            _ => {
                w.array(6)?;
                w.bytes(&[1; 32])?;
                w.uint(1)?;
                w.uint(NOW)?;
                w.uint(1)?;
                w.uint(1)?;
                w.array(5)?;
                for value in ["500.10", "GEL", "Anna", "GE123", "Order 17"] {
                    w.text(value)?;
                }
            }
        }
    }
    Ok(w.finish())
}

#[test]
fn archive_without_source_card_restores_read_only_terms_and_never_replaces_a_journal() {
    let key = portable::generate().unwrap();
    let file = crate::archive::seal_test_records(&key, &old_records().unwrap()).unwrap();
    assert!(file.starts_with(&[0xa2, 0, 0xa5, 0, 1, 1, 1, 2, 1, 3, 0x58, 24]));
    trial_check_archive(file.clone()).unwrap();
    let a = Phone::new(3);
    let restore = || {
        a.open()
            .restore_archive(file.clone(), portable::present(&key).unwrap(), name("New"))
    };
    restore().unwrap();
    let opened = a.open();
    assert_eq!(opened.contacts().unwrap().len(), 0);
    assert!(opened.replacement_plan().unwrap().is_none());
    let recovered = opened.recovered_data().unwrap();
    assert_eq!(recovered.haptics, Some(false));
    assert!(recovered.contacts[0].revoked);
    assert_eq!(
        recovered.history[0].payment,
        Some(trial_payment_preview(draft()).unwrap())
    );
    assert_eq!(recovered.history[0].status, TrialStatus::Declined);
    assert_eq!(
        recovered.history[0].device_id,
        recovered.contacts[0].device_id
    );
    assert_eq!(recovered.history[0].relationship_id.len(), 0);
    let saved = a.store.load().unwrap();
    assert!(matches!(restore(), Err(TrialError::Stale)));
    assert!(a.store.load().unwrap() == saved);
    a.clock.store(pact_trust::TERMS_MILLIS, Ordering::SeqCst);
    assert!(
        a.open().recovered_data().unwrap().history[0]
            .payment
            .is_none()
    );
}

#[test]
fn matching_requests_have_distinct_local_keys_that_survive_restart() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let mut keys = Vec::new();
    for _ in 0..2 {
        let packet = a.selected(&id).request_payment(draft()).unwrap();
        let old = b.selected(&id).review(packet).unwrap();
        let receiver = b.open();
        let review = receiver.select(id.clone()).unwrap().review.unwrap();
        let key = review.history_ref.unwrap();
        assert_eq!(old.history_ref.as_ref(), Some(&key));
        let reply = receiver
            .decide(review.operation_id, TrialDecision::Approve)
            .unwrap();
        a.selected(&id).accept(reply).unwrap();
        keys.push(key);
    }
    assert_ne!(keys[0], keys[1]);
    let history = b.open().history().unwrap();
    for key in keys {
        assert_eq!(
            history
                .iter()
                .filter(|row| row.history_ref.as_ref() == Some(&key))
                .count(),
            1
        );
    }
    assert!(
        a.open()
            .history()
            .unwrap()
            .iter()
            .all(|row| row.history_ref.is_none())
    );
}
