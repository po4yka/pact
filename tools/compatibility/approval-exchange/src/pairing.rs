// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{
        Exchange,
        ExchangeError::{Rejected, Stale},
        Result,
    },
    attestation,
    capsule::{self, Private, Public},
    identity::{Card, Enrollment},
    pair::Pair,
};
use hpke::{Deserializable, Serializable};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_protocol::binding::{Deadline, LocalTime, Route};
use pact_types::{Direction, ErrorCategory};
use pact_types::{PolicyHash, RelationshipId};
use pact_vault::Side;
use std::collections::BTreeSet;
use zeroize::Zeroizing;

pub(crate) mod management;
mod message;
mod successor;
mod update;

pub(crate) fn fingerprint(bytes: &[u8]) -> String {
    use core::fmt::Write;
    let mut text = String::new();
    for (i, b) in bytes.iter().enumerate() {
        if i > 0 && i % 4 == 0 {
            text.push(' ');
        }
        let _ = write!(&mut text, "{b:02x}");
    }
    text
}

struct Trust {
    app: [u8; 32],
    status: Vec<u8>,
    fetched: u64,
    max_age: u64,
    observed: LocalTime,
}

pub(crate) struct Pairing {
    generation: u64,
    update: Option<update::Update>,
    local: Option<Card>,
    peer: Option<Card>,
    trust: Option<Trust>,
    validity: Option<Deadline>,
    outgoing: Option<Enrollment>,
    incoming: Option<Enrollment>,
    pins: Option<Pair>,
    used_encryption_keys: BTreeSet<[u8; 64]>,
    used_references: BTreeSet<[u8; 64]>,
    confirmed: bool,
}

impl Pairing {
    pub fn new() -> Result<Self> {
        Ok(Self {
            generation: 0,
            update: None,
            local: None,
            peer: None,
            trust: None,
            validity: None,
            outgoing: None,
            incoming: None,
            pins: None,
            used_encryption_keys: BTreeSet::new(),
            used_references: BTreeSet::new(),
            confirmed: false,
        })
    }

    pub fn offer(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        if self.local.is_some() {
            return Err(Stale);
        }
        let keys = e.callback(|n| n.keys())?;
        let management = e.callback(|n| n.management_keys())?;
        let (generation, public) = e.vault.start_trial()?;
        self.generation = generation;
        let bytes = Card::make(
            &keys,
            &management,
            &Public::from_bytes(&public).map_err(|_| Rejected)?,
        )?;
        self.local = Some(Card::read(&bytes)?);
        Ok(bytes)
    }

    pub(crate) fn take_trial_card(&mut self, e: &Exchange) -> Result<(u64, Vec<u8>)> {
        let bytes = self.offer(e)?;
        self.local.take();
        Ok((self.generation, bytes))
    }

    fn cards(&self) -> Result<(&Card, &Card)> {
        Ok((
            self.local.as_ref().ok_or(Stale)?,
            self.peer.as_ref().ok_or(Stale)?,
        ))
    }

    fn transcript(&self, second: bool) -> Result<[u8; 64]> {
        let (a, b) = self.cards()?;
        let mut w = Writer::default();
        w.array(if second { 4 } else { 2 })?;
        let mut parties = [(a, &self.outgoing), (b, &self.incoming)];
        parties.sort_by_key(|(card, _)| card.hash);
        for (card, enrollment) in parties {
            w.bytes(&card.hash)?;
            if second {
                w.bytes(enrollment.as_ref().ok_or(Stale)?.hash.as_ref())?;
            }
        }
        Ok(digest(&Zeroizing::new(w.finish())))
    }

    pub fn compare(&mut self, bytes: &[u8]) -> Result<String> {
        if self.peer.is_some() {
            return Err(Stale);
        }
        let local = self.local.as_ref().ok_or(Stale)?;
        let peer = Card::read(bytes)?;
        if peer.nonce == local.nonce
            || peer.shares_signing_key(local)
            || peer.device == local.device
            || peer.encryption == local.encryption
        {
            return Err(Rejected);
        }
        self.peer = Some(peer);
        Ok(fingerprint(&self.transcript(false)?))
    }

    pub fn introduce(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        if self.outgoing.is_some() {
            return Err(Stale);
        }
        let (local, peer) = self.cards()?;
        let chain = e.callback(|n| n.enroll(peer.nonce.to_vec()))?;
        let clear = Enrollment::make(&chain, self.generation)?;
        let (enc, ct) = capsule::encrypt(
            &peer.encryption,
            &self.transcript(false)?,
            &local.hash,
            &clear,
        )?;
        self.outgoing = Some(Enrollment::read(&clear)?);
        let mut w = Writer::default();
        w.array(2)?;
        w.bytes(&enc)?;
        w.bytes(&ct)?;
        Ok(w.finish())
    }

    pub fn trust(
        &mut self,
        observed: LocalTime,
        app: Vec<u8>,
        status: Vec<u8>,
        fetched: u64,
        max_age: u64,
    ) -> Result<()> {
        if self.incoming.is_some() || status.len() > 2 * 1024 * 1024 || self.trust.is_some() {
            return Err(Rejected);
        }
        self.trust = Some(Trust {
            max_age,
            app: app.try_into().map_err(|_| Rejected)?,
            status,
            fetched,
            observed,
        });
        Ok(())
    }

