// SPDX-License-Identifier: MPL-2.0

//! The files of `protocol/vectors`. `tools/compatibility/vectors_test.go`
//! builds them from the schemas without this crate. These tests must give the
//! same bytes and the same outcomes.

use core::str::Split;
use std::collections::BTreeMap;

use ml_dsa::{MlDsa87, SigningKey};
use pact_codec::Writer;
use pact_crypto::vault::digest;
use pact_types::{ErrorCategory, KeyPurpose, MemberReference, PolicyVersion};

use super::bindings::{now, policy, routes};
use super::{BUNDLE, SENDER, biometric_bundle, bundle, hex, keys, object, signatures};
use crate::binding::ApprovalPolicy;
use crate::response::{ApprovalKey, ReplyPins};
use crate::{Decision, SignedRequest, VerifiedRequest};

const REQUESTS: &str = include_str!("../../../../../protocol/vectors/signed-request.txt");
const RESPONSES: &str = include_str!("../../../../../protocol/vectors/signed-response.txt");
const SIGNATURES: &str = include_str!("../../../../../protocol/vectors/signatures.txt");
const ITEMS: &str = include_str!("../../../../../protocol/vectors/items.txt");

type Written = Result<(), ErrorCategory>;

fn rows(text: &str) -> Vec<[&str; 3]> {
    text.lines()
        .filter(|line| !line.starts_with('#'))
        .map(|line| line.split('|').collect::<Vec<_>>().try_into().unwrap())
        .collect()
}

