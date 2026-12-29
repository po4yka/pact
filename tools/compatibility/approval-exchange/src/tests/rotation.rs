// SPDX-License-Identifier: MPL-2.0

use super::{Arc, AtomicU64, Device, Mutex, Ordering, device};
use crate::{
    api::Signatures,
    capsule,
    identity::{Card, Enrollment},
    journal::Journal,
    pair::{Identity, Pair},
};
use hpke::Deserializable;
use pact_crypto::{
    provider::{PlatformSecureStorage, ProviderResult},
    secret::SecretBytes,
    secure_storage::{AccessPolicy, CheckedStorage, ProtectionLevel, SecretItem},
    vault::{SystemEntropy, digest},
};
use pact_protocol::{Decision, response::ApprovalKey};
use pact_types::{
    Direction, ErrorCategory, KeyBundleHash, PolicyHash, RelationshipId, Route, RoutingReference,
};
use pact_vault::{BootTime, Side, Vault};
use std::collections::BTreeMap;
use zeroize::Zeroizing;

#[derive(Default)]
pub(super) struct Slots {
    items: Mutex<BTreeMap<SecretItem, SecretBytes>>,
    pub(super) presence: AtomicU64,
    opens: AtomicU64,
    pub(super) rebooted: std::sync::atomic::AtomicBool,
    readings: Mutex<std::collections::VecDeque<u64>>,
    expire_on_open: Mutex<Option<Arc<AtomicU64>>>,
}

impl PlatformSecureStorage for Slots {
    fn contains(&self, item: SecretItem) -> ProviderResult<bool> {
        Ok(self.items.lock().unwrap().contains_key(&item))
    }
    fn protect(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        assert!(item.accepts(policy));
        if policy == AccessPolicy::UserPresence {
            self.presence.fetch_add(1, Ordering::SeqCst);
        }
        let bytes = SecretBytes::from_vec(secret.expose_secret().to_vec())?;
        assert!(self.items.lock().unwrap().insert(item, bytes).is_none());
        Ok(ProtectionLevel::TrustedEnvironment)
    }
    fn open(&self, item: SecretItem, policy: AccessPolicy) -> ProviderResult<Option<SecretBytes>> {
        assert!(item.accepts(policy));
        if policy == AccessPolicy::UserPresence {
            self.presence.fetch_add(1, Ordering::SeqCst);
        }
        if matches!(
            item,
            SecretItem::RecipientSeedA | SecretItem::RecipientSeedB
        ) {
            self.opens.fetch_add(1, Ordering::Relaxed);
            if let Some(time) = self.expire_on_open.lock().unwrap().take() {
                time.fetch_add(86_400_000, Ordering::SeqCst);
            }
        }
        self.items
            .lock()
            .unwrap()
            .get(&item)
            .map(|s| SecretBytes::from_vec(s.expose_secret().to_vec()))
            .transpose()
    }
    fn delete(&self, item: SecretItem) -> ProviderResult<()> {
        self.items.lock().unwrap().remove(&item);
        Ok(())
    }
}

fn controller(device: &Device, slots: &Arc<Slots>) -> Vault {
    trial_vault(device.path.clone(), device.clock.clone(), slots)
}

pub(super) fn trial_vault(
    path: std::path::PathBuf,
    time: Arc<AtomicU64>,
    slots: &Arc<Slots>,
) -> Vault {
    let clock = slots.clone();
    Vault::new(
        Box::new(|| Ok(0)),
        Box::new(move || {
            Ok(Some(BootTime {
                boot: [if clock.rebooted.load(Ordering::Acquire) {
                    2
                } else {
                    1
                }; 32],
                millis: clock
                    .readings
                    .lock()
                    .unwrap()
                    .pop_front()
                    .unwrap_or_else(|| time.load(Ordering::SeqCst)),
            }))
        }),
        path,
        CheckedStorage::new(slots.clone()),
        Box::new(|| Ok(())),
    )
    .unwrap()
}

fn identity(device: &Device, vault: &Vault) -> Identity {
    let keys = device.session.callback(|n| n.keys()).unwrap();
    let public = capsule::Public::from_bytes(&vault.recipient_public().unwrap().1).unwrap();
    let card = Card::read(
        &Card::make(
            &keys,
            &device.session.callback(|n| n.management_keys()).unwrap(),
            &public,
        )
        .unwrap(),
    )
    .unwrap();
    let intro = Enrollment::read(&Enrollment::make(&[], 1).unwrap()).unwrap();
    card.pin(&intro, [4; 64]).unwrap()
}

