// SPDX-License-Identifier: MPL-2.0

use super::{Card, Direction, Pairing, Public, Rejected, Result, Route, Stale};
use crate::pair::Identity;
use hpke::Serializable;
use pact_crypto::vault::digest;
use pact_types::RoutingReference;

pub(super) struct Successor {
    pub card: Card,
    pub pin: Identity,
}

impl Pairing {
    pub(super) fn successor(
        &self,
        local: bool,
        key: &Public,
        generation: u64,
        request: RoutingReference,
        response: RoutingReference,
    ) -> Result<Successor> {
        let pair = self.ready()?;
        let (mine, peer) = self.cards()?;
        let (previous, current, enrollment) = if local {
            (mine, &pair.local, &self.outgoing)
        } else {
            (peer, &pair.peer, &self.incoming)
        };
        if current.generation.checked_add(1) != Some(generation)
            || self.used_encryption_keys.contains(&digest(&key.to_bytes()))
            || request == response
        {
            return Err(Rejected);
        }
        for reference in [request, response] {
            if reference.as_bytes() == &[0; 32]
                || self.used_references.contains(&digest(reference.as_bytes()))
            {
                return Err(Rejected);
            }
        }
        let card = previous.successor(key)?;
        let mut pin = card.pin(
            enrollment.as_ref().ok_or(Stale)?,
            *current.head.state_hash.as_bytes(),
        )?;
        pin.generation = generation;
        pin.reference = request;
        pin.response = response;
        Ok(Successor { card, pin })
    }
}

impl Successor {
    pub fn route(&self, mut base: Route) -> Route {
        base.capsule.reference = match base.direction {
            Direction::Request => self.pin.reference,
            Direction::Response => self.pin.response,
        };
        base.generation = self.pin.generation;
        base.bundle = self.pin.bundle;
        base
    }
}

#[test]
fn successors_cannot_reuse_either_devices_keys_or_references() {
    use hpke::Deserializable;
    use hpke::{Kem, kem::XWing};
    let (a, b) = crate::tests::paired();
    let key = Public::from_bytes(&a.session.vault.recipient_public().unwrap().1).unwrap();
    let previous = b
        .session
        .run(|session| {
            let owner = &session.pairing.ready()?.peer;
            Ok([owner.reference, owner.response])
        })
        .unwrap();
    let offer = a.session.rotate_key().unwrap();
    a.session.handoff_update(offer.clone()).unwrap();
    let challenge = b.session.challenge_key(offer).unwrap();
    b.session.handoff_update(challenge.clone()).unwrap();
    let proof = a.session.prove_key(challenge).unwrap();
    a.session.handoff_update(proof.clone()).unwrap();
    b.session.accept_key(proof).unwrap();
    for device in [&a, &b] {
        device
            .session
            .run(|session| {
                let pairing = &session.pairing;
                let pair = pairing.ready()?;
                let (_, public) = XWing::derive_keypair(&[13; 32]);
                let request = RoutingReference::from_bytes([14; 32]);
                let response = RoutingReference::from_bytes([15; 32]);
                for (local, pin) in [(true, &pair.local), (false, &pair.peer)] {
                    let next = |k, req, res| {
                        pairing
                            .successor(local, k, pin.generation + 1, req, res)
                            .map(drop)
                    };
                    assert_eq!(next(&public, request, response), Ok(()));
                    assert_eq!(next(&key, request, response), Err(Rejected));
                    for old in previous {
                        assert_eq!(next(&public, old, response), Err(Rejected));
                        assert_eq!(next(&public, request, old), Err(Rejected));
                    }
                }
                Ok(())
            })
            .unwrap();
    }
}
