// SPDX-License-Identifier: MPL-2.0

mod upgrade;

use super::{
    Ordering, Phone, TrialDecision, TrialError, TrialExchange, TrialIntent, TrialStatus,
    TrialStore, draft, name,
};
use crate::{
    TrialRemoteAction,
    journal::{Journal, Pin, Secret},
    meeting::DOMAIN,
    trial_check_archive, trial_payment_preview,
};
use pact_codec::Writer;
use pact_crypto::portable;
use zeroize::{Zeroize, Zeroizing};

const NOW: u64 = 1_800_000_000_000;

/// The five formats of a journal. Each one adds eight to the layout number.
#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum Format {
    ProductionLabels,
    TrialLabels,
    InPerson,
    BiometricBundle,
    DeviceId,
}

impl Format {
    /// Whether the journal has the unfinished pairing and the pairing values.
    fn in_person(self) -> bool {
        matches!(
            self,
            Self::InPerson | Self::BiometricBundle | Self::DeviceId
        )
    }
}

type Rows = fn(&mut Writer, &Journal) -> super::Result<()>;

/// The one row of the layout test: a cancelled contact check.
fn write_check(w: &mut Writer, journal: &Journal) -> super::Result<()> {
    w.array(1)?;
    w.array(7)?;
    w.bytes(&journal.pins[0].id)?;
    w.text("Phone BORIS")?;
    w.uint(1)?;
    w.uint(NOW)?;
    w.uint(4)?;
    w.uint(0)?;
    w.array(0)?;
    Ok(())
}

fn write_rows(w: &mut Writer, journal: &Journal) -> super::Result<()> {
    w.array(u64::try_from(journal.rows.len()).unwrap())?;
    journal.rows.iter().try_for_each(|row| row.write(w))
}

/// The outer layouts of a journal. Use live identity and route material,
/// with the field order of the codecs independent of `Journal::encode`.
fn historical(
    journal: &Journal,
    version: u64,
    format: Format,
    rows: Rows,
) -> super::Result<Secret> {
    let profile = journal.profile.as_ref().unwrap();
    let mut w = Writer::with_cleanup(Zeroize::zeroize);
    let fields: u64 = [0, 7, 9, 11, 12, 13, 14, 15][usize::try_from(version).unwrap()];
    let (offset, more) = match format {
        Format::ProductionLabels => (0, 0),
        Format::TrialLabels => (8, 0),
        Format::InPerson => (16, 1),
        Format::BiometricBundle => (24, 1),
        Format::DeviceId => (32, 1),
    };
    w.array(fields.checked_add(more).unwrap())?;
    w.uint(version.checked_add(offset).unwrap())?;
    w.bytes(&profile.card)?;
    w.bytes(profile.seed.as_slice())?;
    w.uint(u64::from(journal.approved))?;
    w.array(u64::try_from(journal.pins.len()).unwrap())?;
    for pin in &journal.pins {
        write_pin(&mut w, pin, version, format)?;
    }
    rows(&mut w, journal)?;
    w.array(u64::try_from(journal.seen.len()).unwrap())?;
    for (id, request) in &journal.seen {
        w.array(2)?;
        w.bytes(id)?;
        w.bytes(request)?;
    }
    if format.in_person() {
        w.bytes(&[])?;
    }
    write_extensions(&mut w, journal, version)?;
    Ok(Zeroizing::new(w.finish()))
}

fn write_pin(w: &mut Writer, pin: &Pin, version: u64, format: Format) -> super::Result<()> {
    if version >= 4 {
        w.array(2)?;
        w.array(0)?;
    }
    if format.in_person() {
        let met = pin.met.as_ref().unwrap();
        w.array(4)?;
        w.uint(met.role.value())?;
        w.bytes(met.pairing.as_bytes())?;
        w.bytes(&met.policy.encode(DOMAIN)?)?;
        w.array(0)?;
    }
    w.array(if pin.rotation.is_empty() { 8 } else { 9 })?;
    w.bytes(&pin.head)?;
    w.bytes(&pin.id)?;
    w.bytes(&pin.peer)?;
    w.bytes(&pin.sent)?;
    w.bytes(&pin.received)?;
    w.uint(u64::from(pin.revoked))?;
    w.bytes(&pin.evidence)?;
    w.array(0)?;
    if !pin.rotation.is_empty() {
        w.bytes(&pin.rotation.encode()?)?;
    }
    Ok(())
}

