// SPDX-License-Identifier: MPL-2.0

use super::{Card, Direction, Pairing, Public, Rejected, Result, Route, Stale};
use crate::pair::Identity;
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
        let pair = self.pins.as_ref().ok_or(Stale)?;
        let (mine, peer) = self.cards()?;
        let (previous, current, enrollment) = if local {
            (mine, &pair.local, &self.outgoing)
        } else {
            (peer, &pair.peer, &self.incoming)
        };
        if current.generation.checked_add(1) != Some(generation)
            || key == &mine.encryption
            || key == &peer.encryption
            || request == response
        {
            return Err(Rejected);
        }
        for reference in [request, response] {
            if reference.as_bytes() == &[0; 32]
                || [&pair.local, &pair.peer]
                    .iter()
                    .any(|p| reference == p.reference || reference == p.response)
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
