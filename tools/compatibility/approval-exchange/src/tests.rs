// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::api::Result;
use hpke::{Kem, Serializable, kem::XWing};
use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::{Signature, signature::Signer};
use pact_crypto::vault::SystemEntropy;
use std::{
    path::PathBuf,
    sync::{
        Arc, Mutex, Weak,
        atomic::{AtomicU64, Ordering},
    },
};

thread_local! {
    static CLOCK_READS: std::cell::RefCell<std::collections::VecDeque<u64>> = const {
        std::cell::RefCell::new(std::collections::VecDeque::new())
    };
}

struct TestKeys {
    management: p256::ecdsa::SigningKey,
    management_pq: SigningKey<MlDsa87>,
    retire: Arc<Mutex<Weak<Exchange>>>,
    key: p256::ecdsa::SigningKey,
    pq: SigningKey<MlDsa87>,
    elapsed: Arc<AtomicU64>,
    utc: Arc<AtomicU64>,
    cancel_on_clock: Arc<Mutex<Weak<Exchange>>>,
    latency: Arc<AtomicU64>,
    prompts: Arc<AtomicU64>,
    authorizations: Arc<Mutex<Vec<Authorization>>>,
}

impl ExchangeNative for TestKeys {
    fn keys(&self) -> Result<PublicKeys> {
        Ok(PublicKeys {
            classic: self
                .key
                .verifying_key()
                .to_sec1_point(false)
                .as_bytes()
                .to_vec(),
            quantum: self.pq.expanded_key().verifying_key().encode().to_vec(),
        })
    }
    fn management_keys(&self) -> Result<PublicKeys> {
        Ok(PublicKeys {
            classic: self
                .management
                .verifying_key()
                .to_sec1_point(false)
                .as_bytes()
                .to_vec(),
            quantum: self
                .management_pq
                .expanded_key()
                .verifying_key()
                .encode()
                .to_vec(),
        })
    }
    fn sign_management_classic(
        &self,
        message: Vec<u8>,
        progress: Authorization,
    ) -> Result<Vec<u8>> {
        self.authorizations.lock().unwrap().push(progress);
        if let Some(exchange) = self.retire.lock().unwrap().upgrade() {
            exchange.vault.lock()?;
        }
        let s: Signature = self.management.sign(&message);
        Ok(s.to_der().as_bytes().to_vec())
    }
    fn sign_management_quantum(
        &self,
        message: Vec<u8>,
        progress: Authorization,
    ) -> Result<Vec<u8>> {
        self.authorizations.lock().unwrap().push(progress);
        assert!(self.retire.lock().unwrap().upgrade().is_none());
        Ok(self
            .management_pq
            .expanded_key()
            .sign_deterministic(&message, &[])
            .unwrap()
            .encode()
            .to_vec())
    }
    fn sign_classic(&self, message: Vec<u8>, progress: Authorization) -> Result<Vec<u8>> {
        self.authorizations.lock().unwrap().push(progress);
        self.elapsed
            .fetch_add(self.latency.load(Ordering::Acquire), Ordering::Release);
        self.prompts.fetch_add(1, Ordering::Release);
        if let Some(exchange) = self.retire.lock().unwrap().upgrade() {
            exchange.lock();
        }
        let signature: Signature = self.key.sign(&message);
        Ok(signature.to_der().as_bytes().to_vec())
    }
    fn sign_quantum(&self, message: Vec<u8>, progress: Authorization) -> Result<Vec<u8>> {
        self.authorizations.lock().unwrap().push(progress);
        self.prompts.fetch_add(1, Ordering::Release);
        Ok(self
            .pq
            .expanded_key()
            .sign_deterministic(&message, &[])
            .unwrap()
            .encode()
            .to_vec())
    }
    fn clock(&self) -> Result<ExchangeClock> {
        if let Some(exchange) = self.cancel_on_clock.lock().unwrap().upgrade() {
            exchange.admission_cancel()?;
        }
        let utc_millis = CLOCK_READS
            .with(|q| q.borrow_mut().pop_front())
            .unwrap_or_else(|| self.utc.load(Ordering::Acquire));
        if utc_millis == u64::MAX {
            return Err(ExchangeError::Unavailable);
        }
        Ok(ExchangeClock {
            elapsed_millis: self.elapsed.load(Ordering::Acquire),
            utc_millis,
        })
    }
    fn enroll(&self, _: Vec<u8>) -> Result<Vec<Vec<u8>>> {
        Ok(Vec::new())
    }
    fn confirm(&self, _: String, _: Vec<u8>, _: Authorization) -> Result<Vec<u8>> {
        panic!("No proof requested")
    }
    fn sign_confirmation(&self) -> Result<Vec<u8>> {
        panic!("No attestation key registered")
    }
}

