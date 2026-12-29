// SPDX-License-Identifier: MPL-2.0

use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::signature::Signer;
use pact_codec::Writer;
use pact_crypto::signature::{CompositeVerifyingKey, MlDsa87PublicKey, P256PublicKey};
use pact_types::{
    Challenge, DeviceId, ErrorCategory, KeyBundleHash, KeyPurpose, TrustStateHash,
    TrustStateVersion,
};

use super::{LABEL, PinnedSigningBundle, SignedRequest, TrustHead};
use crate::request::tests::{CONTACT_CHECK, hex, request};
use crate::request::{ApprovalRequest, Intent};

/// The positive vector. A short Python script that writes each CBOR head by
/// hand (not `pact-codec`) made it from the table of
/// `protocol/schemas/signed-object.md`, with the contact check vector of the
/// request tests as the body.
const VECTOR: &str = concat!(
    "8b73506163742f5369676e65644f626a6563742f310101010258409999999999",
    "9999999999999999999999999999999999999999999999999999999999999999",
    "9999999999999999999999999999999999999999999999999999995820333333",
    "3333333333333333333333333333333333333333333333333333333333582044",
    "4444444444444444444444444444444444444444444444444444444444444458",
    "2066666666666666666666666666666666666666666666666666666666666666",
    "6682045840aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    "aaaaaaaaaa8300590158b3010102582011111111111111111111111111111111",
    "1111111111111111111111111111111103582022222222222222222222222222",
    "2222222222222222222222222222222222222204582033333333333333333333",
    "3333333333333333333333333333333333333333333305070658204444444444",
    "4444444444444444444444444444444444444444444444444444440758405555",
    "5555555555555555555555555555555555555555555555555555555555555555",
    "5555555555555555555555555555555555555555555555555555555555550858",
    "2066666666666666666666666666666666666666666666666666666666666666",
    "6609010a010ba00c8201020d1a6b49d2000e1a6b49d32c0f0110031158407777",
    "7777777777777777777777777777777777777777777777777777777777777777",
    "7777777777777777777777777777777777777777777777777777777777771201",
    "1302f6",
);

const BUNDLE: [u8; 64] = [0x99; 64];
/// The `initiator_device_id` of the request fixture.
const SENDER: [u8; 32] = [0x33; 32];

fn object() -> SignedRequest {
    SignedRequest {
        request: request(Intent::ContactCheck),
        signing_bundle_hash: KeyBundleHash::from_bytes(BUNDLE),
        sender_trust_head: TrustHead {
            version: TrustStateVersion::new(4).unwrap(),
            state_hash: TrustStateHash::from_bytes([0xaa; 64]),
        },
    }
}

/// Encodes one element of the object with `pact-codec`.
fn element(write: impl FnOnce(&mut Writer) -> Result<(), ErrorCategory>) -> Vec<u8> {
    let mut w = Writer::default();
    write(&mut w).unwrap();
    w.finish()
}

/// The eleven encoded elements of the positive vector.
fn parts() -> Vec<Vec<u8>> {
    vec![
        element(|w| w.text("Pact/SignedObject/1")),
        element(|w| w.uint(1)),
        element(|w| w.uint(1)),
        element(|w| w.uint(1)),
        element(|w| w.uint(2)),
        element(|w| w.bytes(&BUNDLE)),
        element(|w| w.bytes(&[0x33; 32])),
        element(|w| w.bytes(&[0x44; 32])),
        element(|w| w.bytes(&[0x66; 32])),
        head(4),
        payload(&hex(CONTACT_CHECK)),
    ]
}

fn head(version: u64) -> Vec<u8> {
    element(|w| {
        w.array(2)?;
        w.uint(version)?;
        w.bytes(&[0xaa; 64])
    })
}

fn payload(body: &[u8]) -> Vec<u8> {
    element(|w| {
        w.array(3)?;
        w.uint(0)?;
        w.bytes(body)?;
        w.null()
    })
}

/// Joins the elements into an array. The tests use fewer than 24 elements.
fn assemble(parts: &[Vec<u8>]) -> Vec<u8> {
    let mut bytes = vec![0x80 | u8::try_from(parts.len()).unwrap()];
    for part in parts {
        bytes.extend(part);
    }
    bytes
}

