// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use std::sync::OnceLock;

use ml_dsa::{MlDsa87, SigningKey};
use p256::ecdsa::signature::Signer;
use pact_crypto::secret::SecretBytes;
use pact_crypto::signature::MlDsa87PublicKey;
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
mod remote;
mod vectors;

const DOMAIN: Domain = Domain::PRODUCTION;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;
const MALFORMED: ErrorCategory = ErrorCategory::MalformedInput;

/// The public keys of each seed. Miri needs a long time for each P-256 key, so
/// the tests of one process share them.
static PUBLIC_KEYS: [OnceLock<SigningKeys>; 256] = [const { OnceLock::new() }; 256];

/// The seed of the two signing keys of one purpose.
struct Keys(u8);

impl Keys {
    fn classic(&self) -> p256::ecdsa::SigningKey {
        p256::ecdsa::SigningKey::from_slice(&[self.0; 32]).unwrap()
    }

    /// The expanded key is large, so a test does not keep it on its stack.
    fn quantum(&self) -> Box<SigningKey<MlDsa87>> {
        Box::new(SigningKey::<MlDsa87>::from_seed(&[self.0; 32].into()))
    }

    fn public(&self) -> SigningKeys {
        PUBLIC_KEYS[usize::from(self.0)]
            .get_or_init(|| self.new_public())
            .clone()
    }

    /// Miri makes ML-DSA-87 keys too slowly, so it gets a fixed value that
    /// verifies no signature. The tests that need a signature do not run there.
    fn new_public(&self) -> SigningKeys {
        let quantum = if cfg!(miri) {
            vec![self.0; MlDsa87PublicKey::LEN]
        } else {
            let keys = self.quantum();
            keys.expanded_key().verifying_key().encode().to_vec()
        };
        let classic = self.classic();
        let classic = classic.verifying_key().to_sec1_point(false);
        SigningKeys::new(classic.as_bytes(), &quantum, 1).unwrap()
    }
}

/// A device with test keys. All its values come from `seed`.
struct Device {
    management: Keys,
    approval: Keys,
    party: Party,
}

pub(crate) fn bundle(seed: u8) -> DeviceKeyBundle {
    let mut bundle = DeviceKeyBundle {
        device: DeviceId::from_bytes([seed; 32]),
        epoch: DeviceEpoch::new(1),
        management: Keys(seed).public(),
        approval: Keys(seed.wrapping_add(1)).public(),
        encryption_version: 1,
        encryption: vec![seed; DeviceKeyBundle::ENCRYPTION_KEY_LEN],
        confirmation: None,
        policy: PolicyVersion::new(1),
    };
    bundle.device = bundle.derived_device(DOMAIN).unwrap().unwrap();
    bundle
}

fn offer(seed: u8, bundle: &DeviceKeyBundle) -> Offer {
    Offer {
        pairing: PairingId::from_bytes([0x21; 32]),
        nonce: [seed.wrapping_add(2); 32],
        member: MemberReference::from_bytes([seed.wrapping_add(3); 32]),
        route: RoutingReference::from_bytes([seed.wrapping_add(4); 32]),
        bundle: bundle.hash(DOMAIN).unwrap(),
        name: CriticalText::new(format!("Phone {seed}")).unwrap(),
        biometric: None,
    }
}

pub(crate) const POLICY: IdentityPolicy = IdentityPolicy {
    self_revocation: true,
};

pub(crate) fn entry(bundle: &DeviceKeyBundle) -> DeviceEntry {
    DeviceEntry {
        device: bundle.device,
        bundle: bundle.hash(DOMAIN).unwrap(),
        management: true,
        approval: ApprovalPermission::All,
    }
}

/// A state with the devices in the order of their device IDs, which come from
/// the keys.
pub(crate) fn state(mut devices: Vec<DeviceEntry>) -> TrustState {
    devices.sort_by_key(|entry| *entry.device.as_bytes());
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
        None,
        state(vec![entry(&bundle)]),
        POLICY,
    )
    .unwrap();
    Device {
        management: Keys(seed),
        approval: Keys(seed.wrapping_add(1)),
        party,
    }
}

/// The party of `device` with the biometric keys of `seed`.
fn with_biometric(party: &Party, seed: u8) -> Party {
    let keys = Keys(seed).public();
    let mut offer = party.offer().clone();
    offer.biometric = Some(party.bundle().biometric_hash(DOMAIN, &keys).unwrap());
    let bundle = party.bundle().clone();
    let state = party.state().clone();
    Party::new(DOMAIN, offer, bundle, Some(keys), state, POLICY).unwrap()
}

pub(crate) const ANNA: u8 = 0x10;
pub(crate) const BORIS: u8 = 0x40;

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
    fn new(message: &[u8], keys: &Keys) -> Self {
        let signature: p256::ecdsa::Signature = keys.classic().sign(message);
        Self {
            message: message.to_vec(),
            classic: signature.normalize_s().to_bytes().to_vec(),
            quantum: keys
                .quantum()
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
