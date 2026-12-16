// SPDX-License-Identifier: MPL-2.0

//! Tests of the candidate pairing and capsule of the trial path.

use crate::{
    TrialClock, TrialComparison, TrialError, TrialExchange, TrialNative, TrialPublicKeys,
    error::Result,
};
use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::{Signature, signature::Signer};
use pact_protocol::binding::Direction;

struct FakeNative {
    management: p256::ecdsa::SigningKey,
    management_pq: SigningKey<MlDsa87>,
    key: p256::ecdsa::SigningKey,
    pq: SigningKey<MlDsa87>,
}

fn public(classic: &p256::ecdsa::SigningKey, quantum: &SigningKey<MlDsa87>) -> TrialPublicKeys {
    TrialPublicKeys {
        classic: classic
            .verifying_key()
            .to_sec1_point(false)
            .as_bytes()
            .to_vec(),
        quantum: quantum.expanded_key().verifying_key().encode().to_vec(),
    }
}

impl TrialNative for FakeNative {
    fn keys(&self) -> Result<TrialPublicKeys> {
        Ok(public(&self.key, &self.pq))
    }
    fn management_keys(&self) -> Result<TrialPublicKeys> {
        Ok(public(&self.management, &self.management_pq))
    }
    fn sign_classic(&self, message: Vec<u8>) -> Result<Vec<u8>> {
        let signature: Signature = self.key.sign(&message);
        Ok(signature.to_der().as_bytes().to_vec())
    }
    fn sign_quantum(&self, message: Vec<u8>) -> Result<Vec<u8>> {
        let signature = self
            .pq
            .expanded_key()
            .sign_deterministic(&message, &[])
            .unwrap();
        Ok(signature.encode().to_vec())
    }
    fn clock(&self) -> Result<TrialClock> {
        Ok(TrialClock {
            elapsed_millis: 3000,
            utc_millis: 1_800_000_000_000,
        })
    }
}

fn device(i: u8) -> TrialExchange {
    TrialExchange::new(Box::new(FakeNative {
        management: p256::ecdsa::SigningKey::from_slice(&[i.wrapping_add(16); 32]).unwrap(),
        management_pq: SigningKey::<MlDsa87>::from_seed(&[i.wrapping_add(16); 32].into()),
        key: p256::ecdsa::SigningKey::from_slice(&[i; 32]).unwrap(),
        pq: SigningKey::<MlDsa87>::from_seed(&[i; 32].into()),
    }))
}

fn compared() -> (TrialExchange, TrialExchange) {
    let a = device(1);
    let b = device(2);
    let ac = a.offer().unwrap();
    let bc = b.offer().unwrap();
    assert_eq!(a.compare(bc).unwrap(), b.compare(ac).unwrap());
    (a, b)
}

fn inspected() -> (TrialExchange, TrialExchange) {
    let (a, b) = compared();
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    assert_eq!(a.inspect(bi).unwrap(), b.inspect(ai).unwrap());
    (a, b)
}

fn paired() -> (TrialExchange, TrialExchange) {
    let (a, b) = inspected();
    a.pair().unwrap();
    b.pair().unwrap();
    (a, b)
}

#[test]
fn two_devices_pair_and_see_the_same_codes() {
    let a = device(1);
    let b = device(2);
    let ac = a.offer().unwrap();
    let bc = b.offer().unwrap();
    let code = a.compare(bc).unwrap();
    assert_eq!(code, b.compare(ac).unwrap());
    assert_eq!((code.position, code.total, code.groups.len()), (1, 2, 16));
    assert!(a.contact().unwrap().is_none());
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    let first: TrialComparison = a.inspect(bi).unwrap();
    assert_eq!(first, b.inspect(ai).unwrap());
    assert_eq!(
        (first.position, first.total, first.groups.len()),
        (2, 2, 16)
    );
    assert!(first.groups.iter().all(|g| g.len() == 8));
    assert!(a.contact().unwrap().is_none());
    a.pair().unwrap();
    b.pair().unwrap();
    let ca = a.contact().unwrap().unwrap();
    let cb = b.contact().unwrap().unwrap();
    assert_ne!(ca.device_id, cb.device_id);
    assert_eq!(ca.relationship_id, cb.relationship_id);
    assert_eq!((ca.trust_version, ca.trust_hash.len()), (1, 64));
}

