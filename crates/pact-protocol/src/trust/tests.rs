// SPDX-License-Identifier: MPL-2.0

//! The trust store over a real encrypted vault. The items come from `protocol/vectors/trust-events.txt`. A memory store stands in for the hardware keys.

use std::{
    collections::BTreeMap,
    path::PathBuf,
    sync::{
        Arc, Mutex,
        atomic::{AtomicUsize, Ordering},
    },
};

use pact_codec::Writer;
use pact_crypto::{
    provider::{PlatformSecureStorage, ProviderResult},
    secret::SecretBytes,
    secure_storage::{AccessPolicy, CheckedStorage, ProtectionLevel, SecretItem},
    vault::{SystemEntropy, recipient_public},
};
use pact_trust::{DeviceKeyBundle, IdentityPolicy, TrustState};
use pact_types::{
    CapsuleBinding, DeviceEpoch, DeviceId, Direction, MemberReference, PairingId, RequestId, Route,
    RoutingReference,
};
use pact_vault::{
    BootTime, Side,
    journal::{Outcome, Pending, Phase},
};

use super::*;
use crate::{
    CriticalText,
    admission::tests::{core, hash_of, item, member, policy, state},
    pairing::{
        Offer,
        tests::{ANNA, BORIS, POLICY, bundle, entry, state as first_state},
    },
};

mod events;
mod requests;
mod revocations;
mod space;

const NOW: u64 = 1000;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;
const MALFORMED: ErrorCategory = ErrorCategory::MalformedInput;
const STALE: ErrorCategory = ErrorCategory::StaleState;
const STORAGE: ErrorCategory = ErrorCategory::StorageFailure;

/// Counts down the platform calls and fails the one that reaches zero.
#[derive(Default)]
struct Fault(AtomicUsize);

impl Fault {
    fn step(&self) -> ProviderResult<()> {
        let before = self
            .0
            .try_update(Ordering::SeqCst, Ordering::SeqCst, |left| {
                left.checked_sub(1)
            });
        if before == Ok(1) {
            return Err(ErrorCategory::StorageFailure);
        }
        Ok(())
    }
}

#[derive(Default)]
struct Keystore {
    items: Mutex<BTreeMap<String, Vec<u8>>>,
    fault: Fault,
}

impl PlatformSecureStorage for Keystore {
    fn contains(&self, item: SecretItem) -> ProviderResult<bool> {
        let items = self.items.lock().unwrap();
        Ok(items.contains_key(&format!("{item:?}")))
    }
    fn protect(
        &self,
        item: SecretItem,
        _: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        self.fault.step()?;
        let mut items = self.items.lock().unwrap();
        let old = items.insert(format!("{item:?}"), secret.expose_secret().to_vec());
        assert!(old.is_none());
        Ok(ProtectionLevel::TrustedEnvironment)
    }
    fn open(&self, item: SecretItem, _: AccessPolicy) -> ProviderResult<Option<SecretBytes>> {
        self.fault.step()?;
        let items = self.items.lock().unwrap();
        items
            .get(&format!("{item:?}"))
            .map(|bytes| SecretBytes::from_vec(bytes.clone()))
            .transpose()
    }
    fn delete(&self, item: SecretItem) -> ProviderResult<()> {
        self.fault.step()?;
        self.items.lock().unwrap().remove(&format!("{item:?}"));
        Ok(())
    }
}

/// One phone. Its directory and its key store stay after a restart.
struct Phone {
    directory: PathBuf,
    keys: Arc<Keystore>,
    vault: Vault,
}

impl Drop for Phone {
    fn drop(&mut self) {
        let _removed = std::fs::remove_dir_all(&self.directory);
    }
}

fn open(directory: &std::path::Path, keys: &Arc<Keystore>) -> Vault {
    let files = Arc::clone(keys);
    let storage: Arc<dyn PlatformSecureStorage> = keys.clone();
    Vault::new(
        Box::new(|| Ok(NOW)),
        Box::new(|| {
            Ok(Some(BootTime {
                boot: [1; 32],
                millis: 1,
            }))
        }),
        directory.to_owned(),
        CheckedStorage::new(storage),
        Box::new(move || files.fault.step()),
    )
    .unwrap()
}

impl Phone {
    fn empty() -> Self {
        let id = u64::from_be_bytes(SystemEntropy::public_bytes().unwrap());
        let directory = std::env::temp_dir().join(format!("pact-trust-store-{id:x}"));
        std::fs::create_dir(&directory).unwrap();
        let keys = Arc::default();
        let vault = open(&directory, &keys);
        vault.create().unwrap();
        Self {
            directory,
            keys,
            vault,
        }
    }

    /// The phone of Anna, paired with the three devices of the vectors.
    fn paired() -> Self {
        let phone = Self::empty();
        store_own(&phone.vault, own(), NOW).unwrap();
        for device in [A, B, C] {
            phone.pair(device);
        }
        phone
    }

    fn pair(&self, name: &str) {
        let peer = peer(name, "state", "policy");
        store_contact(&self.vault, &peer, relationship(name), name, NOW).unwrap();
    }

    /// A stop of the process and a new unlock.
    fn restart(&mut self) {
        self.keys.fault.0.store(0, Ordering::SeqCst);
        self.vault = open(&self.directory, &self.keys);
        self.vault.unlock().unwrap();
    }

    fn receive(&self, input: &[u8]) -> Result<Received> {
        receive(&self.vault, input, NOW)
    }

    fn journal(&self) -> Journal {
        self.vault.read_journal().unwrap().unwrap()
    }

