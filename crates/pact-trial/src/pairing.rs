// SPDX-License-Identifier: MPL-2.0

//! The local keys and the selected contact of a session. The remote contact
//! check of ADR-046 also makes its two enrollments here. The pairing in
//! person of ADR-049 is in [`crate::meeting`].

use crate::{
    capsule::{self, Private},
    error::{
        Result,
        TrialError::{Rejected, Stale},
    },
    exchange::TrialExchange,
    identity::{Card, Enrollment},
    journal::{Pin, Profile},
    meeting::{DOMAIN, Met, core},
    pair::Pair,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_protocol::{
    CriticalText,
    binding::{CapsuleBinding, Route},
    pairing::Party,
};
use pact_trust::SigningKeys;
use pact_types::{PolicyHash, RelationshipId};
use std::collections::BTreeSet;
use zeroize::Zeroizing;

/// The generation of the receive key. A session makes one key.
pub(crate) const GENERATION: u64 = 1;
const MAX_ENC: usize = 1120;
const MAX_INTRODUCTION: usize = 512;

/// Returns the text form of a fingerprint: groups of four bytes.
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

/// The state of the pairing of one session.
#[derive(Default)]
pub(crate) struct Pairing {
    local: Option<Card>,
    key: Option<Private>,
    peer: Option<Card>,
    outgoing: Option<Enrollment>,
    incoming: Option<Enrollment>,
    pins: Option<Pair>,
    opened: BTreeSet<[u8; 64]>,
    confirmed: bool,
    pub(crate) used_previous: bool,
    /// The biometric keys of this phone and of the peer in a pairing without a
    /// meeting (ADR-054).
    biometric: (Option<SigningKeys>, Option<SigningKeys>),
}

impl Pairing {
    pub(crate) fn offer(
        &mut self,
        e: &TrialExchange,
        name: &CriticalText,
        profile: &mut Option<Profile>,
    ) -> Result<Vec<u8>> {
        if self.local.is_some() {
            return Err(Stale);
        }
        let keys = e.callback(|n| n.keys())?;
        let management = e.callback(|n| n.management_keys())?;
        if profile.is_none() {
            let seed = capsule::generate()?;
            let (_, public) = capsule::derive(&seed);
            let card = Card::make(&keys, &management, &public, name)?;
            *profile = Some(Profile { card, seed });
        }
        let profile = profile.as_ref().ok_or(Rejected)?;
        self.attach(profile, &keys, &management)?;
        Ok(profile.card.clone())
    }

    pub(crate) fn attach(
        &mut self,
        profile: &Profile,
        keys: &crate::TrialPublicKeys,
        management: &crate::TrialPublicKeys,
    ) -> Result<()> {
        let card = Card::read(&profile.card)?;
        let (private, public) = capsule::derive(&profile.seed);
        if public != card.encryption || !card.keys_match(keys, management) {
            return Err(Rejected);
        }
        self.local = Some(card);
        self.key = Some(private);
        Ok(())
    }

    /// Sets the biometric keys of this phone and of the peer before the peer
    /// card is compared.
    pub(crate) fn keep_biometric(&mut self, local: Option<SigningKeys>, peer: Option<SigningKeys>) {
        self.biometric = (local, peer);
    }

    pub(crate) fn record(&self) -> Result<Pin> {
        Ok(Pin {
            remote: None,
            wait: None,
            previous: None,
            met: None,
            device: self.cards()?.1.device,
            head: self.transcript(true)?,
            id: *self.ready()?.relationship.as_bytes(),
            peer: self.cards()?.1.bytes.clone(),
            sent: self.outgoing.as_ref().ok_or(Stale)?.bytes.clone(),
            received: self.incoming.as_ref().ok_or(Stale)?.bytes.clone(),
            revoked: false,
            live: None,
            evidence: Vec::new(),
            rotation: crate::rotation::State::default(),
            biometric: crate::journal::Biometric {
                own: self.biometric.0.clone(),
                peer: self.biometric.1.clone(),
                ignored: false,
            },
        })
    }

    pub(crate) fn restore(&mut self, pin: &Pin) -> Result<()> {
        if pin.revoked {
            return Err(Rejected);
        }
        if pin.rotation.blocked() {
            return Err(Stale);
        }
        self.load_pin(pin)?;
        self.apply_rotation(pin, false)
    }

    /// Recheck a pairing for the fixed-generation admission profile. The
    /// journal also checks old events for revoked pins, without opening a route.
    pub(crate) fn admission_peer(local: Card, pin: &Pin) -> Result<Card> {
        if pin.remote.is_some() {
            return Err(Rejected);
        }
        let mut pairing = Self {
            local: Some(local),
            ..Self::default()
        };
        pairing.load_pin(pin)?;
        let pair = pairing.ready()?;
        if pair.local.generation != GENERATION || pair.peer.generation != GENERATION {
            return Err(Rejected);
        }
        pairing.peer.ok_or(Rejected)
    }

    /// Whether the saved relationship belongs to this local card.
    pub(crate) fn binds(local: Card, pin: &Pin) -> bool {
        let mut pairing = Self {
            local: Some(local),
            ..Self::default()
        };
        pairing.load_pin(pin).is_ok()
    }

    pub(crate) fn introduced(&mut self, peer: &[u8], sent: &[u8], received: &[u8]) -> Result<()> {
        self.compare(peer)?;
        self.outgoing = Some(Enrollment::read(sent)?);
        self.incoming = Some(Enrollment::read(received)?);
        self.pins = Some(self.pin(self.transcript(true)?)?);
        self.pair()
    }

    pub(crate) fn load_pin(&mut self, pin: &Pin) -> Result<()> {
        if let Some(met) = &pin.met {
            return self.load_met(pin, met);
        }
        self.keep_biometric(pin.biometric.own.clone(), pin.biometric.peer.clone());
        self.introduced(&pin.peer, &pin.sent, &pin.received)?;
        if self.ready()?.relationship.as_bytes() != &pin.id || self.transcript(true)? != pin.head {
            return Err(Rejected);
        }
        Ok(())
    }

    /// Checks the transcript of a pairing in person again. The pins then have
    /// the identity states and the policy that both users confirmed.
    fn load_met(&mut self, pin: &Pin, met: &Met) -> Result<()> {
        self.compare(&pin.peer)?;
        let sent = Enrollment::read(&pin.sent)?;
        let received = Enrollment::read(&pin.received)?;
        let relationship = RelationshipId::from_bytes(pin.id);
        let (local, peer) = self.cards()?;
        let exchange = met.exchange(
            relationship,
            (local, &sent, pin.biometric.own.as_ref()),
            (peer, &received, pin.biometric.peer.as_ref()),
        )?;
        if exchange.transcript_hash() != pin.head {
            return Err(Rejected);
        }
        let state = |party: &Party| *party.head().state_hash.as_bytes();
        self.pins = Some(Pair {
            local: local.pin(&sent, state(exchange.own()))?,
            peer: peer.pin(&received, state(exchange.peer()))?,
            relationship,
            policy: exchange.policy().hash(DOMAIN)?,
            permissions: Some(exchange.policy().clone()),
        });
        self.outgoing = Some(sent);
        self.incoming = Some(received);
        self.pair()
    }

    /// Sets the route pin. A suspended route can retain a public predecessor for its next offer.
    pub(crate) fn replace_key(&mut self, local: bool, key: &crate::rotation::Key) -> Result<()> {
        let (card, enrollment) = if local {
            (&mut self.local, &self.outgoing)
        } else {
            (&mut self.peer, &self.incoming)
        };
        let pair = self.pins.as_mut().ok_or(Stale)?;
        let pin = if local {
            &mut pair.local
        } else {
            &mut pair.peer
        };
        let successor = card.as_ref().ok_or(Stale)?.successor(&key.public()?)?;
        let mut next = successor.pin(
            enrollment.as_ref().ok_or(Stale)?,
            *pin.head.state_hash.as_bytes(),
        )?;
        next.reference = key.request;
        next.response = key.response;
        next.generation = key.generation;
        if local {
            self.key = key.stored_private()?;
        }
        *pin = next;
        *card = Some(successor);
        Ok(())
    }

    pub(crate) fn cards(&self) -> Result<(&Card, &Card)> {
        Ok((
            self.local.as_ref().ok_or(Stale)?,
            self.peer.as_ref().ok_or(Stale)?,
        ))
    }

    /// Returns the device name of the peer after its offer.
    pub(crate) fn peer_name(&self) -> Result<&CriticalText> {
        Ok(&self.cards()?.1.name)
    }

    pub(crate) fn resume_enrollment(&mut self, bytes: &[u8]) -> Result<()> {
        self.outgoing = Some(Enrollment::read(bytes)?);
        Ok(())
    }

    pub(crate) fn enrollment(&self) -> Result<Zeroizing<Vec<u8>>> {
        Ok(self.outgoing.as_ref().ok_or(Stale)?.bytes.clone())
    }

    fn transcript(&self, second: bool) -> Result<[u8; 64]> {
        let (a, b) = self.cards()?;
        let mut w = Writer::default();
        w.array(if second { 4 } else { 2 })?;
        let mut parties = [
            (a, &self.outgoing, &self.biometric.0),
            (b, &self.incoming, &self.biometric.1),
        ];
        parties.sort_by_key(|(card, ..)| card.hash);
        for (card, enrollment, biometric) in parties {
            if let Some(keys) = biometric {
                w.array(2)?;
                w.bytes(&card.hash)?;
                w.bytes(core(card)?.biometric_hash(DOMAIN, keys)?.as_bytes())?;
            } else {
                w.bytes(&card.hash)?;
            }
            if second {
                w.bytes(enrollment.as_ref().ok_or(Stale)?.hash.as_ref())?;
            }
        }
        Ok(digest(&Zeroizing::new(w.finish())))
    }

    /// Reads the card of the peer. Returns the digest of both cards. A biometric
    /// key is no other key of either card, and no key of the other side.
    pub(crate) fn compare(&mut self, bytes: &[u8]) -> Result<[u8; 64]> {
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
        let (own, theirs) = &self.biometric;
        let cards = [core(local)?, core(&peer)?];
        let repeats = |keys: &SigningKeys| {
            cards
                .iter()
                .any(|c| keys.shares(&c.approval) || keys.shares(&c.management))
        };
        if own.as_ref().is_some_and(repeats)
            || theirs.as_ref().is_some_and(repeats)
            || own
                .as_ref()
                .zip(theirs.as_ref())
                .is_some_and(|(a, b)| a.shares(b))
        {
            return Err(Rejected);
        }
        self.peer = Some(peer);
        self.transcript(false)
    }

    pub(crate) fn introduce(&mut self) -> Result<Vec<u8>> {
        if self.outgoing.is_some() {
            return Err(Stale);
        }
        let (local, peer) = self.cards()?;
        let clear = Enrollment::make(GENERATION)?;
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

    /// Reads the introduction of the peer. Returns the digest of both cards
    /// and both enrollments.
    pub(crate) fn inspect(&mut self, packet: &[u8]) -> Result<[u8; 64]> {
        if self.incoming.is_some() || self.outgoing.is_none() {
            return Err(Stale);
        }
        let (_, peer) = self.cards()?;
        let mut r = Reader::new(packet);
        r.array(2)?;
        let enc = r.bytes(MAX_ENC)?;
        let ct = r.bytes(MAX_INTRODUCTION)?;
        r.finish()?;
        let key = self.key.as_ref().ok_or(Stale)?;
        let decoded = capsule::decrypt(key, &self.transcript(false)?, &peer.hash, enc, ct)?;
        self.incoming = Some(Enrollment::read(&decoded)?);
        let head = self.transcript(true)?;
        self.pins = Some(self.pin(head)?);
        Ok(head)
    }

    fn pin(&self, head: [u8; 64]) -> Result<Pair> {
        let (local, peer) = self.cards()?;
        let local = local.pin(self.outgoing.as_ref().ok_or(Stale)?, head)?;
        let peer = peer.pin(self.incoming.as_ref().ok_or(Stale)?, head)?;
        if [local.reference, local.response]
            .iter()
            .any(|r| *r == peer.reference || *r == peer.response)
        {
            return Err(Rejected);
        }
        let relationship = head.first_chunk::<32>().ok_or(Rejected)?;
        Ok(Pair {
            local,
            peer,
            relationship: RelationshipId::from_bytes(*relationship),
            policy: PolicyHash::from_bytes(head),
            permissions: None,
        })
    }

    /// Confirms the pair after the user accepted the peer.
    pub(crate) fn pair(&mut self) -> Result<()> {
        if self.confirmed || self.pins.is_none() {
            return Err(Stale);
        }
        self.confirmed = true;
        Ok(())
    }

    /// Pin the current state for operations between two managed devices.
    pub(crate) fn bind_link(&mut self, journal: &crate::journal::Journal) -> Result<()> {
        let pair = self.pins.as_mut().ok_or(Stale)?;
        if let Some(head) = journal.link_head(pair.peer.endpoint.device)? {
            pair.local.head = head;
            pair.peer.head = head;
        }
        Ok(())
    }

    /// Returns the pair when the user confirmed it.
    pub(crate) fn ready(&self) -> Result<&Pair> {
        if !self.confirmed {
            return Err(Stale);
        }
        self.pins.as_ref().ok_or(Stale)
    }

    /// Seals the content for the peer.
    pub(crate) fn seal(&self, route: &Route, content: &[u8]) -> Result<Vec<u8>> {
        capsule::seal(&self.cards()?.1.encryption, route, content)
    }

    /// Opens a capsule of the peer. A capsule opens one time only.
    pub(crate) fn open(
        &mut self,
        route: &Route,
        packet: &[u8],
    ) -> Result<(Zeroizing<Vec<u8>>, CapsuleBinding)> {
        let key = self.key.as_ref().ok_or(Stale)?;
        let opened = capsule::open(key, route, packet)?;
        if !self.opened.insert(digest(packet)) {
            return Err(Rejected);
        }
        Ok(opened)
    }
}