/// An old journal has no reader after the restored data, so the last two
/// layouts have no more fields here.
fn write_extensions(w: &mut Writer, journal: &Journal, version: u64) -> super::Result<()> {
    if version >= 2 {
        w.array(u64::try_from(journal.links.len()).unwrap())?;
        for link in &journal.links {
            w.bytes(&link.event)?;
        }
        w.bytes(&journal.restored)?;
    }
    if version >= 3 {
        w.bytes(&[0x83, 0x80, 0x80, 0x80])?;
        w.array(u64::try_from(journal.circle.len()).unwrap())?;
        for id in &journal.circle {
            w.bytes(id)?;
        }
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

fn check_layout(phone: &Phone, version: u64) {
    let original = Zeroizing::new(phone.store.load().unwrap());
    let journal = Journal::read(original.clone()).unwrap();
    let bytes = historical(&journal, version, Format::DeviceId, write_check).unwrap();
    assert!(
        original == bytes,
        "layout {version}, expected {} bytes, found {}, first difference {:?}",
        bytes.len(),
        original.len(),
        original.iter().zip(bytes.iter()).position(|(a, b)| a != b)
    );
    let mut wrong_version = bytes.to_vec();
    wrong_version[2] = 7;
    reject_without_repair(phone, &wrong_version);
    let mut truncated = bytes.to_vec();
    truncated.pop();
    reject_without_repair(phone, &truncated);
    let row = phone.open().history().unwrap().pop().unwrap();
    assert_eq!(row.status, TrialStatus::Cancelled);
    assert_eq!(row.relationship_id, journal.pins[0].id);
    assert!(row.incoming);
    assert!(phone.store.load().unwrap() == *original);
    check_upgrade(phone);
}

/// Upgrades a copy in each old format, then puts the journal back.
fn check_upgrade(phone: &Phone) {
    let original = phone.store.load().unwrap();
    for format in [
        Format::ProductionLabels,
        Format::TrialLabels,
        Format::InPerson,
        Format::BiometricBundle,
    ] {
        age_to(phone, format);
        let opened = phone.open();
        let recovered = opened.recovered_data().unwrap();
        assert_eq!(recovered.contacts.len(), 1);
        assert_eq!(opened.contacts().unwrap().len(), 0);
        assert_eq!(opened.circle_members().unwrap().len(), 0);
        assert_eq!(opened.trust_history().unwrap().len(), 0);
        assert_eq!(phone.open().contacts().unwrap().len(), 0);
        phone.store.bytes.lock().unwrap().clone_from(&original);
    }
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
    *a.store.bytes.lock().unwrap() = historical(&current, 1, Format::DeviceId, write_check)
        .unwrap()
        .to_vec();
    assert!(a.open().history().unwrap()[0].history_ref.is_none());
    check_layout(&a, 1);
    assert!(a.selected(&id).review(packet).is_err());

    let proof = b.open().device_proof(id.clone(), b.native()).unwrap();
    a.open()
        .admit_device(id.clone(), proof, a.native())
        .unwrap();
    check_layout(&a, 2);
    a.open().set_circle_member(id.clone(), true).unwrap();
    check_layout(&a, 3);
    let remote = |action| {
        a.open()
            .remote_pair(action, vec![], name("Alice"), vec![], a.native())
            .unwrap()
    };
    let invite = remote(TrialRemoteAction::Create);
    check_layout(&a, 4);
    assert_eq!(remote(TrialRemoteAction::Resume).packet, invite.packet);
    remote(TrialRemoteAction::Close);
    assert!(a.store.load().unwrap().starts_with(&[0x8c, 0x18, 35]));
    a.open().start_device_rotation(false).unwrap();
    check_layout(&a, 5);

    extend_to_trust_history(&a);
}

/// Writes the journal as the version before the pairing in person wrote it.
pub(super) fn age(phone: &Phone) -> Vec<u8> {
    age_to(phone, Format::TrialLabels)
}

/// No build before the pairing in person kept the used relationships.
fn age_to(phone: &Phone, format: Format) -> Vec<u8> {
    let current = phone.store.load().unwrap();
    let mut journal = Journal::read(Zeroizing::new(current)).unwrap();
    journal.used.clear();
    let version = u64::from(journal.encode().unwrap()[2])
        .checked_sub(32)
        .unwrap();
    let bytes = historical(&journal, version, format, write_rows)
        .unwrap()
        .to_vec();
    phone.store.bytes.lock().unwrap().clone_from(&bytes);
    bytes
}

#[test]
fn a_pairing_in_person_keeps_its_relationship_in_layout_8() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id: [u8; 32] = a.link(&b).unwrap().try_into().unwrap();
    let current = a.store.load().unwrap();
    assert!(current.starts_with(&[0x91, 0x18, 40]));
    let journal = Journal::read(Zeroizing::new(current.clone())).unwrap();
    assert!(journal.used.contains(&id));
    check_upgrade(&a);
}

#[test]
fn journal_of_an_earlier_pairing_keeps_history_but_no_active_contact() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let blocked = a.link(&c).unwrap();
    a.open().revoke(blocked).unwrap();
    let packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    a.selected(&id).review(packet.clone()).unwrap();
    let before = a.open().history().unwrap().len();
    let proof = b.open().device_proof(id.clone(), b.native()).unwrap();
    a.open()
        .admit_device(id.clone(), proof, a.native())
        .unwrap();
    let old_card = Journal::read(Zeroizing::new(age(&a)))
        .unwrap()
        .profile
        .unwrap()
        .card;

    let opened = a.open();
    assert!(opened.has_identity().unwrap());
    assert_eq!(opened.contacts().unwrap().len(), 0);
    assert_eq!(opened.history().unwrap().len(), 0);
    assert!(opened.replacement_plan().unwrap().is_none());
    let recovered = opened.recovered_data().unwrap();
    assert_eq!(recovered.haptics, None);
    assert_eq!(recovered.contacts.len(), 2);
    assert_eq!(recovered.contacts.iter().filter(|c| c.revoked).count(), 1);
    assert_eq!(recovered.history.len(), before);
    assert!(recovered.history.iter().all(|row| !row.status.open()));
    let saved = a.store.load().unwrap();
    assert!(saved.starts_with(&[0x8a, 0x18, 34]));
    let journal = Journal::read(Zeroizing::new(saved.clone())).unwrap();
    assert!(journal.profile.as_ref().unwrap().card != old_card);
    assert!(a.open().select(id.clone()).is_err());
    assert!(a.store.load().unwrap() == saved);
}

