// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::signature::Signer;
use pact_crypto::secret::SecretBytes;
use pact_trust::{
    ApprovalPermission, DeviceEntry, DeviceKeyBundle, Domain, IdentityPolicy, RelationshipPolicy,
    SigningKeys, TrustState,
};
use pact_types::{
    DeviceEpoch, DeviceId, ErrorCategory, KeyBundleHash, MemberReference, PairingId, PolicyVersion,
    RelationshipId, RoutingReference, TrustStateVersion,
};

use super::*;
use crate::CriticalText;
use crate::response::Payload;

mod contacts;
mod messages;
mod offers;
mod vectors;

const DOMAIN: Domain = Domain::PRODUCTION;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;
const MALFORMED: ErrorCategory = ErrorCategory::MalformedInput;

/// The expanded keys are large, so a test does not keep them on its stack.
type KeyPair = Box<(p256::ecdsa::SigningKey, SigningKey<MlDsa87>)>;

/// A device with test keys. All its values come from `seed`.
struct Device {
    management: KeyPair,
    approval: KeyPair,
    party: Party,
}

fn key_pair(seed: u8) -> KeyPair {
    Box::new((
        p256::ecdsa::SigningKey::from_slice(&[seed; 32]).unwrap(),
        SigningKey::<MlDsa87>::from_seed(&[seed; 32].into()),
    ))
}

fn public(keys: &KeyPair) -> SigningKeys {
    SigningKeys::new(
        keys.0.verifying_key().to_sec1_point(false).as_bytes(),
        &keys.1.expanded_key().verifying_key().encode(),
        1,
    )
    .unwrap()
}

fn bundle(seed: u8) -> DeviceKeyBundle {
    DeviceKeyBundle {
        device: DeviceId::from_bytes([seed; 32]),
        epoch: DeviceEpoch::new(1),
        management: public(&key_pair(seed)),
        approval: public(&key_pair(seed.wrapping_add(1))),
        encryption_version: 1,
        encryption: vec![seed; DeviceKeyBundle::ENCRYPTION_KEY_LEN],
        confirmation: None,
        policy: PolicyVersion::new(1),
    }
}

fn offer(seed: u8, bundle: &DeviceKeyBundle) -> Offer {
    Offer {
        pairing: PairingId::from_bytes([0x21; 32]),
        nonce: [seed.wrapping_add(2); 32],
        member: MemberReference::from_bytes([seed.wrapping_add(3); 32]),
        route: RoutingReference::from_bytes([seed.wrapping_add(4); 32]),
        bundle: bundle.hash(DOMAIN).unwrap(),
        name: CriticalText::new(format!("Phone {seed}")).unwrap(),
    }
}

const POLICY: IdentityPolicy = IdentityPolicy {
    self_revocation: true,
};

fn entry(bundle: &DeviceKeyBundle) -> DeviceEntry {
    DeviceEntry {
        device: bundle.device,
        bundle: bundle.hash(DOMAIN).unwrap(),
        management: true,
        approval: ApprovalPermission::All,
    }
}

fn state(devices: Vec<DeviceEntry>) -> TrustState {
    TrustState {
        version: TrustStateVersion::new(1).unwrap(),
        policy: POLICY.hash(DOMAIN).unwrap(),
        devices,
    }
}

fn device(seed: u8) -> Device {
    let bundle = bundle(seed);
    let party = Party::new(
        DOMAIN,
        offer(seed, &bundle),
        bundle.clone(),
        state(vec![entry(&bundle)]),
        POLICY,
    )
    .unwrap();
    Device {
        management: key_pair(seed),
        approval: key_pair(seed.wrapping_add(1)),
        party,
    }
}

const ANNA: u8 = 0x10;
const BORIS: u8 = 0x40;

fn relationship() -> RelationshipId {
    RelationshipId::from_bytes([0x66; 32])
}

fn policy() -> RelationshipPolicy {
    RelationshipPolicy::new(PolicyVersion::new(1), &[1, 2, 3], &[1, 2], false).unwrap()
}

fn challenge(value: u8) -> SecretBytes {
    SecretBytes::from_vec(vec![value; 32]).unwrap()
}

/// A message with both signatures.
struct Signed {
    message: Vec<u8>,
    classic: Vec<u8>,
    quantum: Vec<u8>,
}

impl Signed {
    fn new(message: &[u8], keys: &KeyPair) -> Self {
        let signature: p256::ecdsa::Signature = keys.0.sign(message);
        Self {
            message: message.to_vec(),
            classic: signature.normalize_s().to_bytes().to_vec(),
            quantum: keys
                .1
                .expanded_key()
                .sign_deterministic(message, &[])
                .unwrap()
                .encode()
                .to_vec(),
        }
    }

    fn payload(&self) -> Payload<'_> {
        Payload {
            message: &self.message,
            classic: &self.classic,
            quantum: &self.quantum,
            evidence: None,
        }
    }
}