#[test]
fn the_request_decoder_gives_the_outcome_of_each_vector() {
    let rows = rows(REQUESTS);
    assert_eq!(rows.len(), 58);
    for [name, outcome, bytes] in rows {
        let bytes = hex(bytes);
        let decoded = SignedRequest::decode(&bytes, crate::signed::LABEL);
        match outcome {
            "ok" => assert_eq!(decoded.unwrap().to_be_signed().unwrap(), bytes, "{name}"),
            "malformed" => assert_eq!(decoded, Err(ErrorCategory::MalformedInput), "{name}"),
            "unsupported" => {
                assert_eq!(decoded, Err(ErrorCategory::UnsupportedCapability), "{name}");
            }
            _ => unreachable!("unknown outcome"),
        }
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_verifier_gives_the_outcome_of_each_signature_vector() {
    let mut values = BTreeMap::from([("", Vec::new())]);
    let mut cases = 0;
    let pinned = bundle(SENDER, KeyPurpose::ApprovalSigning, BUNDLE);
    for [name, outcome, data] in rows(SIGNATURES) {
        if outcome == "value" {
            values.insert(name, hex(data));
            continue;
        }
        cases += 1;
        let mut input: Split<'_, char> = data.split(',');
        let mut next = || values[input.next().unwrap()].as_slice();
        let result = SignedRequest::verify(next(), next(), next(), &pinned).map(|_| ());
        let expected = match outcome {
            "ok" => Ok(()),
            "invalid" => Err(ErrorCategory::InvalidEvidence),
            "malformed" => Err(ErrorCategory::MalformedInput),
            _ => unreachable!("unknown outcome"),
        };
        assert_eq!(result, expected, "{name}");
    }
    assert_eq!(cases, 13);
    let (classic, quantum) = signatures(&values["message"]);
    assert_eq!(values["classic"], classic);
    assert_eq!(values["quantum"], quantum);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_response_encoder_reproduces_the_vectors() {
    let (incoming, permitted, reply) = routes();
    let object = object();
    let hash = pact_crypto::signature::request_hash(&object.to_be_signed().unwrap());
    let policy = ApprovalPolicy {
        confirmation_required: false,
        ..policy()
    };
    let mut request = VerifiedRequest { object, hash }
        .bind(incoming.capsule, &incoming, &permitted, policy, now())
        .unwrap();
    let signer = bundle(
        *reply.sender.device.as_bytes(),
        KeyPurpose::ApprovalSigning,
        [7; 64],
    );
    let biometric = biometric_bundle(*reply.sender.device.as_bytes());
    let pins = ReplyPins {
        recipient: MemberReference::from_bytes([3; 32]),
        signer: &signer,
        biometric: Some(&biometric),
        head: request.get().sender_trust_head,
        policy: PolicyVersion::new(1),
        confirmation: None,
    };
    let answers = [
        (Decision::Approve, ApprovalKey::Ordinary),
        (Decision::Decline, ApprovalKey::Ordinary),
        (Decision::Approve, ApprovalKey::Biometric),
    ];
    let rows = rows(RESPONSES);
    assert_eq!(rows.len(), answers.len());
    for ([name, _, bytes], answer) in rows.into_iter().zip(answers) {
        let message = pins
            .prepare(&mut request, now(), &reply, answer, None)
            .unwrap();
        assert_eq!(message, hex(bytes), "{name}");
    }
}

/// Writes `[label, item]` and returns its bytes.
fn labelled(label: &str, item: impl FnOnce(&mut Writer) -> Written) -> Vec<u8> {
    let mut w = Writer::default();
    w.array(2).unwrap();
    w.text(label).unwrap();
    item(&mut w).unwrap();
    w.finish()
}

fn uints<const N: usize>(w: &mut Writer, values: [u64; N]) -> Written {
    values.into_iter().try_for_each(|value| w.uint(value))
}

fn composite(w: &mut Writer, classic: &[u8], quantum: &[u8], purpose: u64) -> Written {
    w.array(5)?;
    w.uint(1)?;
    w.bytes(classic)?;
    w.bytes(quantum)?;
    uints(w, [purpose, 1])
}

fn public_keys(
    classic: &p256::ecdsa::SigningKey,
    quantum: &SigningKey<MlDsa87>,
) -> (Vec<u8>, Vec<u8>) {
    (
        classic
            .verifying_key()
            .to_sec1_point(false)
            .as_bytes()
            .to_vec(),
        quantum.expanded_key().verifying_key().encode().to_vec(),
    )
}

/// The device ID, and the hashes of the device bundle and of its signing
/// bundles.
struct Bundles {
    items: [Vec<u8>; 4],
    id: [u8; 32],
    device: [u8; 64],
    management: [u8; 64],
    approval: [u8; 64],
    biometric: [u8; 64],
}

fn signing_bundle(device: &[u8; 64], keys: &(Vec<u8>, Vec<u8>), usage: u64) -> Vec<u8> {
    let mut w = Writer::default();
    w.array(4).unwrap();
    w.text("Pact/SigningBundle/1").unwrap();
    w.bytes(device).unwrap();
    w.uint(usage).unwrap();
    composite(&mut w, &keys.0, &keys.1, usage).unwrap();
    w.finish()
}

fn bundles() -> Bundles {
    let (classic, quantum) = keys();
    let first = public_keys(&classic, &quantum);
    let from_seeds = |classic: u8, quantum: u8| {
        public_keys(
            &p256::ecdsa::SigningKey::from_slice(&[classic; 32]).unwrap(),
            &SigningKey::<MlDsa87>::from_seed(&[quantum; 32].into()),
        )
    };
    let second = from_seeds(3, 4);
    let third = from_seeds(7, 8);
    let key_fields = |w: &mut Writer| -> Written {
        composite(w, &first.0, &first.1, 1)?;
        composite(w, &second.0, &second.1, 2)?;
        w.array(3)?;
        uints(w, [2, 1])?;
        w.bytes(&[5; 1216])?;
        w.null()
    };
    let mut derivation = Writer::default();
    derivation.array(5).unwrap();
    derivation.text("Pact/DeviceId/1").unwrap();
    key_fields(&mut derivation).unwrap();
    let id = *digest(&derivation.finish()).first_chunk().unwrap();
    let core = labelled("Pact/DeviceKeyBundle/1", |w| {
        w.array(9)?;
        w.uint(1)?;
        w.bytes(&id)?;
        w.uint(7)?;
        key_fields(w)?;
        w.array(2)?;
        uints(w, [1, 2])?;
        w.uint(1)
    });
    let device = digest(&core);
    let management = signing_bundle(&device, &first, 1);
    let approval = signing_bundle(&device, &second, 2);
    let biometric = signing_bundle(&device, &third, 4);
    Bundles {
        id,
        device,
        management: digest(&management),
        approval: digest(&approval),
        biometric: digest(&biometric),
        items: [core, management, approval, biometric],
    }
}

/// The state of the admitting device, and of the new device after its admission.
fn admission_state(added: Option<&Bundles>) -> Vec<u8> {
    labelled("Pact/TrustState/1", |w| {
        w.array(4)?;
        w.uint(if added.is_some() { 2 } else { 1 })?;
        w.bytes(&digest(&identity_policy()))?;
        w.bytes(&[0; 32])?;
        w.array(if added.is_some() { 2 } else { 1 })?;
        w.array(4)?;
        w.bytes(&[0x34; 32])?;
        w.bytes(&[0x35; 64])?;
        uints(w, [1, 1])?;
        if let Some(bundles) = added {
            w.array(4)?;
            w.bytes(&bundles.id)?;
            w.bytes(&bundles.device)?;
            uints(w, [0, 1])?;
        }
        Ok(())
    })
}

/// A signed payload with placeholder signatures.
fn payload(message: &[u8]) -> Result<Vec<u8>, ErrorCategory> {
    let mut w = Writer::default();
    w.map(3)?;
    w.uint(0)?;
    w.bytes(message)?;
    w.uint(1)?;
    w.bytes(&[0x61; 64])?;
    w.uint(2)?;
    w.bytes(&[0x62; 4627])?;
    Ok(w.finish())
}

fn admission_messages(
    bundles: &Bundles,
    transcript: &[u8],
    head: (u64, [u8; 64]),
) -> Result<[Vec<u8>; 3], ErrorCategory> {
    let message = |kind, sender, signer, body: Writer| {
        let object = Object {
            kind,
            signer,
            sender,
            recipient: [0x26; 32],
            relationship: [0; 32],
            head,
        };
        signed_object(&object, |w| {
            w.array(3)?;
            w.uint(0)?;
            w.bytes(&body.finish())?;
            w.null()
        })
    };
    let mut challenge = Writer::default();
    challenge.array(2)?;
    challenge.bytes(transcript)?;
    challenge.bytes(&[0x42; 32])?;
    let mut possession = Writer::default();
    possession.array(3)?;
    possession.bytes(&[0x41; 32])?;
    possession.bytes(&digest(transcript))?;
    possession.bytes(&bundles.device)?;
    let mut acknowledgment = Writer::default();
    acknowledgment.array(6)?;
    acknowledgment.bytes(&[0x41; 32])?;
    acknowledgment.bytes(&digest(transcript))?;
    acknowledgment.bytes(&[0x35; 64])?;
    acknowledgment.bytes(&bundles.device)?;
    acknowledgment.uint(2)?;
    acknowledgment.bytes(&[0x42; 32])?;
    Ok([
        message([13, 1], [0x34; 32], &[0x37; 64], challenge),
        message([14, 3], bundles.id, &bundles.approval, possession),
        message([12, 1], bundles.id, &bundles.management, acknowledgment),
    ])
}

fn admission_transcript(bundles: &Bundles, before: &[u8; 64]) -> Result<Vec<u8>, ErrorCategory> {
    let mut w = Writer::default();
    w.array(8)?;
    w.text("Pact/Admission/1")?;
    w.bytes(&[0x41; 32])?;
    w.bytes(&[0x26; 32])?;
    w.bytes(&[0x35; 64])?;
    w.bytes(&bundles.device)?;
    w.bytes(before)?;
    w.array(2)?;
    uints(&mut w, [0, 1])?;
    w.text("Anna's tablet")?;
    Ok(w.finish())
}

fn admission_items(bundles: &Bundles) -> Result<Vec<Vec<u8>>, ErrorCategory> {
    let before = admission_state(None);
    let head = (1, digest(&before));
    let transcript = admission_transcript(bundles, &head.1)?;
    let [challenge, possession, acknowledgment] = admission_messages(bundles, &transcript, head)?;
    let prefix = labelled("Pact/DeviceKeyBundle/1", |_| Ok(())).len();
    let mut w = Writer::default();
    w.array(4)?;
    w.bytes(&bundles.items[0][prefix..])?;
    w.bytes(&transcript)?;
    w.bytes(&payload(&possession)?)?;
    w.bytes(&payload(&acknowledgment)?)?;
    let evidence = w.finish();
    let event = labelled("Pact/TrustEvent/1", |w| {
        w.array(2)?;
        w.array(8)?;
        uints(w, [2, 0])?;
        w.bytes(&head.1)?;
        w.uint(2)?;
        w.bytes(&[0x43; 32])?;
        w.bytes(&bundles.device)?;
        w.array(2)?;
        uints(w, [0, 1])?;
        w.bytes(&digest(&identity_policy()))?;
        w.bytes(&digest(&evidence))
    });
    let vote = endorsement([0x34; 32], &[0x37; 64], head, &event);
    Ok(vec![
        before,
        transcript,
        challenge,
        possession,
        acknowledgment,
        evidence,
        event,
        vote,
        admission_state(Some(bundles)),
    ])
}

/// The fields of a signed object that differ between the item vectors.
struct Object<'a> {
    kind: [u64; 2],
    signer: &'a [u8; 64],
    sender: [u8; 32],
    recipient: [u8; 32],
    relationship: [u8; 32],
    head: (u64, [u8; 64]),
}

fn signed_object(o: &Object<'_>, payload: impl FnOnce(&mut Writer) -> Written) -> Vec<u8> {
    let mut w = Writer::default();
    w.array(11).unwrap();
    w.text("Pact/SignedObject/1").unwrap();
    uints(&mut w, [1, 1, o.kind[0], o.kind[1]]).unwrap();
    w.bytes(o.signer).unwrap();
    w.bytes(&o.sender).unwrap();
    w.bytes(&o.recipient).unwrap();
    w.bytes(&o.relationship).unwrap();
    w.array(2).unwrap();
    w.uint(o.head.0).unwrap();
    w.bytes(&o.head.1).unwrap();
    payload(&mut w).unwrap();
    w.finish()
}

fn identity_policy() -> Vec<u8> {
    labelled("Pact/TrustPolicy/1", |w| {
        w.array(2)?;
        uints(w, [1, 1])
    })
}

fn initial_state(bundles: &Bundles) -> Vec<u8> {
    labelled("Pact/TrustState/1", |w| {
        w.array(4)?;
        w.uint(1)?;
        w.bytes(&digest(&identity_policy()))?;
        w.bytes(&[0; 32])?;
        w.array(1)?;
        w.array(4)?;
        w.bytes(&bundles.id)?;
        w.bytes(&bundles.device)?;
        uints(w, [1, 1])
    })
}

fn trust_items(bundles: &Bundles) -> Vec<Vec<u8>> {
    let policy = identity_policy();
    let policy_hash = digest(&policy);
    let state = |version, approval| {
        labelled("Pact/TrustState/1", |w| {
            w.array(4)?;
            w.uint(version)?;
            w.bytes(&policy_hash)?;
            w.bytes(&[0; 32])?;
            w.array(2)?;
            w.array(4)?;
            w.bytes(&[0x34; 32])?;
            w.bytes(&[0x35; 64])?;
            uints(w, [0, approval])?;
            w.array(4)?;
            w.bytes(&bundles.id)?;
            w.bytes(&bundles.device)?;
            uints(w, [1, 1])
        })
    };
    let before = state(2, 1);
    let head = digest(&before);
    let event = labelled("Pact/TrustEvent/1", |w| {
        w.array(2)?;
        w.array(8)?;
        uints(w, [3, 0])?;
        w.bytes(&head)?;
        w.uint(3)?;
        w.bytes(&[0x36; 32])?;
        w.bytes(&[0x35; 64])?;
        w.array(2)?;
        uints(w, [0, 0])?;
        w.bytes(&policy_hash)?;
        w.null()
    });
    let vote = endorsement(bundles.id, &bundles.management, (2, head), &event);
    vec![
        policy,
        relationship_policy(),
        responder_set(&bundles.device),
        before,
        state(3, 0),
        event,
        vote,
    ]
}

fn endorsement(
    sender: [u8; 32],
    signer: &[u8; 64],
    head: (u64, [u8; 64]),
    event: &[u8],
) -> Vec<u8> {
    let object = Object {
        kind: [4, 1],
        signer,
        sender,
        recipient: [0; 32],
        relationship: [0; 32],
        head,
    };
    signed_object(&object, |w| {
        w.array(2)?;
        w.uint(1)?;
        w.bytes(&digest(event))
    })
}

fn responder_set(device: &[u8; 64]) -> Vec<u8> {
    labelled("Pact/ResponderSet/1", |w| {
        w.array(1)?;
        w.bytes(device)
    })
}

fn relationship_policy() -> Vec<u8> {
    labelled("Pact/RelationshipPolicy/1", |w| {
        w.array(4)?;
        w.uint(1)?;
        for _ in 0..2 {
            w.array(2)?;
            uints(w, [1, 2])?;
        }
        w.uint(0)
    })
}

fn offer(fields: [u8; 3], bundle: &[u8; 64], name: &str, biometric: Option<&[u8; 64]>) -> Vec<u8> {
    let mut w = Writer::default();
    w.array(8).unwrap();
    w.text("Pact/PairingOffer/1").unwrap();
    w.bytes(&[0x21; 32]).unwrap();
    for field in fields {
        w.bytes(&[field; 32]).unwrap();
    }
    w.bytes(bundle).unwrap();
    w.text(name).unwrap();
    match biometric {
        Some(hash) => w.bytes(hash),
        None => w.null(),
    }
    .unwrap();
    w.finish()
}

fn transcript(bundles: &Bundles) -> Result<Vec<u8>, ErrorCategory> {
    let mut w = Writer::default();
    w.array(17)?;
    w.text("Pact/Pairing/1")?;
    for field in [0x21, 0x23, 0x24] {
        w.bytes(&[field; 32])?;
    }
    w.bytes(&bundles.device)?;
    w.bytes(&[0x25; 64])?;
    w.bytes(&[0x26; 32])?;
    w.bytes(&[0x27; 32])?;
    w.text("Anna's iPhone")?;
    w.text("Boris Pixel")?;
    for field in [0x66, 0x28, 0x29] {
        w.bytes(&[field; 32])?;
    }
    w.array(2)?;
    uints(&mut w, [1, 2])?;
    w.bytes(&digest(&relationship_policy()))?;
    w.bytes(&bundles.biometric)?;
    w.null()?;
    Ok(w.finish())
}

fn self_revocation_items(bundles: &Bundles) -> [Vec<u8>; 3] {
    let state = initial_state(bundles);
    let revocation = labelled("Pact/SelfRevocation/1", |w| {
        w.array(1)?;
        w.bytes(&bundles.device)
    });
    let head = (1, digest(&state));
    let vote = endorsement(bundles.id, &bundles.management, head, &revocation);
    [state, revocation, vote]
}

fn possession(transcript: &[u8; 64], device: &[u8; 64]) -> Result<Writer, ErrorCategory> {
    let mut w = Writer::default();
    w.array(3)?;
    w.bytes(&[0x21; 32])?;
    w.bytes(transcript)?;
    w.bytes(device)?;
    Ok(w)
}

fn pairing_items(bundles: &Bundles) -> Result<Vec<Vec<u8>>, ErrorCategory> {
    let state = initial_state(bundles);
    let head = (1, digest(&state));
    let transcript = transcript(bundles)?;
    let hash = digest(&transcript);
    let message = |kind, signer, body: Writer| {
        let object = Object {
            kind,
            signer,
            sender: bundles.id,
            recipient: [0x27; 32],
            relationship: [0x66; 32],
            head,
        };
        signed_object(&object, |w| {
            w.array(3)?;
            w.uint(0)?;
            w.bytes(&body.finish())?;
            w.null()
        })
    };
    let biometric = Some(&bundles.biometric);
    let mut confirmation = Writer::default();
    confirmation.array(4)?;
    confirmation.bytes(&transcript)?;
    confirmation.bytes(&relationship_policy())?;
    confirmation.uint(1)?;
    confirmation.bytes(&[0x2a; 32])?;
    let possession = possession(&hash, &bundles.device)?;
    let mut acknowledgment = Writer::default();
    acknowledgment.array(6)?;
    acknowledgment.bytes(&[0x21; 32])?;
    acknowledgment.bytes(&hash)?;
    acknowledgment.bytes(&bundles.device)?;
    acknowledgment.bytes(&[0x25; 64])?;
    acknowledgment.uint(1)?;
    acknowledgment.bytes(&[0x2b; 32])?;
    Ok(vec![
        offer(
            [0x23, 0x26, 0x28],
            &bundles.device,
            "Anna's iPhone",
            biometric,
        ),
        offer([0x24, 0x27, 0x29], &[0x25; 64], "Boris Pixel", None),
        transcript,
        message([13, 1], &bundles.management, confirmation),
        message([14, 3], &bundles.approval, possession),
        message([12, 1], &bundles.management, acknowledgment),
    ])
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_codec_reproduces_the_bundle_pairing_and_trust_items() {
    let bundles = bundles();
    let mut info = Writer::default();
    info.array(4).unwrap();
    info.text("Pact/HPKE/1").unwrap();
    info.uint(2).unwrap();
    info.bytes(&bundles.device).unwrap();
    info.uint(1).unwrap();
    let mut items = bundles.items.to_vec();
    items.push(info.finish());
    items.extend(trust_items(&bundles));
    items.extend(self_revocation_items(&bundles));
    items.extend(pairing_items(&bundles).unwrap());
    items.extend(admission_items(&bundles).unwrap());
    let rows = rows(ITEMS);
    assert_eq!(rows.len(), items.len());
    for ([name, hash, bytes], item) in rows.into_iter().zip(items) {
        assert_eq!(item, hex(bytes), "{name}");
        assert_eq!(digest(&item).as_slice(), hex(hash), "{name}");
    }
}