fn signed(device: &Device, message: &[u8]) -> Vec<u8> {
    let signatures = Signatures {
        classic: device
            .session
            .callback(|n| n.sign_classic(message.to_vec(), crate::Authorization::new(1, 2)))
            .unwrap(),
        quantum: device
            .session
            .callback(|n| n.sign_quantum(message.to_vec(), crate::Authorization::new(2, 2)))
            .unwrap(),
    };
    capsule::signed(message, &signatures, None).unwrap()
}

pub(super) fn open(
    seed: &SecretBytes,
    route: &Route,
    packet: &[u8],
) -> ProviderResult<Zeroizing<Vec<u8>>> {
    let key = capsule::Private::from_bytes(seed.expose_secret())
        .map_err(|_| ErrorCategory::InvalidEvidence)?;
    capsule::open(&key, route, packet).map_err(|_| ErrorCategory::InvalidEvidence)
}

#[test]
fn offline_reply_opens_during_overlap_but_committed_peer_cutover_suppresses_handoff() {
    exchange(End::Deadline);
}

#[test]
fn a_clock_regression_across_authorization_closes_the_old_slot() {
    exchange(End::DuringPrompt);
}

#[test]
fn the_next_operation_cannot_go_back_before_the_final_release_check() {
    exchange(End::AfterRelease);
}

enum End {
    Deadline,
    DuringPrompt,
    AfterRelease,
}

fn exchange(end: End) {
    let a = device(1);
    let b = device(2);
    let sa = Arc::new(Slots::default());
    let sb = Arc::new(Slots::default());
    let receiver = controller(&a, &sa);
    let sender = controller(&b, &sb);
    receiver.create().unwrap();
    sender.create().unwrap();
    let pair = Pair {
        local: identity(&a, &receiver),
        peer: identity(&b, &sender),
        relationship: RelationshipId::from_bytes([5; 32]),
        policy: PolicyHash::from_bytes([6; 64]),
    };
    let route = pair.route(Direction::Response, false);
    let (_, public) = receiver.recipient_public().unwrap();
    receiver
        .confirm_route(route, Side::Incoming, &public)
        .unwrap();
    sender
        .confirm_route(route, Side::Outgoing, &public)
        .unwrap();

    let time = crate::session::now(&a.session, [1; 32]).unwrap();
    let request = pair.request(time).unwrap().trial_to_be_signed().unwrap();
    let mut bound = pair.bind(&signed(&a, &request), true, time).unwrap();
    let pins = pair.reply_pins(false);
    let message = pins
        .prepare(
            &mut bound,
            time,
            &route,
            (Decision::Approve, ApprovalKey::Ordinary),
            None,
        )
        .unwrap();
    let content = signed(&b, &message);
    let binding = pins
        .verify(
            &mut bound,
            time,
            route.capsule,
            &route,
            &capsule::parse(&content).unwrap(),
        )
        .unwrap();
    let packet = capsule::seal(
        &capsule::Public::from_bytes(&public).unwrap(),
        &route,
        &content,
    )
    .unwrap();
    let hash = digest(&packet);
    let dir = b.path.join("outbox");
    std::fs::create_dir(&dir).unwrap();
    let outbox = Journal::new(dir.to_str().unwrap()).unwrap();
    outbox.save(2, &packet).unwrap();

    receiver.rotate_recipient().unwrap();
    let stored = outbox.read(2, &hash).unwrap();
    sender
        .handoff_response(&route, &stored, &hash, |bytes| {
            bound.check_release(time, &binding, &route, Some(&route))?;
            assert_eq!(bytes, packet);
            Ok(())
        })
        .unwrap();
    let (selected, clear) = receiver.receive(&stored, open).unwrap();
    assert_eq!(selected, route);
    assert_eq!(
        pins.verify(
            &mut bound,
            time,
            selected.capsule,
            &selected,
            &capsule::parse(&clear).unwrap()
        )
        .unwrap()
        .decision,
        Decision::Approve
    );

    let (generation, public) = receiver.recipient_public().unwrap();
    let mut successor = route;
    successor.generation = generation;
    successor.bundle = KeyBundleHash::from_bytes(digest(
        &[route.bundle.as_bytes().as_slice(), &public].concat(),
    ));
    successor.capsule.reference =
        RoutingReference::from_bytes(SystemEntropy::public_bytes().unwrap());
    receiver
        .confirm_route(successor, Side::Incoming, &public)
        .unwrap();
    sender
        .confirm_route(successor, Side::Outgoing, &public)
        .unwrap();
    sender.lock().unwrap();
    let restarted = controller(&b, &sb);
    restarted.unlock().unwrap();
    let stored = outbox.read(2, &hash).unwrap();
    assert_eq!(
        restarted.handoff_response(&route, &stored, &hash, |_| panic!(
            "released superseded route"
        )),
        Err(ErrorCategory::StaleState)
    );
    assert_eq!(
        restarted.handoff_response(&successor, &stored, &hash, |_| panic!(
            "relabeled a stored reply"
        )),
        Err(ErrorCategory::InvalidEvidence)
    );
    assert_eq!(b.prompts.load(Ordering::SeqCst), 2);
    assert_eq!(stored, packet);

    let start = a.clock.load(Ordering::SeqCst);
    match end {
        End::DuringPrompt => sa
            .readings
            .lock()
            .unwrap()
            .extend([start, start + 500, start + 300]),
        End::AfterRelease => {
            sa.readings
                .lock()
                .unwrap()
                .extend([start, start, start, start, start, start + 500]);
            receiver.receive(&stored, open).unwrap();
            a.clock.store(start + 300, Ordering::SeqCst);
        }
        End::Deadline => *sa.expire_on_open.lock().unwrap() = Some(a.clock.clone()),
    }
    assert!(
        receiver
            .receive(&stored, |_, _, _| panic!("opened after deadline"))
            .is_err()
    );
    let rest = controller(&a, &sa);
    assert_eq!(rest.unlock().unwrap().retiring_generation, None);
    assert!(!sa.contains(SecretItem::RecipientSeedA).unwrap());
    let before = sa.opens.load(Ordering::SeqCst);
    assert!(rest.receive(&stored, open).is_err());
    assert_eq!(sa.opens.load(Ordering::SeqCst), before);
    rest.unlock().unwrap();
    let new = capsule::seal(
        &capsule::Public::from_bytes(&public).unwrap(),
        &successor,
        b"new generation",
    )
    .unwrap();
    assert_eq!(
        rest.receive(&new, open).unwrap().1.as_slice(),
        b"new generation"
    );
}

