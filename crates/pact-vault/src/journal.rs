// SPDX-License-Identifier: MPL-2.0

//! Durable local state for the release vault. Callers in the core validate the
//! wire evidence first. No journal write is a signing or pairing capability.

use pact_types::{
    DeviceId, ErrorCategory, KeyBundleHash, RelationshipId, RequestId, TrustStateHash,
};
use zeroize::Zeroizing;

mod codec;
mod delivery;
mod retention;
pub use retention::{Capacity, RETENTION_DAYS};
mod timing;
mod trust;
pub(crate) use timing::Observation;
pub use timing::Timing;
mod view;
pub use view::{ContactView, OperationView};

type Result<T> = std::result::Result<T, ErrorCategory>;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;
const STALE: ErrorCategory = ErrorCategory::StaleState;
const MAX_EVENTS: u64 = 512;
const MAX_BODY: usize = 16_384;
/// The largest record is an identity with the cores of 16 devices.
const MAX_TRUST: usize = 131_072;

/// A verified pin and a local display label. The label never identifies a peer.
#[derive(PartialEq, Eq)]
pub struct Contact {
    pub relationship: RelationshipId,
    pub device: DeviceId,
    pub pin: KeyBundleHash,
    pub label: Zeroizing<String>,
    pub head: TrustStateHash,
}

/// A permanent revocation cannot be reversed by another event. A later value is stricter.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub enum Access {
    Active,
    Suspended,
    Revoked,
}

/// A verified successor of a specific local trust head. The head can stay the same only if the access becomes stricter, for example after a self-revocation.
#[derive(PartialEq, Eq)]
pub struct TrustChange {
    pub relationship: RelationshipId,
    pub previous: TrustStateHash,
    pub head: TrustStateHash,
    pub access: Access,
}

/// The exact transfer and its local binding. No regenerated challenge after a restart.
#[derive(PartialEq, Eq)]
pub struct Pending {
    pub relationship: RelationshipId,
    pub head: TrustStateHash,
    pub id: RequestId,
    pub incoming: bool,
    pub deadline: u64,
    pub request: Zeroizing<Vec<u8>>,
}

/// A stored outcome. Only a committed incoming reply can go to the outbox.
#[derive(PartialEq, Eq)]
pub enum Outcome {
    Cancelled,
    Expired,
    Answer {
        approved: bool,
        reply: Zeroizing<Vec<u8>>,
    },
}

/// Only the Rust storage layer receives these commands. They are absent from `UniFFI`.
#[derive(PartialEq, Eq)]
pub enum Entry {
    Pair(Contact),
    Change(TrustChange),
    Begin(Pending),
    Finish(RequestId, Outcome),
    /// A record of the trust layer, which verified it. The vault keeps its bytes and its order.
    Trust(Zeroizing<Vec<u8>>),
}

/// Result of a durable operation, independent of transport.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Phase {
    AwaitingReview,
    AwaitingReply,
    Approved,
    Declined,
    Cancelled,
    Expired,
    Invalidated,
}

/// Read-only view of a committed contact.
pub struct ContactState<'a> {
    pub contact: &'a Contact,
    pub head: TrustStateHash,
    pub access: Access,
}

/// Read-only operation view. It does not authorize a send.
pub struct OperationState<'a> {
    pub pending: &'a Pending,
    pub phase: Phase,
    pub outcome: Option<&'a Outcome>,
}

/// The authenticated, ordered events of one vault. No trial import.
#[derive(Default)]
pub struct Journal {
    events: Vec<Entry>,
    clocks: Vec<timing::Checkpoint>,
    /// Latest observed reply deadline. Closing delivery preserves the decision in history.
    closed_through: u64,
}

impl Journal {
    #[must_use]
    pub fn entries(&self) -> &[Entry] {
        &self.events
    }