fn with(index: usize, value: Vec<u8>) -> Vec<u8> {
    let mut parts = parts();
    parts[index] = value;
    assemble(&parts)
}

type Keys = (p256::ecdsa::SigningKey, SigningKey<MlDsa87>);

fn keys() -> Keys {
    keys_from(0x01, 0x02)
}

/// The keys of the biometric bundle.
fn biometric_keys() -> Keys {
    keys_from(0x05, 0x06)
}

fn keys_from(classic: u8, quantum: u8) -> Keys {
    (
        p256::ecdsa::SigningKey::from_slice(&[classic; 32]).unwrap(),
        SigningKey::<MlDsa87>::from_seed(&[quantum; 32].into()),
    )
}

fn bundle(device: [u8; 32], purpose: KeyPurpose, hash: [u8; 64]) -> PinnedSigningBundle {
    pinned(device, purpose, hash, &keys())
}

fn biometric_bundle(device: [u8; 32]) -> PinnedSigningBundle {
    pinned(
        device,
        KeyPurpose::BiometricApprovalSigning,
        [9; 64],
        &biometric_keys(),
    )
}

fn pinned(
    device: [u8; 32],
    purpose: KeyPurpose,
    hash: [u8; 64],
    (classic, post_quantum): &Keys,
) -> PinnedSigningBundle {
    let key = CompositeVerifyingKey::new(
        P256PublicKey::from_bytes(classic.verifying_key().to_sec1_point(false).as_bytes()).unwrap(),
        MlDsa87PublicKey::from_bytes(&post_quantum.expanded_key().verifying_key().encode())
            .unwrap(),
    );
    PinnedSigningBundle::new(
        DeviceId::from_bytes(device),
        KeyBundleHash::from_bytes(hash),
        purpose,
        key,
    )
}

/// The low-S P-256 signature and the ML-DSA-87 signature of the message.
fn signatures(message: &[u8]) -> (Vec<u8>, Vec<u8>) {
    signatures_of(message, &keys())
}

fn biometric_signatures(message: &[u8]) -> (Vec<u8>, Vec<u8>) {
    signatures_of(message, &biometric_keys())
}

fn signatures_of(message: &[u8], (classic, post_quantum): &Keys) -> (Vec<u8>, Vec<u8>) {
    let signature: p256::ecdsa::Signature = classic.sign(message);
    let post_quantum = post_quantum
        .expanded_key()
        .sign_deterministic(message, &[])
        .unwrap();
    (
        signature.normalize_s().to_bytes().to_vec(),
        post_quantum.encode().to_vec(),
    )
}

#[test]
fn encodes_and_decodes_the_positive_vector() {
    assert_eq!(object().to_be_signed().unwrap(), hex(VECTOR));
    assert_eq!(SignedRequest::decode(&hex(VECTOR), LABEL), Ok(object()));
}

