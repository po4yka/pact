// SPDX-License-Identifier: MPL-2.0

use super::{
    Direction, ErrorCategory, Exchange, Pairing, Private, Public, Reader, Rejected, Result, Side,
    Stale, Writer, Zeroizing, capsule, digest,
    management::{endorse, matches_proof, verify},
    message::{body, message, predecessor, proof},
    successor::Successor,
};
use hpke::Deserializable;
use pact_crypto::{provider::EntropyProvider, vault::SystemEntropy};
use pact_types::RoutingReference;

pub(super) enum Update {
    Owner(Box<Successor>, [u8; 64]),
    Verifier(Box<Successor>, Zeroizing<Vec<u8>>),
}

fn reference() -> Result<RoutingReference> {
    Ok(RoutingReference::from_bytes(SystemEntropy::public_bytes()?))
}

impl Pairing {
    pub fn rotate_key(&mut self, e: &Exchange) -> Result<Vec<u8>> {
        let pair = self.ready()?;
        e.vault.rotate_recipient()?;
        let (generation, public) = e.vault.recipient_public()?;
        let key = Public::from_bytes(&public).map_err(|_| Rejected)?;
        let next = self.successor(true, &key, generation, reference()?, reference()?)?;
        let entries = [Direction::Request, Direction::Response].map(|dir| {
            (
                next.route(pair.route(dir, false)),
                Side::Incoming,
                public.as_slice(),
            )
        });
        e.vault.confirm_trial_routes(generation, &entries)?;

        let mut w = Writer::default();
        w.array(6)?;
        w.uint(1)?;
        w.bytes(&predecessor(pair, true)?)?;
        w.uint(generation)?;
        w.bytes(&public)?;
        w.bytes(next.pin.reference.as_bytes())?;
        w.bytes(next.pin.response.as_bytes())?;
        let tbs = message(pair, true, &Zeroizing::new(w.finish()))?;
        let signed = endorse(e, self.cards()?.0, &tbs)?;
        let packet = self.seal(&pair.route(Direction::Request, true), &signed)?;
        self.update = Some(Update::Owner(Box::new(next), digest(&tbs)));
        Ok(packet)
    }

    fn proposal(&self, tbs: &[u8]) -> Result<Successor> {
        let pair = self.ready()?;
        let mut r = Reader::new(body(pair, tbs)?);
        r.array(6)?;
        r.require(1)?;
        if r.fixed::<64>()? != predecessor(pair, false)? {
            return Err(Stale);
        }
        let generation = r.uint()?;
        let key = Public::from_bytes(r.bytes(1216)?).map_err(|_| Rejected)?;
        let request = RoutingReference::from_bytes(r.fixed()?);
        let response = RoutingReference::from_bytes(r.fixed()?);
        r.finish()?;
        self.successor(false, &key, generation, request, response)
    }

    pub fn challenge_key(&mut self, e: &Exchange, packet: &[u8]) -> Result<Vec<u8>> {
        let pair = self.ready()?;
        let (mine, peer) = self.cards()?;
        let signed = self.open(e, &pair.route(Direction::Request, false), packet)?;
        let offered = verify(peer, &signed)?;
        let next = self.proposal(offered)?;
        let offer_hash = digest(offered);
        let outgoing = pair.route(Direction::Request, true);
        e.vault.suspend_trial_peer(&outgoing, offer_hash)?;
        let mut secret = Zeroizing::new([0u8; 32]);
        SystemEntropy.fill(secret.as_mut())?;
        let (enc, ct) = capsule::encrypt(
            &next.card.encryption,
            &offer_hash,
            &next.card.hash,
            secret.as_ref(),
        )?;
        let mut w = Writer::default();
        w.array(4)?;
        w.uint(2)?;
        w.bytes(&offer_hash)?;
        w.bytes(&enc)?;
        w.bytes(&ct)?;
        let tbs = message(pair, true, &w.finish())?;
        let expected = message(pair, false, &proof(digest(&tbs), secret.as_ref())?)?;
        drop(secret);
        let signed = endorse(e, mine, &tbs)?;
        let challenge = capsule::seal(&next.card.encryption, &next.route(outgoing), &signed)?;
        self.update = Some(Update::Verifier(Box::new(next), expected));
        Ok(challenge)
    }

    pub fn prove_key(&mut self, e: &Exchange, packet: &[u8]) -> Result<Vec<u8>> {
        let Some(Update::Owner(next, offer_hash)) = self.update.take() else {
            return Err(Stale);
        };
        let pair = self.ready()?;
        let route = next.route(pair.route(Direction::Request, false));
        let signed = self.open(e, &route, packet)?;
        let tbs = verify(self.cards()?.1, &signed)?;
        let mut r = Reader::new(body(pair, tbs)?);
        r.array(4)?;
        r.require(2)?;
        if r.fixed::<64>()? != offer_hash {
            return Err(Stale);
        }
        let enc = r.bytes(1120)?;
        let ct = r.bytes(48)?;
        r.finish()?;
        let secret = e
            .vault
            .open_trial_challenge(next.pin.generation, packet, |seed| {
                let private = Private::from_bytes(seed.expose_secret())
                    .map_err(|_| ErrorCategory::InvalidEvidence)?;
                capsule::decrypt(&private, &offer_hash, &next.card.hash, enc, ct)
                    .map_err(|_| ErrorCategory::InvalidEvidence)
            })?;
        let tbs = message(pair, true, &proof(digest(tbs), &secret)?)?;
        drop(secret);
        let signed = endorse(e, self.cards()?.0, &tbs)?;
        let ack = self.seal(&pair.route(Direction::Request, true), &signed)?;
        self.generation = next.pin.generation;
        self.local = Some(next.card);
        self.pins.as_mut().ok_or(Stale)?.local = next.pin;
        self.commit_pins(e)?;
        Ok(ack)
    }

    pub fn accept_key(&mut self, e: &Exchange, packet: &[u8]) -> Result<()> {
        let Some(Update::Verifier(next, expected)) = self.update.take() else {
            return Err(Stale);
        };
        let pair = self.ready()?;
        let signed = self.open(e, &pair.route(Direction::Request, false), packet)?;
        let tbs = verify(self.cards()?.1, &signed)?;
        if !matches_proof(&expected, tbs) {
            return Err(Rejected);
        }
        self.peer = Some(next.card);
        self.pins.as_mut().ok_or(Stale)?.peer = next.pin;
        self.commit_pins(e)
    }
}
