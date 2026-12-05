// SPDX-License-Identifier: MPL-2.0

use der::{
    Encode, Tag, TagNumber,
    asn1::{AnyRef, ObjectIdentifier},
};
use p256::ecdsa::{Signature, SigningKey, signature::Signer};

use super::*;

const NONCE: [u8; 32] = [7; 32];
const APP: [u8; 32] = [8; 32];
const NOW: u64 = 1_800_000_000;
const STATUS: &[u8] = br#"{"entries":{"ff":{"status":"REVOKED"}}}"#;

fn node(tag: Tag, value: &[u8]) -> Vec<u8> {
    AnyRef::new(tag, value).unwrap().to_der().unwrap()
}

fn seq(fields: &[Vec<u8>]) -> Vec<u8> {
    node(Tag::Sequence, &fields.concat())
}

fn explicit(n: u32, data: &[u8]) -> Vec<u8> {
    node(TagNumber(n).context_specific(true), data)
}

fn int(n: u32) -> Vec<u8> {
    n.to_der().unwrap()
}

fn octets(bytes: &[u8]) -> Vec<u8> {
    node(Tag::OctetString, bytes)
}

fn oid(id: &str) -> Vec<u8> {
    ObjectIdentifier::new(id).unwrap().to_der().unwrap()
}

fn set(value: &[u8]) -> Vec<u8> {
    node(Tag::Set, value)
}

fn app() -> Vec<u8> {
    let pkg = seq(&[octets(b"dev.po4yka.pact.exchange"), int(1)]);
    explicit(709, &octets(&seq(&[set(&pkg), set(&octets(&APP))])))
}

fn boot(locked: bool, state: u8) -> Vec<u8> {
    explicit(
        704,
        &seq(&[
            octets(&[5; 32]),
            locked.to_der().unwrap(),
            node(Tag::Enumerated, &[state]),
            octets(&[6; 32]),
        ]),
    )
}

fn hardware() -> Vec<Vec<u8>> {
    vec![
        explicit(1, &set(&int(2))),
        explicit(2, &int(3)),
        explicit(3, &int(256)),
        explicit(5, &set(&int(4))),
        explicit(10, &int(1)),
        explicit(503, &[5, 0]),
        explicit(508, &[5, 0]),
        explicit(702, &int(0)),
        boot(true, 0),
    ]
}

fn record(level: u8, software: &[Vec<u8>], hardware: &[Vec<u8>]) -> Vec<u8> {
    seq(&[
        int(400),
        node(Tag::Enumerated, &[level]),
        int(400),
        node(Tag::Enumerated, &[level]),
        octets(&NONCE),
        octets(&[]),
        seq(software),
        seq(hardware),
    ])
}

fn full_record() -> Vec<u8> {
    record(1, &[app()], &hardware())
}

#[test]
fn requires_generated_hardware_key_with_its_own_confirmation_restriction() {
    assert_eq!(keymint::check(&full_record(), &NONCE, &APP), Ok(()));
    assert!(keymint::check(&record(0, &[app()], &hardware()), &NONCE, &APP).is_err());
    let mut hw = hardware();
    let confirmation = hw.remove(6);
    assert!(
        keymint::check(
            &record(1, &[confirmation.clone(), app()], &hw),
            &NONCE,
            &APP
        )
        .is_err()
    );
    assert!(
        keymint::check(
            &record(1, &[confirmation, app()], &hardware()),
            &NONCE,
            &APP
        )
        .is_err()
    );
    for (index, changed) in [
        (0, explicit(1, &set(&[int(2), int(7)].concat()))),
        (3, explicit(5, &set(&int(0)))),
        (4, explicit(10, &int(2))),
        (6, explicit(508, &int(1))),
        (7, explicit(702, &int(2))),
        (8, boot(false, 0)),
        (8, boot(true, 1)),
    ] {
        let mut hw = hardware();
        hw[index] = changed;
        assert!(keymint::check(&record(1, &[app()], &hw), &NONCE, &APP).is_err());
    }
    assert!(keymint::check(&full_record(), &[9; 32], &APP).is_err());
    assert!(keymint::check(&full_record(), &NONCE, &[9; 32]).is_err());
}

fn signer(id: u8) -> SigningKey {
    SigningKey::from_slice(&[id; 32]).unwrap()
}

fn public(id: u8) -> Vec<u8> {
    signer(id)
        .verifying_key()
        .to_sec1_point(false)
        .as_bytes()
        .to_vec()
}

