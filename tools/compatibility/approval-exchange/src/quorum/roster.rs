// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::identity::Card;
use hpke::{Deserializable, Serializable};
use pact_crypto::{provider::EntropyProvider, vault::SystemEntropy};
use pact_types::{CapsuleBinding, DeviceEpoch, Endpoint, RoutingReference};
use pact_types::{Direction, ErrorCategory::InvalidEvidence, PolicyHash, RelationshipId};
use pact_vault::Side;
use std::collections::BTreeMap;

struct Opening {
    file: [u8; 64],
    commitment: [u8; 64],
    reference: [u8; 32],
}

pub(super) struct Roster {
    pub role: QuorumRole,
    pub scope: QuorumScope,
    pub circle: bool,
    pub generation: u64,
    cards: BTreeMap<QuorumRole, Card>,
    openings: BTreeMap<QuorumRole, Opening>,
    links: BTreeMap<(QuorumRole, QuorumRole), (u64, RoutingReference)>,
}

impl Roster {
    pub fn new(
        role: QuorumRole,
        scope: QuorumScope,
        circle: bool,
        generation: u64,
        bytes: &[u8],
    ) -> Result<(Self, Vec<u8>)> {
        let mut w = Writer::default();
        w.array(2)?;
        w.uint(role as u64)?;
        w.bytes(bytes)?;
        let mut this = Self {
            role,
            scope,
            circle,
            generation,
            cards: BTreeMap::new(),
            openings: BTreeMap::new(),
            links: BTreeMap::new(),
        };
        let card = w.finish();
        this.add(&card)?;
        Ok((this, card))
    }

    pub fn card(&self, role: QuorumRole) -> Result<&Card> {
        self.cards.get(&role).ok_or(Stale)
    }

    pub fn add(&mut self, bytes: &[u8]) -> Result<Option<String>> {
        let mut r = Reader::new(bytes);
        r.array(2)?;
        let role = QuorumRole::read(&mut r)?;
        let peer = Card::read(r.bytes(8192)?)?;
        r.finish()?;
        if self.cards.contains_key(&role)
            || peer.nonce == [0; 32]
            || self.cards.values().any(|local| {
                peer.shares_signing_key(local)
                    || peer.nonce == local.nonce
                    || peer.device == local.device
                    || peer.encryption == local.encryption
            })
        {
            return Err(Rejected);
        }
        self.cards.insert(role, peer);
        if self.cards.len() != 4 {
            return Ok(None);
        }
        Ok(Some(fingerprint(&self.first()?)))
    }

    fn first(&self) -> Result<[u8; 64]> {
        if self.cards.len() != 4 {
            return Err(Stale);
        }
        let mut w = Writer::default();
        w.array(8)?;
        for n in [4, 2, self.scope as u64, u64::from(self.circle)] {
            w.uint(n)?;
        }
        for c in self.cards.values() {
            w.bytes(&c.hash)?;
        }
        Ok(digest(&w.finish()))
    }

    pub fn introduce(&mut self) -> Result<Vec<u8>> {
        if !self.openings.is_empty() {
            return Err(Stale);
        }
        let info = self.first()?;
        let aad = self.card(self.role)?.hash;
        let mut secret = Zeroizing::new([0; 32]);
        SystemEntropy.fill(secret.as_mut())?;
        let reference = SystemEntropy::public_bytes()?;
        let mut w = Writer::default();
        w.array(4)?;
        w.uint(self.role as u64)?;
        for (role, peer) in &self.cards {
            if *role == self.role {
                continue;
            }
            let route = RoutingReference::from_bytes(SystemEntropy::public_bytes()?);
            self.links
                .insert((self.role, *role), (self.generation, route));
            let mut inner = Writer::default();
            inner.array(4)?;
            inner.uint(self.generation)?;
            inner.bytes(route.as_bytes())?;
            inner.bytes(&reference)?;
            inner.bytes(secret.as_ref())?;
            let (enc, ct) = capsule::encrypt(
                &peer.encryption,
                &info,
                &aad,
                &Zeroizing::new(inner.finish()),
            )?;
            w.array(2)?;
            w.bytes(&enc)?;
            w.bytes(&ct)?;
        }
        let file = w.finish();
        self.openings.insert(
            self.role,
            Opening {
                file: digest(&file),
                reference,
                commitment: digest(secret.as_ref()),
            },
        );
        Ok(file)
    }