    fn register(&mut self, e: &Exchange) -> Result<()> {
        let enrollment = self.incoming.as_ref().ok_or(Stale)?;
        let Some((key, certs)) = enrollment.chain.split_first() else {
            return if self.trust.is_none() {
                Ok(())
            } else {
                Err(Rejected)
            };
        };
        let trust = self.trust.take().ok_or(Rejected)?;
        let boot = trust.observed.boot.ok_or(Stale)?;
        let clock = crate::session::now(e, boot)?;
        let now = clock.utc.since_unix_epoch().as_secs();
        if trust.fetched > trust.observed.utc.since_unix_epoch().as_secs() {
            return Err(Stale);
        }
        let actual = attestation::verify(
            certs,
            &self.cards()?.0.nonce,
            &trust.app,
            attestation::Status {
                bytes: &trust.status,
                fetched: trust.fetched,
                max_age: trust.max_age,
            },
            now,
        )?;
        if actual.key.as_slice() != key {
            return Err(Rejected);
        }
        let expires =
            pact_types::UtcTime::from_unix_epoch(std::time::Duration::from_secs(actual.expires));
        let mut valid = Deadline::registration(expires, trust.observed)?;
        valid.check(clock)?;
        valid.check(crate::session::now(e, boot)?)?;
        self.validity = Some(valid);
        Ok(())
    }

    #[cfg(test)]
    pub(crate) fn set_registration_deadline(&mut self, deadline: Deadline) {
        self.validity = Some(deadline);
    }

    pub fn registered_time(&mut self, e: &Exchange, boot: [u8; 32]) -> Result<LocalTime> {
        let time = crate::session::now(e, boot)?;
        if let Some(valid) = self.validity.as_mut() {
            valid.check(time)?;
        }
        Ok(time)
    }

    pub fn inspect(&mut self, e: &Exchange, packet: &[u8]) -> Result<String> {
        if self.incoming.is_some() || self.outgoing.is_none() {
            return Err(Stale);
        }
        let (_, peer) = self.cards()?;
        let mut r = Reader::new(packet);
        r.array(2)?;
        let enc = r.bytes(1120)?;
        let ct = r.bytes(70_000)?;
        r.finish()?;
        let info = self.transcript(false)?;
        let decoded = e
            .vault
            .open_trial_challenge(self.generation, packet, |seed| {
                let private = Private::from_bytes(seed.expose_secret())
                    .map_err(|_| ErrorCategory::InvalidEvidence)?;
                capsule::decrypt(&private, &info, &peer.hash, enc, ct)
                    .map_err(|_| ErrorCategory::InvalidEvidence)
            })?;
        self.incoming = Some(Enrollment::read(&decoded)?);
        self.register(e)?;
        let head = self.transcript(true)?;
        let (local, peer) = self.cards()?;
        let local = local.pin(self.outgoing.as_ref().ok_or(Stale)?, head)?;
        let peer = peer.pin(self.incoming.as_ref().ok_or(Stale)?, head)?;
        if [local.reference, local.response]
            .iter()
            .any(|r| *r == peer.reference || *r == peer.response)
        {
            return Err(Rejected);
        }
        let pair = Pair {
            local,
            peer,
            relationship: RelationshipId::from_bytes(head[..32].try_into().map_err(|_| Rejected)?),
            policy: PolicyHash::from_bytes(head),
        };
        self.pins = Some(pair);
        Ok(fingerprint(&head))
    }

    fn commit_pins(&mut self, e: &Exchange) -> Result<()> {
        let pair = self.pins.as_ref().ok_or(Stale)?;
        let (mine, theirs) = self.cards()?;
        let local = mine.encryption.to_bytes();
        let peer = theirs.encryption.to_bytes();
        let mut entries = Vec::new();
        for dir in [Direction::Request, Direction::Response] {
            entries.push((pair.route(dir, false), Side::Incoming, local.as_slice()));
            entries.push((pair.route(dir, true), Side::Outgoing, peer.as_slice()));
        }
        e.vault
            .confirm_trial_routes(pair.local.generation, &entries)?;
        self.used_encryption_keys
            .extend([digest(&local), digest(&peer)]);
        for pin in [&pair.local, &pair.peer] {
            self.used_references.extend([
                digest(pin.reference.as_bytes()),
                digest(pin.response.as_bytes()),
            ]);
        }
        Ok(())
    }

    pub fn pair(&mut self, e: &Exchange, boot: [u8; 32]) -> Result<()> {
        if self.confirmed || self.pins.is_none() {
            return Err(Stale);
        }
        if self.validity.is_some() {
            self.registered_time(e, boot)?;
        }
        self.commit_pins(e)?;
        if self.validity.is_some() {
            self.registered_time(e, boot)?;
        }
        self.confirmed = true;
        Ok(())
    }
    pub fn ready(&self) -> Result<&Pair> {
        if !self.confirmed || self.update.is_some() {
            return Err(Stale);
        }
        self.pins.as_ref().ok_or(Stale)
    }
    pub fn seal(&self, route: &Route, content: &[u8]) -> Result<Vec<u8>> {
        capsule::seal(&self.cards()?.1.encryption, route, content)
    }
    pub fn open(&self, e: &Exchange, route: &Route, packet: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
        if pact_codec::Capsule::read(packet)?.binding != route.capsule {
            return Err(Rejected);
        }
        let (_, clear) = e.vault.receive(packet, |seed, selected, bytes| {
            if selected != route {
                return Err(ErrorCategory::StaleState);
            }
            let private = Private::from_bytes(seed.expose_secret())
                .map_err(|_| ErrorCategory::InvalidEvidence)?;
            capsule::open(&private, route, bytes).map_err(|_| ErrorCategory::InvalidEvidence)
        })?;
        Ok(clear)
    }
}
