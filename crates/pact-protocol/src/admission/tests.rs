// SPDX-License-Identifier: MPL-2.0

//! The trust events, the self-revocation and the admission of `protocol/vectors/trust-events.txt` through the release codecs and checks, and the refusals that need a new signature.

use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::signature::Signer as _;
use pact_codec::{Reader, Writer};
use pact_crypto::{secret::SecretBytes, vault::digest};
use pact_trust::{
    ApprovalPermission, DeviceEntry, DeviceKeyBundle, Domain, Envelope, Identity, IdentityPolicy,
    Outcome, SelfRevocation, Signed, TrustEvent, TrustState, WaitingRevocations, endorsement_input,
    revocation_hash, self_revocation_input,
};
use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, MemberReference, RelationshipId, RoutingReference,
    TrustStateVersion,
};

use super::*;
use crate::{pairing::KnownDevice, request::tests::hex, response::Payload};

const VECTORS: &str = include_str!("../../../../protocol/vectors/trust-events.txt");
const ITEMS: &str = include_str!("../../../../protocol/vectors/items.txt");
const DOMAIN: Domain = Domain::PRODUCTION;
/// The seeds of the management keys of the vector devices. The approval keys have the seed plus 2.
pub(crate) const A: u8 = 11;
pub(crate) const NEW: u8 = 41;

fn rows() -> impl Iterator<Item = (&'static str, &'static str, Vec<u8>)> {
    VECTORS
        .lines()
        .filter(|line| !line.starts_with('#'))
        .map(|line| {
            let mut fields = line.split('|');
            let [name, outcome, item] = [(); 3].map(|()| fields.next().unwrap());
            (name, outcome, hex(item))
        })
}

/// The bytes of one row of a vector file. It decodes only that row.
fn row(file: &str, name: &str) -> Vec<u8> {
    let fields = file
        .lines()
        .find_map(|line| line.strip_prefix(name)?.strip_prefix('|'))
        .unwrap();
    hex(fields.split('|').nth(1).unwrap())
}

pub(crate) fn item(name: &str) -> Vec<u8> {
    row(VECTORS, name)
}

pub(crate) fn core(name: &str) -> DeviceKeyBundle {
    DeviceKeyBundle::decode(&item(name)).unwrap()
}

pub(crate) fn hash_of(name: &str) -> KeyBundleHash {
    core(name).hash(DOMAIN).unwrap()
}

pub(crate) fn policy() -> IdentityPolicy {
    IdentityPolicy::decode(DOMAIN, &item("policy")).unwrap()
}

pub(crate) fn member() -> MemberReference {
    MemberReference::from_bytes(item("member").try_into().unwrap())
}

pub(crate) fn state(name: &str) -> TrustState {
    TrustState::decode(DOMAIN, &item(name)).unwrap()
}

fn identity_with(state_name: &str, policy_name: &str, cores: &[&str]) -> Identity {
    Identity::new(
        DOMAIN,
        member(),
        IdentityPolicy::decode(DOMAIN, &item(policy_name)).unwrap(),
        state(state_name),
        cores.iter().map(|name| core(name)).collect(),
        &mut WaitingRevocations::default(),
    )
    .unwrap()
}

fn identity() -> Identity {
    identity_with("state", "policy", &["core A", "core B", "core C"])
}

fn apply(identity: &mut Identity, envelope: &[u8]) -> Result<Outcome, ErrorCategory> {
    accept_event(identity, &[], &mut WaitingRevocations::default(), envelope)
}

fn self_revocation(name: &str) -> SelfRevocation {
    SelfRevocation::decode(DOMAIN, &item(name)).unwrap()
}

fn payload(signed: &Signed) -> Payload<'_> {
    Payload {
        message: &signed.message,
        classic: &signed.classic,
        quantum: &signed.quantum,
        evidence: None,
    }
}

pub(crate) fn sign(seed: u8, message: &[u8]) -> Signed {
    let classic = p256::ecdsa::SigningKey::from_slice(&[seed; 32]).unwrap();
    let classic: p256::ecdsa::Signature = classic.sign(message);
    let quantum = Box::new(SigningKey::<MlDsa87>::from_seed(
        &[seed.checked_add(1).unwrap(); 32].into(),
    ));
    let quantum = quantum
        .expanded_key()
        .sign_deterministic(message, &[])
        .unwrap();
    Signed {
        message: message.to_vec(),
        classic: classic.normalize_s().to_bytes().to_vec(),
        quantum: quantum.encode().to_vec(),
    }
}

/// The four items of the evidence of the vector admission.
fn evidence_items() -> [Vec<u8>; 4] {
    let envelope = Envelope::decode(&item("admission")).unwrap();
    let evidence = envelope.evidence.unwrap();
    let mut r = Reader::new(&evidence);
    r.array(4).unwrap();
    [(); 4].map(|()| r.bytes(evidence.len()).unwrap().to_vec())
}

fn evidence_of(items: &[Vec<u8>]) -> Vec<u8> {
    let mut w = Writer::default();
    w.array(u64::try_from(items.len()).unwrap()).unwrap();
    for part in items {
        w.bytes(part).unwrap();
    }
    w.finish()
}

/// The vector admission event over other evidence, endorsed by device A.
fn endorsed(evidence: Vec<u8>) -> Vec<u8> {
    let mut envelope = Envelope::decode(&item("admission")).unwrap();
    envelope.event.evidence = Some(digest(&evidence));
    let preceding = state("state");
    let message = endorsement_input(
        DOMAIN,
        &core("core A"),
        (preceding.version, preceding.hash(DOMAIN).unwrap()),
        &envelope.event.hash(DOMAIN).unwrap(),
    )
    .unwrap();
    envelope.endorsements = vec![sign(A, &message)];
    envelope.evidence = Some(evidence);
    envelope.encode().unwrap()
}

fn selection() -> Selection {
    Selection {
        id: [0x81; 32],
        management: false,
        approval: ApprovalPermission::All,
    }
}

fn start(identity: &Identity, own: &str) -> Result<Admission, ErrorCategory> {
    let request = Request::decode(&item("admission request")).unwrap();
    Admission::start(
        identity,
        hash_of(own),
        &request,
        &item("core of the new device"),
        selection(),
        &[],
    )
}

fn first_state() -> TrustState {
    let new = core("core of the new device");
    TrustState {
        version: TrustStateVersion::new(1).unwrap(),
        policy: policy().hash(DOMAIN).unwrap(),
        devices: vec![DeviceEntry {
            device: new.device,
            bundle: new.hash(DOMAIN).unwrap(),
            management: true,
            approval: ApprovalPermission::All,
        }],
    }
}

/// The new device of the vectors as a paired device of another person.
fn another_person() -> KnownDevice {
    let new = core("core of the new device");
    KnownDevice {
        member: MemberReference::from_bytes([9; 32]),
        device: new.device,
        bundle_hash: new.hash(DOMAIN).unwrap(),
        bundle: new,
        biometric: None,
        relationship: RelationshipId::from_bytes([9; 32]),
        routes: [RoutingReference::from_bytes([9; 32]); 2],
        state: state("state").hash(DOMAIN).unwrap(),
        active: true,
    }
}

mod events;
mod sequence;
mod vectors;