    pub fn inspect(&mut self, e: &Exchange, packet: &[u8]) -> Result<Option<String>> {
        let mut r = Reader::new(packet);
        r.array(4)?;
        let sender = QuorumRole::read(&mut r)?;
        if self.openings.is_empty() || self.openings.contains_key(&sender) {
            return Err(Rejected);
        }
        let mut local = None;
        for role in self.cards.keys().filter(|p| **p != sender) {
            r.array(2)?;
            let enc = r.bytes(1120)?;
            let ct = r.bytes(256)?;
            if *role == self.role {
                local = Some((enc, ct));
            }
        }
        r.finish()?;
        let (enc, ct) = local.ok_or(Rejected)?;
        let info = self.first()?;
        let aad = self.card(sender)?.hash;
        let decoded = e
            .vault
            .open_trial_challenge(self.generation, packet, |seed| {
                let key = capsule::Private::from_bytes(seed.expose_secret())
                    .map_err(|_| InvalidEvidence)?;
                capsule::decrypt(&key, &info, &aad, enc, ct).map_err(|_| InvalidEvidence)
            })?;
        let mut r = Reader::new(&decoded);
        r.array(4)?;
        let generation = r.uint()?;
        let route = RoutingReference::from_bytes(r.fixed()?);
        let reference = r.fixed()?;
        let secret = r.bytes(32)?;
        if secret.len() != 32 {
            return Err(Rejected);
        }
        r.finish()?;
        if reference == [0; 32] || generation == 0 || *route.as_bytes() == [0; 32] {
            return Err(Rejected);
        }
        self.links.insert((sender, self.role), (generation, route));
        self.openings.insert(
            sender,
            Opening {
                file: digest(packet),
                reference,
                commitment: digest(secret),
            },
        );
        if self.openings.len() != 4 {
            return Ok(None);
        }
        Ok(Some(fingerprint(&self.second()?)))
    }

    fn second(&self) -> Result<[u8; 64]> {
        if self.openings.len() != 4 {
            return Err(Stale);
        }
        let mut w = Writer::default();
        w.array(5)?;
        w.bytes(&self.first()?)?;
        for o in self.openings.values() {
            w.array(3)?;
            w.bytes(&o.file)?;
            w.bytes(&o.reference)?;
            w.bytes(&o.commitment)?;
        }
        Ok(digest(&Zeroizing::new(w.finish())))
    }

    pub fn reference(&self, who: QuorumRole) -> Result<[u8; 32]> {
        Ok(self.openings.get(&who).ok_or(Stale)?.reference)
    }

    pub fn route(&self, from: QuorumRole, to: QuorumRole) -> Result<Route> {
        let &(generation, reference) = self.links.get(&(to, from)).ok_or(Stale)?;
        let endpoint = |card: &Card| Endpoint {
            device: card.device,
            epoch: DeviceEpoch::new(1),
        };
        Ok(Route {
            capsule: CapsuleBinding {
                reference,
                profile: 2,
            },
            direction: Direction::Request,
            relationship: RelationshipId::from_bytes(self.reference(to.max(from))?),
            sender: endpoint(self.card(from)?),
            recipient: endpoint(self.card(to)?),
            bundle: self.card(to)?.bundle(None)?.0,
            generation,
        })
    }

    pub fn pin(&self, e: &Exchange) -> Result<TrialPolicy> {
        let mut w = Writer::default();
        w.array(2)?;
        w.uint(2)?;
        w.bytes(&self.second()?)?;
        let device = |who| -> Result<_> {
            let card = self.card(who)?;
            Ok((card.device, card.bundle(None)?.0))
        };
        let pins = TrialPolicy {
            policy: PolicyHash::from_bytes(digest(&w.finish())),
            relationship: RelationshipId::from_bytes(if self.scope == QuorumScope::Identity {
                [0; 32]
            } else {
                self.reference(Relay)?
            }),
            devices: [device(Collector)?, device(Voter)?],
        };
        let mut routes = Vec::new();
        for (from, to) in [
            (Voter, Collector),
            (Collector, Voter),
            (Collector, Relay),
            (Relay, ReaderRole),
        ] {
            if from != self.role && to != self.role {
                continue;
            }
            if to == ReaderRole && self.scope != QuorumScope::Identity {
                continue;
            }
            let side = if from == self.role {
                Side::Outgoing
            } else {
                Side::Incoming
            };
            routes.push((
                self.route(from, to)?,
                side,
                self.card(to)?.encryption.to_bytes(),
            ));
        }
        let entries: Vec<_> = routes
            .iter()
            .map(|(r, s, k)| (*r, *s, k.as_slice()))
            .collect();
        e.vault.pin_quorum(self.generation, pins, &entries)?;
        Ok(pins)
    }
}