#[test]
fn failed_upgrade_write_keeps_the_old_journal_for_the_next_start() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    a.link(&b).unwrap();
    let old = age(&a);
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(a.open().contacts().is_err());
    assert!(a.store.load().unwrap() == old);
    a.store.fail.store(false, Ordering::SeqCst);
    assert_eq!(a.open().recovered_data().unwrap().contacts.len(), 1);
}

#[test]
fn upgrade_keeps_a_block_and_permits_new_pairing_and_key_changes() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let blocked = a.link(&c).unwrap();
    a.open().revoke(blocked).unwrap();
    let packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    age(&a);
    age(&c);
    assert!(a.link(&c).is_err());
    assert_eq!(a.open().contacts().unwrap().len(), 0);

    age(&b);
    let id = a.link(&b).unwrap();
    assert!(a.selected(&id).review(packet).is_err());
    super::rotation::rotate(&a, &b, &id);
    super::rotation::rotate(&b, &a, &id);
    a.open().start_device_rotation(true).unwrap();
    super::rotation::rotate(&a, &b, &id);
    let packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    a.selected(&id).review(packet).unwrap();
}

#[test]
fn upgrade_of_a_full_journal_drops_only_the_oldest_decisions() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = b.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    a.selected(&id).review(packet).unwrap();
    let mut journal = Journal::read(Zeroizing::new(a.store.load().unwrap())).unwrap();
    let row = journal.rows[0].clone();
    journal.rows = (1..=4095)
        .map(|created_millis| {
            let mut row = row.clone();
            row.created_millis = created_millis;
            row
        })
        .collect();
    *a.store.bytes.lock().unwrap() = journal.encode().unwrap().to_vec();
    age(&a);
    let recovered = a.open().recovered_data().unwrap();
    assert_eq!(recovered.history.len(), 4095);

    journal.restored = Journal::read(Zeroizing::new(a.store.load().unwrap()))
        .unwrap()
        .restored;
    *a.store.bytes.lock().unwrap() = journal.encode().unwrap().to_vec();
    age(&a);
    let recovered = a.open().recovered_data().unwrap();
    assert_eq!(recovered.contacts.len(), 1);
    assert!((3_800..4_096).contains(&recovered.history.len()));
    assert_eq!(recovered.history[0].created_millis, 4095);
}

#[test]
fn empty_journal_of_an_earlier_format_opens_without_restored_data() {
    let a = Phone::new(1);
    a.open().create_identity(name("Alice"));
    age(&a);
    let opened = a.open();
    assert!(opened.has_identity().unwrap());
    assert_eq!(opened.recovered_data().unwrap().contacts.len(), 0);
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
    assert!(current.starts_with(&[0x8f, 0x18, 38]));
    check_upgrade(a);
    let id = a.open().contacts().unwrap()[0].relationship_id.clone();
    let alias = |text: Option<&str>| {
        a.open()
            .set_contact_alias(id.clone(), text.map(Into::into))
            .unwrap();
    };
    alias(Some("Private"));
    assert!(a.store.load().unwrap().starts_with(&[0x90, 0x18, 39]));
    check_upgrade(a);
    alias(None);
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
