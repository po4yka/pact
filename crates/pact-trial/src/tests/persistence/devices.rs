// SPDX-License-Identifier: MPL-2.0

use super::{
    Arc, AtomicBool, FakeNative, Ordering, Phone, Result, TrialError, TrialExchange,
    TrialManagement, TrialStep, TrialStore,
};

fn admission(primary: &Phone, secondary: &Phone, id: &[u8]) -> Vec<u8> {
    let proof = secondary
        .open()
        .device_proof(id.to_vec(), secondary.native())
        .unwrap();
    primary
        .open()
        .admit_device(id.to_vec(), proof, primary.native())
        .unwrap()
}

#[test]
fn admission_survives_restart_without_importing_routes() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    let initial = a.store.load().unwrap();
    assert_eq!(initial.first(), Some(&0x88));
    let event = admission(&a, &b, &ab);
    assert!(event.len() <= 32768);
    assert_eq!(a.store.load().unwrap().first(), Some(&0x8a));
    let saved = a.open().device_links().unwrap().pop().unwrap();
    assert_eq!(saved.event, event);
    assert_ne!(saved.primary_id, saved.secondary_id);
    assert_eq!(saved.primary_name, "Phone ALICE");
    assert_eq!(saved.secondary_name, "Phone BORIS");
    b.open().accept_device(event.clone()).unwrap();
    b.open().accept_device(event.clone()).unwrap();
    assert_eq!(b.open().contacts().unwrap().len(), 1);
    assert_eq!(b.open().device_links().unwrap().len(), 1);
    assert!(b.open().device_proof(ab, b.native()).is_err());
}

#[test]
fn an_observer_needs_two_independent_active_pins() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    c.open().create_identity(super::name("Carol"));
    a.link(&c).unwrap();
    let event = admission(&a, &b, &ab);
    assert!(c.open().accept_device(event.clone()).is_err());
    assert_eq!(c.open().contacts().unwrap().len(), 1);
    let bc = b.link(&c).unwrap();
    c.open().accept_device(event.clone()).unwrap();
    assert_eq!(c.open().inspect_device(event.clone()).unwrap().event, event);
    let saved = c.open().device_links().unwrap().pop().unwrap();
    assert_eq!(saved.event, Vec::<u8>::new());
    c.open().revoke(bc).unwrap();
    assert!(c.open().device_links().unwrap().is_empty());
    assert!(c.open().accept_device(event).is_err());
    assert_eq!(c.open().contacts().unwrap().len(), 1);
}

#[test]
fn both_signers_and_the_selected_peer_must_match_the_proof() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    assert!(b.open().device_proof(ab.clone(), c.native()).is_err());
    let mut proof = b.open().device_proof(ab.clone(), b.native()).unwrap();
    assert!(
        a.open()
            .admit_device(ac, proof.clone(), a.native())
            .is_err()
    );
    assert!(
        a.open()
            .admit_device(ab.clone(), proof.clone(), c.native())
            .is_err()
    );
    *proof.last_mut().unwrap() ^= 1;
    assert!(a.open().admit_device(ab, proof, a.native()).is_err());
    assert!(a.open().device_links().unwrap().is_empty());
}

#[test]
fn a_failed_write_cannot_return_an_event_or_consume_the_link() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let ab = a.link(&b).unwrap();
    let ac = a.link(&c).unwrap();
    let proof = b.open().device_proof(ab.clone(), b.native()).unwrap();
    let alternative = c.open().device_proof(ac.clone(), c.native()).unwrap();
    a.store.fail.store(true, Ordering::SeqCst);
    assert!(
        a.open()
            .admit_device(ab.clone(), proof.clone(), a.native())
            .is_err()
    );
    a.store.fail.store(false, Ordering::SeqCst);
    assert!(a.open().device_links().unwrap().is_empty());
    a.open()
        .admit_device(ab.clone(), proof, a.native())
        .unwrap();
    a.open().revoke(ab).unwrap();
    assert!(a.open().admit_device(ac, alternative, a.native()).is_err());
    assert!(a.open().device_links().unwrap().is_empty());
}

#[test]
fn corrupt_or_extended_notices_are_rejected_on_import_and_reopen() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    let event = admission(&a, &b, &ab);
    for index in [20, 2_000, event.len() - 2] {
        let mut altered = event.clone();
        altered[index] ^= 1;
        assert!(b.open().accept_device(altered).is_err());
    }
    assert!(
        b.open()
            .accept_device([event.as_slice(), &[0]].concat())
            .is_err()
    );
    assert!(b.open().accept_device(vec![0; 32_769]).is_err());
    assert!(b.open().device_links().unwrap().is_empty());
    let mut bytes = a.store.bytes.lock().unwrap();
    let start = bytes.windows(event.len()).position(|w| w == event).unwrap();
    bytes[start + 2_000] ^= 1;
    drop(bytes);
    assert!(TrialExchange::persistent(a.native(), 2, Box::new(a.store.clone())).is_err());
}

struct SlowSigner(Box<FakeNative>);

impl TrialManagement for SlowSigner {
    fn sign_management_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        let signature = self.0.sign_management_classic(message, step)?;
        self.0.clock.store(301_000, Ordering::SeqCst);
        Ok(signature)
    }

    fn sign_management_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        self.0.sign_management_quantum(message, step)
    }
}

#[test]
fn a_late_prompt_stops_admission() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    let proof = b.open().device_proof(ab.clone(), b.native()).unwrap();
    let result = a
        .open()
        .admit_device(ab, proof, Box::new(SlowSigner(a.native())));
    assert!(matches!(result, Err(TrialError::Stale)));
    assert!(a.open().device_links().unwrap().is_empty());
}

struct RevokingSigner {
    native: Box<FakeNative>,
    other: TrialExchange,
    id: Vec<u8>,
    second_prompt: Arc<AtomicBool>,
}

impl TrialManagement for RevokingSigner {
    fn sign_management_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        let signature = self.native.sign_management_classic(message, step)?;
        self.other.revoke(self.id.clone())?;
        Ok(signature)
    }

    fn sign_management_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>> {
        self.second_prompt.store(true, Ordering::SeqCst);
        self.native.sign_management_quantum(message, step)
    }
}

#[test]
fn revocation_during_admission_stops_the_next_prompt() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let proof = b.open().device_proof(id.clone(), b.native()).unwrap();
    let second_prompt = Arc::new(AtomicBool::default());
    let signer = RevokingSigner {
        native: a.native(),
        other: a.open(),
        id: id.clone(),
        second_prompt: Arc::clone(&second_prompt),
    };
    let result = a.open().admit_device(id, proof, Box::new(signer));
    assert!(!second_prompt.load(Ordering::SeqCst));
    assert_eq!(result, Err(TrialError::Stale));
    assert_eq!(a.open().contacts().unwrap().len(), 0);
    assert!(a.open().device_links().unwrap().is_empty());
}

#[test]
fn a_mismatched_local_introduction_cannot_issue_a_device_proof() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let ab = a.link(&b).unwrap();
    b.open()
        .run(|s| {
            s.journal.pins[0].sent = crate::identity::Enrollment::make(2)?;
            Ok(())
        })
        .unwrap();
    assert!(b.open().device_proof(ab, b.native()).is_err());
}