#[test]
fn a_new_contact_cannot_use_a_previous_sessions_route_or_seed() {
    let a = device(1);
    let b = device(2);
    let slots = Arc::new(Slots::default());
    let live = controller(&a, &slots);
    let peer = controller(&b, &Arc::default());
    let (generation, key) = live.start_trial().unwrap();
    peer.start_trial().unwrap();
    let pair = Pair {
        local: identity(&a, &live),
        peer: identity(&b, &peer),
        relationship: RelationshipId::from_bytes([5; 32]),
        policy: PolicyHash::from_bytes([6; 64]),
    };
    let route = pair.route(Direction::Response, false);
    live.confirm_route(route, Side::Incoming, &key).unwrap();
    let packet = capsule::seal(
        &capsule::Public::from_bytes(&key).unwrap(),
        &route,
        b"prior session",
    )
    .unwrap();
    live.lock().unwrap();
    let next = controller(&a, &slots);
    let (new, public) = next.start_trial().unwrap();
    assert_eq!(new, generation + 1);
    assert_ne!(key, public);
    assert!(!slots.contains(SecretItem::RecipientSeedA).unwrap());
    assert!(
        next.receive(&packet, |_, _, _| panic!("reopened a past session"))
            .is_err()
    );
}

#[test]
fn saved_reply_rechecks_the_live_vault_even_if_session_pins_have_not_changed() {
    for final_handoff in [false, true] {
        let (a, b) = super::paired();
        b.session.review(a.session.request().unwrap()).unwrap();
        let saved = b.session.reply(false).unwrap();
        assert_eq!(b.session.resend_reply().unwrap(), saved);
        let (route, _) = a.session.vault.receive(&saved, open).unwrap();
        b.session
            .vault
            .suspend_trial_peer(&route, digest(&saved))
            .unwrap();
        let result = if final_handoff {
            b.session.handoff(saved)
        } else {
            b.session.resend_reply().map(|_| ())
        };
        assert_eq!(result, Err(super::ExchangeError::Stale));
        assert_eq!(b.prompts.load(Ordering::SeqCst), 2);
    }
}