pub(crate) struct Device {
    slots: Arc<rotation::Slots>,
    pub(crate) session: Arc<Exchange>,
    retire: Arc<Mutex<Weak<Exchange>>>,
    clock: Arc<AtomicU64>,
    utc: Arc<AtomicU64>,
    cancel_on_clock: Arc<Mutex<Weak<Exchange>>>,
    latency: Arc<AtomicU64>,
    prompts: Arc<AtomicU64>,
    authorizations: Arc<Mutex<Vec<Authorization>>>,
    pub(crate) path: PathBuf,
}

impl Device {
    pub(crate) fn interrupt_signing(&self) {
        *self.retire.lock().unwrap() = Arc::downgrade(&self.session);
    }

    pub(crate) fn reopen(&self) -> pact_vault::Vault {
        self.session.lock();
        let v = rotation::trial_vault(self.path.clone(), self.clock.clone(), &self.slots);
        v.unlock().unwrap();
        v
    }
}

impl Drop for Device {
    fn drop(&mut self) {
        self.session.lock();
        std::fs::remove_dir_all(&self.path).unwrap();
    }
}

pub(crate) fn device(i: u8) -> Device {
    let path = std::env::temp_dir().join(format!(
        "pact-session-{}",
        u64::from_be_bytes(SystemEntropy::public_bytes().unwrap())
    ));
    std::fs::create_dir(&path).unwrap();
    let clock = Arc::new(AtomicU64::new(3000));
    let utc = Arc::new(AtomicU64::new(1_800_000_000_000));
    let prompts = Arc::new(AtomicU64::new(0));
    let latency = Arc::new(AtomicU64::new(0));
    let retire = Arc::new(Mutex::new(Weak::new()));
    let cancel_on_clock = Arc::new(Mutex::new(Weak::new()));
    let authorizations = Arc::new(Mutex::new(Vec::new()));
    let keys = TestKeys {
        management: p256::ecdsa::SigningKey::from_slice(&[i + 16; 32]).unwrap(),
        management_pq: SigningKey::<MlDsa87>::from_seed(&[i + 16; 32].into()),
        retire: retire.clone(),
        prompts: prompts.clone(),
        authorizations: authorizations.clone(),
        latency: latency.clone(),
        key: p256::ecdsa::SigningKey::from_slice(&[i; 32]).unwrap(),
        pq: SigningKey::<MlDsa87>::from_seed(&[i; 32].into()),
        elapsed: clock.clone(),
        utc: utc.clone(),
        cancel_on_clock: cancel_on_clock.clone(),
    };
    let slots = Arc::default();
    let vault = rotation::trial_vault(path.clone(), clock.clone(), &slots);
    let session = Exchange::foreground(
        Box::new(keys),
        path.to_str().unwrap().to_owned(),
        Arc::new(vault),
    )
    .unwrap();
    Device {
        slots,
        session: Arc::new(session),
        retire,
        prompts,
        authorizations,
        latency,
        clock,
        utc,
        cancel_on_clock,
        path,
    }
}

pub(crate) fn paired() -> (Device, Device) {
    let (a, b) = compared();
    a.session.pair().unwrap();
    b.session.pair().unwrap();
    (a, b)
}

fn compared() -> (Device, Device) {
    let a = device(1);
    let b = device(2);
    let ac = a.session.offer().unwrap();
    let bc = b.session.offer().unwrap();
    assert_eq!(
        a.session.compare(bc).unwrap(),
        b.session.compare(ac).unwrap()
    );
    let ai = a.session.introduce().unwrap();
    let bi = b.session.introduce().unwrap();
    assert_eq!(
        a.session.inspect(bi).unwrap(),
        b.session.inspect(ai).unwrap()
    );
    (a, b)
}

#[test]
fn authenticates_both_decisions_and_releases_only_committed_bytes() {
    for (decision, expected) in [
        (true, ContactDecision::Approved),
        (false, ContactDecision::Declined),
    ] {
        let (a, b) = paired();
        let request = a.session.request().unwrap();
        a.session.handoff(request.clone()).unwrap();
        assert!(
            b.session
                .review(request)
                .unwrap()
                .contains("Test contact check")
        );
        let packet = b.session.reply(decision).unwrap();
        assert_eq!(b.session.reply(decision).unwrap(), packet);
        b.session.handoff(packet.clone()).unwrap();
        assert_eq!(b.prompts.load(Ordering::Acquire), 2);
        assert_eq!(
            *b.authorizations.lock().unwrap(),
            [Authorization::new(1, 2), Authorization::new(2, 2)]
        );
        let result = a.session.accept(packet.clone()).unwrap();
        assert_eq!(result.decision, expected);
        let id = result.device_id.replace(' ', "");
        assert_eq!(id.len(), 64);
        assert!(id.bytes().all(|byte| byte.is_ascii_hexdigit()));
        assert!(!result.trusted_display);
        assert_eq!(a.session.accept(packet), Err(ExchangeError::Stale));
    }
}

#[test]
fn rejects_foreign_routes_and_ciphertext_changes() {
    let (a, b) = paired();
    let (c, d) = paired();
    let request = a.session.request().unwrap();
    assert_eq!(
        d.session.review(request.clone()),
        Err(ExchangeError::Rejected)
    );
    b.session.review(request).unwrap();
    let mut packet = b.session.reply(true).unwrap();
    c.session.request().unwrap();
    assert!(c.session.accept(packet.clone()).is_err());
    *packet.last_mut().unwrap() ^= 1;
    assert!(a.session.accept(packet).is_err());
}

