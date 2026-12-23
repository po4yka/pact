// SPDX-License-Identifier: MPL-2.0

use super::*;
use pact_types::RelationshipId;

pub(super) struct Event {
    pub body: Zeroizing<Vec<u8>>,
    pub hash: [u8; 64],
}

impl Event {
    pub fn new(pins: &TrialPolicy, scope: QuorumScope, id: [u8; 32]) -> Result<Self> {
        let mut w = Writer::default();
        w.array(2)?;
        w.array(8)?;
        w.uint(1)?;
        w.uint(scope as u64)?;
        w.bytes(pins.head(false)?.as_bytes())?;
        w.uint(2)?;
        w.bytes(&id)?;
        w.bytes(pins.devices[1].1.as_bytes())?;
        w.array(2)?;
        w.uint(1)?;
        w.uint(0)?;
        w.bytes(pins.policy.as_bytes())?;
        w.null()?;
        let body = Zeroizing::new(w.finish());
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/TrustEvent/1")?;
        let mut item = Zeroizing::new(w.finish());
        item.extend_from_slice(&body);
        Ok(Self {
            body,
            hash: digest(&item),
        })
    }

    pub fn read(body: &[u8], pins: &TrialPolicy, scope: QuorumScope) -> Result<Self> {
        let mut r = Reader::new(body);
        r.array(2)?;
        r.array(8)?;
        r.require(1)?;
        r.require(scope as u64)?;
        r.fixed::<64>()?;
        r.require(2)?;
        let id = r.fixed()?;
        let event = Self::new(pins, scope, id)?;
        if id == [0; 32] || event.body.as_slice() != body {
            return Err(Rejected);
        }
        Ok(event)
    }

    pub fn object(
        &self,
        roster: &Roster,
        pins: &TrialPolicy,
        signer: QuorumRole,
    ) -> Result<Vec<u8>> {
        let card = roster.card(signer)?;
        let recipient = if roster.scope == QuorumScope::Identity {
            [0; 32]
        } else {
            roster.card(Relay)?.nonce
        };
        let identity = TrialPolicy {
            relationship: RelationshipId::from_bytes([0; 32]),
            ..*pins
        };
        let mut w = Writer::default();
        w.array(11)?;
        w.text("Pact/Trial/SignedObject/1")?;
        for n in [1, 1, 4, 1] {
            w.uint(n)?;
        }
        w.bytes(card.bundle(None)?.1.as_bytes())?;
        w.bytes(card.device.as_bytes())?;
        w.bytes(&recipient)?;
        w.bytes(pins.relationship.as_bytes())?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(identity.head(false)?.as_bytes())?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(&self.hash)?;
        Ok(w.finish())
    }
}
