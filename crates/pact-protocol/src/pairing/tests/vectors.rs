// SPDX-License-Identifier: MPL-2.0

//! The pairing items of `protocol/vectors/items.txt` and the key bundles of
//! `protocol/vectors/key-bundle.txt` through the release codecs.

use pact_codec::Writer;

use super::*;
use crate::request::tests::hex;

const ITEMS: &str = include_str!("../../../../../protocol/vectors/items.txt");
const BUNDLES: &str = include_str!("../../../../../protocol/vectors/key-bundle.txt");

fn item(name: &str) -> Vec<u8> {
    let row = ITEMS
        .lines()
        .find_map(|line| line.strip_prefix(name)?.strip_prefix('|'))
        .unwrap();
    hex(row.split('|').nth(1).unwrap())
}

/// The item without the array head and the label.
fn unlabelled(name: &str, label: &str) -> Vec<u8> {
    let mut w = Writer::default();
    w.array(2).unwrap();
    w.text(label).unwrap();
    item(name)
        .strip_prefix(w.finish().as_slice())
        .unwrap()
        .to_vec()
}

fn initiator() -> Party {
    let state = TrustState::decode(DOMAIN, &item("initial trust state")).unwrap();
    let offer = Offer::decode(DOMAIN, &item("initiator pairing offer")).unwrap();
    let core = unlabelled("device key bundle", "Pact/DeviceKeyBundle/1");
    let bundle = DeviceKeyBundle::decode(&core).unwrap();
    assert_eq!(bundle.encode().unwrap(), core);
    let policy = IdentityPolicy::decode(DOMAIN, &item("identity policy")).unwrap();
    let mut head = Writer::default();
    head.array(4).unwrap();
    head.text("Pact/SigningBundle/1").unwrap();
    head.bytes(offer.bundle.as_bytes()).unwrap();
    head.uint(4).unwrap();
    let signing = item("biometric signing bundle");
    let keys = signing.strip_prefix(head.finish().as_slice()).unwrap();
    let biometric = Some(SigningKeys::decode_biometric(keys).unwrap());
    Party::new(DOMAIN, offer, bundle, biometric, state, policy).unwrap()
}

/// The vectors have no bundle of the responder, only a placeholder hash.
fn responder() -> Party {
    let mut party = device(BORIS).party;
    party.offer = Offer::decode(DOMAIN, &item("responder pairing offer")).unwrap();
    party
}

#[test]
fn the_items_decode_and_encode_to_the_same_bytes() {
    let party = initiator();
    let package = party.package().unwrap();
    assert_eq!(package.offer, item("initiator pairing offer"));
    assert_eq!(package.state, item("initial trust state"));
    assert_eq!(package.policy, item("identity policy"));
    assert_eq!(
        responder().offer.encode(DOMAIN).unwrap(),
        item("responder pairing offer")
    );
    for name in [
        "trust state before revocation",
        "trust state after revocation",
        "trust state before admission",
        "trust state after admission",
    ] {
        let bytes = item(name);
        let state = TrustState::decode(DOMAIN, &bytes).unwrap();
        assert_eq!(state.encode(DOMAIN).unwrap(), bytes, "{name}");
    }
}

#[test]
fn the_verifier_gives_the_outcome_of_each_key_bundle() {
    let rows: Vec<_> = BUNDLES.lines().filter(|l| !l.starts_with('#')).collect();
    assert_eq!(rows.len(), 2);
    for row in rows {
        let [name, outcome, core] = row.split('|').collect::<Vec<_>>().try_into().unwrap();
        let core = hex(core);
        let bundle = DeviceKeyBundle::decode(&core).unwrap();
        assert!(bundle.confirmation.is_some(), "{name}");
        assert_eq!(bundle.encode().unwrap(), core, "{name}");
        let expected = match outcome {
            "ok" => Ok(()),
            "malformed" => Err(MALFORMED),
            _ => unreachable!("unknown outcome"),
        };
        assert_eq!(bundle.hash(DOMAIN).map(|_| ()), expected, "{name}");
    }
}

#[test]
fn the_messages_of_the_initiator_have_the_bytes_of_the_vectors() {
    let policy = RelationshipPolicy::decode(DOMAIN, &item("relationship policy")).unwrap();
    let exchange = Exchange::new(
        Role::Initiator,
        initiator(),
        responder(),
        relationship(),
        policy,
    )
    .unwrap();
    assert_eq!(exchange.transcript(), item("pairing transcript"));
    assert_eq!(
        *exchange.confirmation(&challenge(0x2a)).unwrap(),
        item("initiator pairing confirmation")
    );
    assert_eq!(
        *exchange.possession().unwrap(),
        item("initiator approval possession")
    );
    assert_eq!(
        *exchange.acknowledgment(&challenge(0x2b)).unwrap(),
        item("initiator key acknowledgment")
    );
}