#[test]
fn the_mutation_helper_builds_the_positive_vector() {
    assert_eq!(assemble(&parts()), hex(VECTOR));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn verifies_two_valid_signatures_of_the_pinned_bundle() {
    let bytes = object().to_be_signed().unwrap();
    let (classic, post_quantum) = signatures(&bytes);
    let pinned = bundle(SENDER, KeyPurpose::ApprovalSigning, BUNDLE);
    let verified = SignedRequest::verify(&bytes, &classic, &post_quantum, &pinned).unwrap();
    assert_eq!(verified.object.to_be_signed().unwrap(), bytes);
    assert_eq!(verified.hash, pact_crypto::signature::request_hash(&bytes));
    bindings::check_signed_request(verified);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn rejects_another_bundle_or_signature() {
    let bytes = object().to_be_signed().unwrap();
    let (classic, post_quantum) = signatures(&bytes);
    let pinned = bundle(SENDER, KeyPurpose::ApprovalSigning, BUNDLE);
    let invalid = Err(ErrorCategory::InvalidEvidence);
    let other = bundle(SENDER, KeyPurpose::ApprovalSigning, [0x98; 64]);
    assert_eq!(
        SignedRequest::verify(&bytes, &classic, &post_quantum, &other),
        invalid
    );
    let management = bundle(SENDER, KeyPurpose::DeviceManagementSigning, BUNDLE);
    assert_eq!(
        SignedRequest::verify(&bytes, &classic, &post_quantum, &management),
        invalid
    );
    let changed = with(9, head(5));
    assert!(SignedRequest::decode(&changed, LABEL).is_ok());
    assert_eq!(
        SignedRequest::verify(&changed, &classic, &post_quantum, &pinned),
        invalid
    );
    let (other_classic, other_post_quantum) = signatures(&changed);
    assert_eq!(
        SignedRequest::verify(&bytes, &other_classic, &post_quantum, &pinned),
        invalid
    );
    assert_eq!(
        SignedRequest::verify(&bytes, &classic, &other_post_quantum, &pinned),
        invalid
    );
    assert_eq!(
        SignedRequest::verify(&bytes, &post_quantum, &classic, &pinned),
        Err(ErrorCategory::MalformedInput)
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn rejects_another_sender_or_a_changed_body() {
    let bytes = object().to_be_signed().unwrap();
    let (classic, post_quantum) = signatures(&bytes);
    let invalid = Err(ErrorCategory::InvalidEvidence);
    let other_device = bundle([0x34; 32], KeyPurpose::ApprovalSigning, BUNDLE);
    assert_eq!(
        SignedRequest::verify(&bytes, &classic, &post_quantum, &other_device),
        invalid
    );
    let mut changed = object();
    changed.request.challenge = Challenge::from_bytes([0x23; 32]);
    let changed = changed.to_be_signed().unwrap();
    let pinned = bundle(SENDER, KeyPurpose::ApprovalSigning, BUNDLE);
    assert_eq!(
        SignedRequest::verify(&changed, &classic, &post_quantum, &pinned),
        invalid
    );
}

fn assert_malformed(cases: Vec<(&str, Vec<u8>)>) {
    for (name, bytes) in cases {
        assert_eq!(
            SignedRequest::decode(&bytes, LABEL),
            Err(ErrorCategory::MalformedInput),
            "{name}"
        );
    }
}

#[test]
fn rejects_a_malformed_header() {
    assert_malformed(vec![
        ("label", with(0, element(|w| w.text("Pact/SignedObject/2")))),
        (
            "label as bytes",
            with(0, element(|w| w.bytes(b"Pact/SignedObject/1"))),
        ),
        ("protocol version", with(1, element(|w| w.uint(2)))),
        ("nonminimal protocol version", with(1, vec![0x18, 0x01])),
        ("signature profile", with(2, element(|w| w.uint(2)))),
        ("message type", with(3, element(|w| w.uint(2)))),
        ("management key usage", with(4, element(|w| w.uint(1)))),
        ("possession key usage", with(4, element(|w| w.uint(3)))),
        ("biometric key usage", with(4, element(|w| w.uint(4)))),
        ("unknown key usage", with(4, element(|w| w.uint(5)))),
        (
            "short bundle hash",
            with(5, element(|w| w.bytes(&[0x99; 63]))),
        ),
        ("other sender", with(6, element(|w| w.bytes(&[0x34; 32])))),
        (
            "other recipient",
            with(7, element(|w| w.bytes(&[0x45; 32]))),
        ),
        (
            "other relationship",
            with(8, element(|w| w.bytes(&[0x67; 32]))),
        ),
    ]);
}

#[test]
fn rejects_a_malformed_trust_head_or_payload() {
    let body = hex(CONTACT_CHECK);
    let mut long_body = body.clone();
    long_body.push(0);
    let mut nested_body = vec![0x83, 0x00];
    nested_body.extend(&body);
    nested_body.push(0xf6);
    let three = element(|w| {
        w.array(3)?;
        w.uint(4)?;
        w.bytes(&[0xaa; 64])?;
        w.uint(0)
    });
    let short_hash = element(|w| {
        w.array(2)?;
        w.uint(4)?;
        w.bytes(&[0xaa; 63])
    });
    let tag = element(|w| {
        w.array(3)?;
        w.uint(1)?;
        w.bytes(&body)?;
        w.null()
    });
    let evidence = element(|w| {
        w.array(3)?;
        w.uint(0)?;
        w.bytes(&body)?;
        w.bytes(&[0xbb; 64])
    });
    assert_malformed(vec![
        ("trust head of three", with(9, three)),
        ("trust state version 0", with(9, head(0))),
        ("short trust state hash", with(9, short_hash)),
        ("payload tag", with(10, tag)),
        ("evidence binding", with(10, evidence)),
        ("body as a nested map", with(10, nested_body)),
        ("body with a trailing byte", with(10, payload(&long_body))),
    ]);
}

#[test]
fn rejects_a_wrong_structure_or_size() {
    let mut no_head = parts();
    no_head.remove(9);
    let mut extra = parts();
    extra.push(element(|w| w.uint(0)));
    let mut trailing = hex(VECTOR);
    trailing.push(0);
    let mut oversized = hex(VECTOR);
    oversized.resize(SignedRequest::MAX_LEN + 1, 0);
    let mut truncated = hex(VECTOR);
    truncated.pop();
    let mut nonminimal_array = vec![0x98, 0x0b];
    nonminimal_array.extend(&hex(VECTOR)[1..]);
    let mut indefinite = vec![0x9f];
    indefinite.extend(&hex(VECTOR)[1..]);
    indefinite.push(0xff);
    let mut nonminimal_hash = vec![0x59, 0x00, 0x40];
    nonminimal_hash.extend(BUNDLE);
    assert_malformed(vec![
        ("no trust head", assemble(&no_head)),
        ("twelve elements", assemble(&extra)),
        ("trailing byte", trailing),
        ("over the size limit", oversized),
        ("empty", Vec::new()),
        ("truncated", truncated),
        ("nonminimal array length", nonminimal_array),
        ("indefinite array", indefinite),
        ("nonminimal byte string length", with(5, nonminimal_hash)),
    ]);
}

#[test]
fn each_limit_fits_into_the_limit_around_it() {
    let mut w = Writer::default();
    w.map(3).unwrap();
    w.uint(0).unwrap();
    w.bytes(&vec![0; SignedRequest::MAX_LEN]).unwrap();
    w.uint(1).unwrap();
    w.bytes(&[0; 64]).unwrap();
    w.uint(2).unwrap();
    w.bytes(&vec![0; 4627]).unwrap();
    assert_eq!(w.finish().len(), SignedRequest::MAX_PAYLOAD_LEN);

    let mut largest = object();
    largest.sender_trust_head.version = TrustStateVersion::new(u64::MAX).unwrap();
    let body = largest.request.encode().unwrap().len();
    assert!((256..65_536).contains(&body));
    let header = largest.to_be_signed().unwrap().len() - body;
    assert_eq!(header, SignedRequest::MAX_LEN - SignedRequest::MAX_BODY_LEN);
    assert_eq!(ApprovalRequest::MAX_LEN, SignedRequest::MAX_BODY_LEN);
    assert_eq!(
        (SignedRequest::MAX_LEN, ApprovalRequest::MAX_LEN),
        (60_833, 60_558)
    );

    let over = with(10, payload(&vec![0; ApprovalRequest::MAX_LEN + 1]));
    assert!(over.len() <= SignedRequest::MAX_LEN);
    assert_malformed(vec![("body over its limit", over)]);
}

mod bindings;
mod vectors;

#[test]
fn accepts_the_first_trust_state_version() {
    let first = SignedRequest::decode(&with(9, head(1)), LABEL).unwrap();
    assert_eq!(first.sender_trust_head.version.get(), 1);
}

#[cfg(feature = "trial")]
#[test]
fn trial_and_release_signatures_never_verify_for_each_other() {
    let key = |purpose| bundle(SENDER, purpose, BUNDLE);
    let release = key(KeyPurpose::ApprovalSigning);
    let trial = PinnedSigningBundle::trial(
        release.device,
        release.hash,
        release.purpose,
        release.key.clone(),
    );
    let ours = object().trial_to_be_signed().unwrap();
    let theirs = object().to_be_signed().unwrap();
    assert_ne!(ours, theirs);
    for (bytes, good, bad) in [(&ours, &trial, &release), (&theirs, &release, &trial)] {
        let (classic, post_quantum) = signatures(bytes);
        assert!(SignedRequest::verify(bytes, &classic, &post_quantum, good).is_ok());
        assert_eq!(
            SignedRequest::verify(bytes, &classic, &post_quantum, bad).unwrap_err(),
            ErrorCategory::MalformedInput
        );
    }
}