    pub fn contacts(&self) -> impl Iterator<Item = ContactState<'_>> {
        self.events.iter().filter_map(|event| {
            let Entry::Pair(contact) = event else {
                return None;
            };
            let mut state = ContactState {
                contact,
                head: contact.head,
                access: Access::Active,
            };
            for event in &self.events {
                if let Entry::Change(change) = event
                    && change.relationship == contact.relationship
                {
                    state.head = change.head;
                    state.access = change.access;
                }
            }
            Some(state)
        })
    }

    pub fn operations(&self) -> impl Iterator<Item = OperationState<'_>> {
        self.events.iter().enumerate().filter_map(|(index, event)| {
            let Entry::Begin(pending) = event else {
                return None;
            };
            let mut state = OperationState {
                pending,
                phase: if pending.incoming {
                    Phase::AwaitingReview
                } else {
                    Phase::AwaitingReply
                },
                outcome: None,
            };
            for later in self.events.iter().skip(index) {
                match later {
                    Entry::Change(change) if change.relationship == pending.relationship => {
                        state.phase = Phase::Invalidated;
                        break;
                    }
                    Entry::Finish(id, outcome) if *id == pending.id => {
                        state.outcome = Some(outcome);
                        state.phase = match outcome {
                            Outcome::Cancelled => Phase::Cancelled,
                            Outcome::Expired => Phase::Expired,
                            Outcome::Answer { approved: true, .. } => Phase::Approved,
                            Outcome::Answer {
                                approved: false, ..
                            } => Phase::Declined,
                        };
                        break;
                    }
                    _ => {}
                }
            }
            Some(state)
        })
    }

    fn contact(&self, id: RelationshipId) -> Result<ContactState<'_>> {
        self.contacts()
            .find(|s| s.contact.relationship == id)
            .ok_or(STALE)
    }

    fn check_head(&self, id: RelationshipId, head: TrustStateHash) -> Result<()> {
        if self.events.iter().any(|e| match e {
            Entry::Pair(c) => c.relationship == id && c.head == head,
            Entry::Change(c) => c.relationship == id && c.head == head,
            _ => false,
        }) {
            return Err(STALE);
        }
        Ok(())
    }

    fn check_pair(&self, c: &Contact) -> Result<()> {
        if c.label.trim().is_empty() || c.label.len() > 128 || c.label.chars().any(char::is_control)
        {
            return Err(INVALID);
        }
        if self.contacts().any(|s| {
            s.contact.relationship == c.relationship
                || s.contact.device == c.device
                || s.contact.pin == c.pin
        }) {
            return Err(STALE);
        }
        Ok(())
    }

    fn check(&self, entry: &Entry, compacted: bool) -> Result<()> {
        match entry {
            Entry::Pair(c) => self.check_pair(c)?,
            Entry::Change(change) => {
                let current = self.contact(change.relationship)?;
                if current.access == Access::Revoked || current.head != change.previous {
                    return Err(STALE);
                }
                if change.head != change.previous || change.access <= current.access {
                    self.check_head(change.relationship, change.head)?;
                }
            }
            Entry::Begin(p) => {
                let c = self.contact(p.relationship)?;
                if c.head != p.head
                    || c.access != Access::Active
                    || p.deadline == 0
                    || (!compacted && p.request.is_empty())
                    || p.request.len() > MAX_BODY
                {
                    return Err(INVALID);
                }
                if self.operations().any(|o| {
                    o.pending.id == p.id
                        || (o.pending.relationship == p.relationship && o.is_pending())
                }) {
                    return Err(STALE);
                }
            }
            Entry::Finish(id, outcome) => {
                if !self
                    .operations()
                    .any(|o| o.pending.id == *id && o.is_pending())
                {
                    return Err(STALE);
                }
                if let Outcome::Answer { reply, .. } = outcome
                    && ((!compacted && reply.is_empty()) || reply.len() > MAX_BODY)
                {
                    return Err(INVALID);
                }
            }
            Entry::Trust(record) if record.is_empty() || record.len() > MAX_TRUST => {
                return Err(INVALID);
            }
            Entry::Trust(_) => {}
        }
        Ok(())
    }

    fn append(&mut self, entry: Entry) -> Result<()> {
        self.insert(entry, false)
    }

    fn insert(&mut self, entry: Entry, compacted: bool) -> Result<()> {
        if u64::try_from(self.events.len()).map_err(|_| INVALID)? >= MAX_EVENTS {
            return Err(ErrorCategory::StorageFailure);
        }
        self.check(&entry, compacted)?;
        self.events.push(entry);
        Ok(())
    }
}