#[test]
fn rejects_the_own_offer_and_closes_the_exchange() {
    let a = device(1);
    let own = a.offer().unwrap();
    assert_eq!(a.compare(own).unwrap_err(), TrialError::Rejected);
    assert_eq!(a.introduce().unwrap_err(), TrialError::Cancelled);
}

#[test]
fn rejects_a_second_use_of_a_step() {
    let (a, _b) = compared();
    assert_eq!(a.pair().unwrap_err(), TrialError::Stale);
    let (c, d) = inspected();
    c.pair().unwrap();
    assert_eq!(c.pair().unwrap_err(), TrialError::Stale);
    assert!(d.contact().unwrap().is_none());
}

#[test]
fn rejects_a_changed_introduction() {
    let (a, b) = compared();
    let _ = a.introduce().unwrap();
    let mut bi = b.introduce().unwrap();
    let last = bi.len() - 1;
    bi[last] ^= 1;
    assert_eq!(a.inspect(bi).unwrap_err(), TrialError::Rejected);
}

#[test]
fn rejects_an_introduction_for_another_pairing() {
    let (a, b) = compared();
    let (_c, d) = compared();
    let _ = a.introduce().unwrap();
    let _ = b.introduce().unwrap();
    let foreign = d.introduce().unwrap();
    assert_eq!(a.inspect(foreign).unwrap_err(), TrialError::Rejected);
}

fn open_as(
    exchange: &TrialExchange,
    direction: Direction,
    outbound: bool,
    packet: &[u8],
) -> Result<Vec<u8>> {
    exchange.run(|s| {
        let route = s.pairing.ready()?.route(direction, outbound);
        s.pairing.open(&route, packet).map(|clear| clear.to_vec())
    })
}

fn seal_from(exchange: &TrialExchange, direction: Direction, content: &[u8]) -> Result<Vec<u8>> {
    exchange.run(|s| {
        let route = s.pairing.ready()?.route(direction, true);
        s.pairing.seal(&route, content)
    })
}

#[test]
fn a_capsule_goes_from_one_device_to_the_other() {
    let (a, b) = paired();
    let content = b"test contact check".to_vec();
    let packet = seal_from(&a, Direction::Request, &content).unwrap();
    assert!(!packet.windows(content.len()).any(|w| w == content));
    let clear = open_as(&b, Direction::Request, false, &packet).unwrap();
    assert_eq!(clear, content);
    let reply = seal_from(&b, Direction::Response, b"reply").unwrap();
    assert_eq!(
        open_as(&a, Direction::Response, false, &reply).unwrap(),
        b"reply"
    );
}

#[test]
fn a_capsule_opens_one_time_only() {
    let (a, b) = paired();
    let packet = seal_from(&a, Direction::Request, b"one").unwrap();
    open_as(&b, Direction::Request, false, &packet).unwrap();
    assert_eq!(
        open_as(&b, Direction::Request, false, &packet).unwrap_err(),
        TrialError::Rejected
    );
}

#[test]
fn a_changed_capsule_does_not_open() {
    let (a, _) = paired();
    let length = seal_from(&a, Direction::Request, b"one").unwrap().len();
    for index in [0, 40, length / 2, length - 1] {
        let (a, b) = paired();
        let mut packet = seal_from(&a, Direction::Request, b"one").unwrap();
        packet[index] ^= 1;
        assert_eq!(
            open_as(&b, Direction::Request, false, &packet).unwrap_err(),
            TrialError::Rejected,
            "byte {index}"
        );
    }
}

#[test]
fn a_short_capsule_does_not_open() {
    let (a, b) = paired();
    let mut packet = seal_from(&a, Direction::Request, b"one").unwrap();
    packet.truncate(packet.len() - 1);
    assert!(open_as(&b, Direction::Request, false, &packet).is_err());
}

#[test]
fn a_capsule_does_not_open_on_the_wrong_route_or_device() {
    let (a, b) = paired();
    let packet = seal_from(&a, Direction::Request, b"one").unwrap();
    assert!(open_as(&b, Direction::Response, false, &packet).is_err());
    let (_, c) = paired();
    assert!(open_as(&c, Direction::Request, false, &packet).is_err());
    let (a, _) = paired();
    let packet = seal_from(&a, Direction::Request, b"one").unwrap();
    assert!(open_as(&a, Direction::Request, false, &packet).is_err());
}