    fn book(&self) -> TrustBook {
        read(&self.journal()).unwrap()
    }

    fn records(&self) -> usize {
        self.journal().trust_records().count()
    }

    fn access(&self, name: &str) -> Access {
        let journal = self.journal();
        let contact = journal
            .contacts()
            .find(|state| state.contact.relationship == relationship(name));
        contact.unwrap().access
    }

    /// The access of the devices A, B and C.
    fn accesses(&self) -> [Access; 3] {
        [A, B, C].map(|name| self.access(name))
    }

    fn pending(&self, name: &str) -> Pending {
        let journal = self.journal();
        let contact = journal
            .contacts()
            .find(|state| state.contact.relationship == relationship(name))
            .unwrap();
        Pending {
            relationship: relationship(name),
            head: contact.head,
            id: RequestId::from_bytes(*relationship(name).as_bytes()),
            incoming: true,
            deadline: NOW + 200,
            request: Zeroizing::new(vec![7]),
        }
    }

    fn begin(&self, name: &str) -> Result<()> {
        self.vault
            .record(Entry::Begin(self.pending(name)), NOW)
            .map(|_| ())
    }

    /// Commits an answer over a confirmed route to the device.
    fn approve(&self, name: &str) -> Result<()> {
        let route = reply_route(name);
        let seed = SecretBytes::from_vec(vec![8; 32]).unwrap();
        let public = recipient_public(&seed).unwrap();
        self.vault.confirm_route(route, Side::Outgoing, &public)?;
        let outcome = Outcome::Answer {
            approved: true,
            reply: Zeroizing::new(packet(route.capsule)),
        };
        self.vault
            .record(Entry::Finish(self.pending(name).id, outcome), NOW)
            .map(|_| ())
    }

    fn phase(&self, name: &str) -> Phase {
        let journal = self.journal();
        let mut operations = journal.operations();
        operations
            .find(|state| state.pending.relationship == relationship(name))
            .unwrap()
            .phase
    }
}

const A: &str = "core A";
const B: &str = "core B";
const C: &str = "core C";
const NEW: &str = "core of the new device";
const TRUSTED: [Access; 3] = [Access::Active; 3];

fn relationship(name: &str) -> RelationshipId {
    let last = name.bytes().last().unwrap();
    RelationshipId::from_bytes([last; 32])
}

/// The own identity with one device, as before the first pairing.
fn own() -> Pin {
    own_with(bundle(ANNA))
}

fn own_with(core: DeviceKeyBundle) -> Pin {
    Pin {
        own: Some(core.device),
        member: MemberReference::from_bytes([0xa1; 32]),
        policy: POLICY,
        state: first_state(vec![entry(&core)]),
        cores: vec![core],
    }
}

/// The identity of the vectors as the own identity of one of its devices.
fn own_vector_identity(device: &str) -> Pin {
    Pin {
        own: Some(core(device).device),
        member: member(),
        policy: policy(),
        state: state("state"),
        cores: [A, B, C].map(core).to_vec(),
    }
}

fn party(
    member: MemberReference,
    core: DeviceKeyBundle,
    state: TrustState,
    policy: IdentityPolicy,
) -> Party {
    let offer = Offer {
        pairing: PairingId::from_bytes([0x21; 32]),
        nonce: [3; 32],
        member,
        route: RoutingReference::from_bytes([4; 32]),
        bundle: core.hash(DOMAIN).unwrap(),
        name: CriticalText::new("Phone".to_owned()).unwrap(),
        biometric: None,
    };
    Party::new(DOMAIN, offer, core, None, state, policy).unwrap()
}

/// A device of the vectors as the peer of a completed pairing.
fn peer(name: &str, state_name: &str, policy_name: &str) -> Party {
    let policy = IdentityPolicy::decode(DOMAIN, &item(policy_name)).unwrap();
    party(member(), core(name), state(state_name), policy)
}

/// A contact that is not in the vectors.
fn boris() -> Party {
    let core = bundle(BORIS);
    let state = first_state(vec![entry(&core)]);
    party(MemberReference::from_bytes([0xb0; 32]), core, state, POLICY)
}

fn reply_route(name: &str) -> Route {
    Route {
        capsule: CapsuleBinding {
            reference: RoutingReference::from_bytes(*relationship(name).as_bytes()),
            profile: 2,
        },
        relationship: relationship(name),
        direction: Direction::Response,
        sender: Endpoint {
            device: bundle(ANNA).device,
            epoch: DeviceEpoch::new(1),
        },
        recipient: Endpoint {
            device: core(name).device,
            epoch: core(name).epoch,
        },
        bundle: hash_of(name),
        generation: 1,
    }
}

/// The frame of a capsule. The vault does not open it.
fn packet(binding: CapsuleBinding) -> Vec<u8> {
    let mut w = Writer::default();
    w.map(3).unwrap();
    w.uint(0).unwrap();
    w.map(4).unwrap();
    for n in [0, 1, 1, binding.profile, 2] {
        w.uint(n).unwrap();
    }
    w.bytes(&[7; 32]).unwrap();
    w.uint(3).unwrap();
    w.bytes(binding.reference.as_bytes()).unwrap();
    w.uint(1).unwrap();
    w.bytes(&[8; 1120]).unwrap();
    w.uint(2).unwrap();
    w.bytes(&[9; 32]).unwrap();
    w.finish()
}

/// The clear content of a capsule with a trust event.
fn capsule(envelope: &[u8]) -> Vec<u8> {
    [&[0x82, 1], envelope].concat()
}