fn spki(id: u8) -> Vec<u8> {
    seq(&[
        seq(&[oid("1.2.840.10045.2.1"), oid("1.2.840.10045.3.1.7")]),
        bits(&public(id)),
    ])
}

fn bits(value: &[u8]) -> Vec<u8> {
    node(Tag::BitString, &[&[0], value].concat())
}

fn name(id: u8) -> Vec<u8> {
    seq(&[set(&seq(&[
        oid("2.5.4.3"),
        node(Tag::Utf8String, id.to_string().as_bytes()),
    ]))])
}

fn extension(id: &str, value: &[u8]) -> Vec<u8> {
    seq(&[oid(id), octets(value)])
}

fn certificate(id: u8, issuer: u8, attested: bool) -> Vec<u8> {
    let mut extensions = if id == 1 {
        vec![extension("2.5.29.15", &[3, 2, 7, 0x80])]
    } else {
        vec![
            extension("2.5.29.19", &seq(&[true.to_der().unwrap()])),
            extension("2.5.29.15", &[3, 2, 2, 4]),
        ]
    };
    if attested {
        extensions.push(extension("1.3.6.1.4.1.11129.2.1.17", &full_record()));
    }
    let algorithm = seq(&[oid("1.2.840.10045.4.3.2")]);
    let tbs = seq(&[
        explicit(0, &int(2)),
        int(u32::from(id)),
        algorithm.clone(),
        name(issuer),
        seq(&[
            node(Tag::UtcTime, b"260101000000Z"),
            node(Tag::UtcTime, b"280101000000Z"),
        ]),
        name(id),
        spki(id),
        explicit(3, &seq(&extensions)),
    ]);
    let signature: Signature = signer(issuer).sign(&tbs);
    seq(&[tbs, algorithm, bits(signature.to_der().as_bytes())])
}

fn chain() -> Vec<Vec<u8>> {
    vec![
        certificate(1, 128, true),
        certificate(128, 3, false),
        certificate(3, 3, false),
    ]
}

#[test]
fn validates_signed_path_but_never_trusts_a_test_root() {
    let certs = chain();
    let (key, serials) = check_chain(&certs, &NONCE, &APP, NOW).unwrap();
    assert_eq!(serials, [&[1][..], &[0, 128][..], &[3][..]]);
    assert_eq!(key.key.as_slice(), public(1));
    assert_eq!(key.expires, 1_830_297_600);
    assert_eq!(revocation::check(STATUS, &serials), Ok(()));
    assert!(
        verify(
            &certs,
            &NONCE,
            &APP,
            Status {
                bytes: STATUS,
                fetched: NOW,
                max_age: 60
            },
            NOW
        )
        .is_err()
    );
    assert!(check_chain(&certs, &NONCE, &APP, NOW + 100_000_000).is_err());
    for serial in ["1", "80", "3"] {
        let blocked = format!(r#"{{"entries":{{"{serial}":{{"status":"SUSPENDED"}}}}}}"#);
        assert!(revocation::check(blocked.as_bytes(), &serials).is_err());
    }
}

#[test]
fn rejects_a_subordinate_attestation_or_a_broken_signature() {
    let mut certs = chain();
    certs[1] = certificate(128, 3, true);
    assert!(check_chain(&certs, &NONCE, &APP, NOW).is_err());
    certs[1] = certificate(128, 3, false);
    *certs[0].last_mut().unwrap() ^= 1;
    assert!(check_chain(&certs, &NONCE, &APP, NOW).is_err());
}

#[test]
fn requires_an_exact_ordered_chain_and_one_attestation() {
    let mut certs = chain();
    certs.insert(1, certificate(80, 128, false));
    assert!(check_chain(&certs, &NONCE, &APP, NOW).is_err());
    certs[0] = certificate(1, 80, true);
    assert!(check_chain(&certs, &NONCE, &APP, NOW).is_ok());
    certs.swap(1, 2);
    assert!(check_chain(&certs, &NONCE, &APP, NOW).is_err());
    certs.swap(1, 2);
    certs[0] = certificate(1, 80, false);
    assert!(check_chain(&certs, &NONCE, &APP, NOW).is_err());
}

#[test]
fn a_truncated_description_or_trailing_field_is_not_evidence() {
    let mut record = full_record();
    for end in 0..record.len() {
        assert!(keymint::check(&record[..end], &NONCE, &APP).is_err());
    }
    record.push(0);
    assert!(keymint::check(&record, &NONCE, &APP).is_err());
}
