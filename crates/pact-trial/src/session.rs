// SPDX-License-Identifier: MPL-2.0

//! The state of one trial session. Step 2 of the trial path adds the
//! request, the review, the decision, and the result here.

use crate::{
    error::Result,
    exchange::{TrialComparison, TrialContact, TrialExchange},
    pairing::{Pairing, fingerprint},
};
use pact_protocol::comparison::{ComparisonCode, ComparisonStep};

/// The state of a session. It lives in memory and ends with the exchange.
#[derive(Default)]
pub(crate) struct Session {
    pub(crate) pairing: Pairing,
}

impl Session {
    pub(crate) fn offer(&mut self, e: &TrialExchange) -> Result<Vec<u8>> {
        self.pairing.offer(e)
    }

    pub(crate) fn compare(&mut self, peer: &[u8]) -> Result<TrialComparison> {
        let digest = self.pairing.compare(peer)?;
        Ok((&ComparisonCode::new(ComparisonStep::Offer, &digest)).into())
    }

    pub(crate) fn introduce(&mut self) -> Result<Vec<u8>> {
        self.pairing.introduce()
    }

    pub(crate) fn inspect(&mut self, introduction: &[u8]) -> Result<TrialComparison> {
        let digest = self.pairing.inspect(introduction)?;
        Ok((&ComparisonCode::new(ComparisonStep::Introduction, &digest)).into())
    }

    pub(crate) fn pair(&mut self) -> Result<()> {
        self.pairing.pair()
    }

    /// Returns the contact of the pair, or nothing before the pair is
    /// confirmed.
    pub(crate) fn contact(&self) -> Option<TrialContact> {
        let pair = self.pairing.ready().ok()?;
        Some(TrialContact {
            device_id: fingerprint(pair.peer.endpoint.device.as_bytes()),
            relationship_id: pair.relationship.as_bytes().to_vec(),
            trust_version: pair.peer.head.version.get(),
            trust_hash: pair.peer.head.state_hash.as_bytes().to_vec(),
        })
    }
}
