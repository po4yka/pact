// SPDX-License-Identifier: MPL-2.0

//! The state of one trial session: the pairing and one operation.

use crate::{
    error::{
        Result,
        TrialError::{Rejected, Stale},
    },
    exchange::{TrialComparison, TrialContact, TrialExchange},
    pairing::{Pairing, fingerprint},
};
use pact_protocol::{
    CriticalText, Decision, PreparedApproval,
    binding::AddressedRequest,
    comparison::{ComparisonCode, ComparisonStep},
};
use pact_types::OperationId;

/// A request that the user reviews.
pub(crate) struct Reviewing {
    pub(crate) request: AddressedRequest,
    pub(crate) approval: PreparedApproval,
}

/// A decision that is committed. The reply bytes are the committed form.
pub(crate) struct Decided {
    id: OperationId,
    decision: Decision,
    reply: Vec<u8>,
}

impl Decided {
    pub(crate) const fn new(id: OperationId, decision: Decision, reply: Vec<u8>) -> Self {
        Self {
            id,
            decision,
            reply,
        }
    }

    /// Returns the committed reply for the same call again. A different
    /// operation or decision is stale.
    pub(crate) fn replay(&self, id: OperationId, decision: Decision) -> Result<Vec<u8>> {
        if id == self.id && decision == self.decision {
            Ok(self.reply.clone())
        } else {
            Err(Stale)
        }
    }
}

/// The state of the operation of a session.
#[derive(Default)]
pub(crate) enum Operation {
    /// No operation.
    #[default]
    None,
    /// This device sent a request and waits for the reply.
    Pending(Box<AddressedRequest>),
    /// This device reviews a request.
    Reviewing(Box<Reviewing>),
    /// This device committed its reply.
    Decided(Box<Decided>),
    /// The operation ended.
    Done,
}

impl Operation {
    /// Whether a new request or a new review can start. A committed reply
    /// and an accepted result are idle: either device can start the next
    /// contact check, in either role.
    pub(crate) const fn is_idle(&self) -> bool {
        matches!(self, Self::None | Self::Decided(_) | Self::Done)
    }
}

/// The state of a session. It lives in memory and ends with the exchange.
#[derive(Default)]
pub(crate) struct Session {
    pub(crate) journal: crate::journal::Journal,
    pub(crate) pairing: Pairing,
    pub(crate) operation: Operation,
    /// True after this session committed an approval.
    pub(crate) first_approval: bool,
}

/// Reads the identifier of an operation that the UI passes back.
pub(crate) fn operation_id(bytes: &[u8]) -> Result<OperationId> {
    let bytes = <[u8; 32]>::try_from(bytes).map_err(|_| Rejected)?;
    Ok(OperationId::from_bytes(bytes))
}

impl Session {
    pub(crate) fn offer(&mut self, e: &TrialExchange, name: &CriticalText) -> Result<Vec<u8>> {
        self.pairing.offer(e, name, &mut self.journal.profile)
    }

    fn comparison(&self, step: ComparisonStep, digest: &[u8; 64]) -> Result<TrialComparison> {
        let code = ComparisonCode::new(step, digest);
        Ok(TrialComparison {
            position: code.step().position(),
            total: ComparisonStep::TOTAL,
            groups: code.groups().to_vec(),
            device_name: self.pairing.peer_name()?.as_str().to_owned(),
        })
    }

    pub(crate) fn compare(&mut self, peer: &[u8]) -> Result<TrialComparison> {
        let digest = self.pairing.compare(peer)?;
        self.comparison(ComparisonStep::Offer, &digest)
    }

    pub(crate) fn introduce(&mut self) -> Result<Vec<u8>> {
        self.pairing.introduce()
    }

    pub(crate) fn inspect(&mut self, introduction: &[u8]) -> Result<TrialComparison> {
        let digest = self.pairing.inspect(introduction)?;
        self.comparison(ComparisonStep::Introduction, &digest)
    }

    pub(crate) fn pair(&mut self) -> Result<()> {
        self.pairing.pair()?;
        self.journal.add_in_person(&self.pairing)
    }

    /// True when the operation is committed and this call differs from it.
    pub(crate) fn conflicts(&self, id: OperationId, decision: Decision) -> bool {
        matches!(&self.operation, Operation::Decided(done) if done.replay(id, decision).is_err())
    }

    /// Returns the contact of the pair, or nothing before the pair is
    /// confirmed.
    pub(crate) fn contact(&self) -> Option<TrialContact> {
        let pair = self.pairing.ready().ok()?;
        Some(TrialContact {
            local_alias: self
                .journal
                .aliases
                .get(pair.relationship.as_bytes())
                .cloned(),
            remote: self
                .journal
                .active(pair.relationship.as_bytes())
                .ok()?
                .remote
                .clone(),
            device_id: fingerprint(pair.peer.endpoint.device.as_bytes()),
            device_name: self.pairing.peer_name().ok()?.as_str().to_owned(),
            relationship_id: pair.relationship.as_bytes().to_vec(),
            trust_version: pair.peer.head.version.get(),
            trust_hash: pair.peer.head.state_hash.as_bytes().to_vec(),
        })
    }
}