#[test]
fn suppresses_expired_outbox_and_pending_acceptance() {
    let (a, b) = paired();
    b.session.review(a.session.request().unwrap()).unwrap();
    let packet = b.session.reply(true).unwrap();
    for d in [&a, &b] {
        d.clock.fetch_add(300_000, Ordering::Release);
    }
    assert_eq!(b.session.reply(true), Err(ExchangeError::Stale));
    assert_eq!(a.session.accept(packet), Err(ExchangeError::Stale));
}

#[test]
fn refuses_late_authorization_and_a_conflicting_decision() {
    let (a, b) = paired();
    b.session.review(a.session.request().unwrap()).unwrap();
    b.session.reply(false).unwrap();
    assert_eq!(b.session.reply(true), Err(ExchangeError::Rejected));
    a.session.lock();
    assert_eq!(a.session.accept(Vec::new()), Err(ExchangeError::Cancelled));
}

#[test]
fn draft_05_seed_and_key_match_the_pinned_go_and_apple_check() {
    let ikm = [
        0xc8, 0x57, 0x5d, 0x13, 0x7d, 0xea, 0xb9, 0x9a, 0xc9, 0x8f, 0xb0, 0x87, 0x30, 0x48, 0xc8,
        0x3c, 0x3a, 0x1f, 0x47, 0xef, 0x5b, 0x40, 0x9f, 0x60, 0x9c, 0x0c, 0xa6, 0x52, 0xf5, 0x8c,
        0x83, 0xe0,
    ];
    let (sk, pk) = XWing::derive_keypair(&ikm);
    let seed = pact_crypto::secret::SecretBytes::from_vec(sk.to_bytes().to_vec()).unwrap();
    assert_eq!(
        pact_crypto::vault::recipient_public(&seed).unwrap(),
        pk.to_bytes().to_vec()
    );
    let hex = |v: &[u8]| pairing::fingerprint(v).replace(' ', "");
    assert_eq!(
        hex(&sk.to_bytes()),
        "b6bfa0299b955e85224df2e468f29eeab377ff3b96d4462b39447a22d32b91be"
    );
    assert_eq!(
        hex(ring::digest::digest(&ring::digest::SHA256, &pk.to_bytes()).as_ref()),
        "ad42b3d8669605eb351273b945e2f4bfe62986517b411e606c225d96d4de9099"
    );
}

#[test]
fn deadline_blocks_second_prompt_and_final_publication() {
    let (a, b) = paired();
    let request = a.session.request().unwrap();
    b.session.review(request.clone()).unwrap();
    b.latency.store(300_000, Ordering::Release);
    assert_eq!(b.session.reply(true), Err(ExchangeError::Stale));
    assert_eq!(b.prompts.load(Ordering::Acquire), 1);
    a.clock.fetch_add(300_000, Ordering::Release);
    assert_eq!(a.session.handoff(request), Err(ExchangeError::Stale));
}

#[test]
fn lock_during_authorization_discards_the_signature() {
    let (a, b) = paired();
    b.session.review(a.session.request().unwrap()).unwrap();
    *b.retire.lock().unwrap() = Arc::downgrade(&b.session);
    assert_eq!(b.session.reply(true), Err(ExchangeError::Cancelled));
    assert_eq!(b.prompts.load(Ordering::Acquire), 1);
    let db = rusqlite::Connection::open(b.path.join("session.sqlite")).unwrap();
    let count: u32 = db
        .query_row("SELECT COUNT(*) FROM messages", [], |r| r.get(0))
        .unwrap();
    assert_eq!(count, 1);
}

#[test]
fn rejects_replaced_committed_bytes() {
    let (a, b) = paired();
    b.session.review(a.session.request().unwrap()).unwrap();
    b.session.reply(true).unwrap();
    let db = rusqlite::Connection::open(b.path.join("session.sqlite")).unwrap();
    db.execute("UPDATE messages SET capsule=zeroblob(128) WHERE id=2", [])
        .unwrap();
    assert_eq!(b.session.reply(true), Err(ExchangeError::Storage));
    assert_eq!(b.prompts.load(Ordering::Acquire), 2);
}
#[test]
fn refuses_final_handoff_if_the_outbox_entry_has_disappeared() {
    let (a, b) = paired();
    b.session.review(a.session.request().unwrap()).unwrap();
    let packet = b.session.reply(false).unwrap();
    let db = rusqlite::Connection::open(b.path.join("session.sqlite")).unwrap();
    db.execute("DELETE FROM messages WHERE id=2", []).unwrap();
    assert_eq!(b.session.handoff(packet), Err(ExchangeError::Storage));
    assert_eq!(b.prompts.load(Ordering::Acquire), 2);
}
mod registration;
mod rotation;
mod updates;

mod admission;