impl OperationState<'_> {
    #[must_use]
    pub fn is_pending(&self) -> bool {
        matches!(self.phase, Phase::AwaitingReview | Phase::AwaitingReply)
    }
}

impl Entry {
    pub(crate) fn check_size(&self) -> Result<()> {
        match self {
            Self::Pair(c) if c.label.len() > 128 => Err(INVALID),
            Self::Begin(p) if p.request.len() > MAX_BODY => Err(INVALID),
            Self::Finish(_, Outcome::Answer { reply, .. }) if reply.len() > MAX_BODY => {
                Err(INVALID)
            }
            _ => Ok(()),
        }
    }
}

impl Journal {
    pub(crate) fn apply(&mut self, entry: Entry, now: u64) -> Result<bool> {
        if matches!(&entry, Entry::Trust(_))
            || matches!(&entry, Entry::Begin(p) if p.request.is_empty())
            || matches!(&entry, Entry::Finish(_, Outcome::Answer {reply, ..}) if reply.is_empty())
        {
            return Err(INVALID);
        }
        if self.events.contains(&entry) {
            return Ok(false);
        }
        match &entry {
            Entry::Begin(p) if p.deadline <= now.max(self.closed_through) => return Err(STALE),
            Entry::Finish(id, result) => {
                let op = self
                    .operations()
                    .find(|o| o.pending.id == *id)
                    .ok_or(STALE)?;
                let expired = now >= op.pending.deadline;
                if expired != matches!(result, Outcome::Expired) {
                    return Err(STALE);
                }
            }
            _ => {}
        }
        self.append(entry)?;
        if let Err(error) = self.capacity() {
            self.events.pop();
            return Err(error);
        }
        Ok(true)
    }

    pub(crate) fn expire(&mut self, now: u64) -> Result<bool> {
        let due: Vec<_> = self
            .operations()
            .filter(|op| {
                op.is_pending() && (op.pending.deadline <= now || self.timed_out(op.pending.id))
            })
            .map(|op| op.pending.id)
            .collect();
        for id in &due {
            self.append(Entry::Finish(*id, Outcome::Expired))?;
        }
        let closed = self
            .operations()
            .filter(|op| op.pending.incoming && matches!(op.outcome, Some(Outcome::Answer { .. })))
            .map(|op| op.pending.deadline)
            .filter(|deadline| *deadline <= now && *deadline > self.closed_through)
            .max();
        if let Some(deadline) = closed {
            self.closed_through = deadline;
        }
        Ok(!due.is_empty() || closed.is_some())
    }

    /// Returns only previously committed output, with a current trust head and a live deadline.
    /// The caller must check the profile gate and obtain a fresh snapshot before transport.
    ///
    /// # Errors
    /// Refuses a stale trust head, a closed request or an incoming request without an answer.
    fn checked_output(&self, id: RequestId, now: u64) -> Result<(&[u8], &Pending, &Contact)> {
        let op = self
            .operations()
            .find(|o| o.pending.id == id)
            .ok_or(STALE)?;
        let contact = self.contact(op.pending.relationship)?;
        if self.timed_out(id)
            || now.max(self.closed_through) >= op.pending.deadline
            || contact.access != Access::Active
            || contact.head != op.pending.head
        {
            return Err(STALE);
        }
        let packet = match (op.pending.incoming, op.phase, op.outcome) {
            (false, Phase::AwaitingReply, None) => &op.pending.request,
            (true, _, Some(Outcome::Answer { reply, .. })) => reply,
            _ => return Err(STALE),
        };
        if packet.is_empty() {
            return Err(STALE);
        }
        Ok((packet, op.pending, contact.contact))
    }

    #[cfg(test)]
    pub(crate) fn outgoing(&self, id: RequestId, now: u64) -> Result<&[u8]> {
        self.checked_output(id, now).map(|(bytes, _, _)| bytes)
    }
}

#[cfg(test)]
mod tests;
