// SPDX-License-Identifier: MPL-2.0

use super::{
    Access, Entry, ErrorCategory, INVALID, Journal, MAX_BODY, MAX_EVENTS, OperationState, Outcome,
    Result,
};
use crate::snapshot::journal::CAPACITY;
use zeroize::Zeroize;

/// Local retention after the last possible delivery deadline.
pub const RETENTION_DAYS: u32 = 90;

/// The reserves protect an answer per open request. They also protect a suspension, a short trust record about it and a revocation per active pin, and a revocation per suspended pin. Thus a full journal can still suspend or end each relationship.
pub struct Capacity {
    pub events: u32,
    pub event_limit: u32,
    pub reserved_events: u32,
    pub bytes: u32,
    pub byte_limit: u32,
    pub reserved_bytes: u32,
    pub removable_bytes: u32,
    pub near_limit: bool,
}

impl OperationState<'_> {
    fn removable(&self, journal: &Journal) -> bool {
        let live_reply = self.pending.incoming
            && matches!(self.outcome, Some(Outcome::Answer { .. }))
            && self.pending.deadline > journal.closed_through
            && !journal.timed_out(self.pending.id);
        !self.pending.request.is_empty() && !self.is_pending() && !live_reply
    }

    fn removable_bytes(&self) -> usize {
        let reply = match self.outcome {
            Some(Outcome::Answer { reply, .. }) => reply.len(),
            _ => 0,
        };
        self.pending.request.len().saturating_add(reply)
    }
}

fn count(n: usize) -> Result<u32> {
    u32::try_from(n).map_err(|_| INVALID)
}

impl Journal {
    pub(crate) fn capacity(&self) -> Result<Capacity> {
        let pending = self.operations().filter(OperationState::is_pending).count();
        let losses = self
            .contacts()
            .map(|c| match c.access {
                Access::Active => 3,
                Access::Suspended => 1,
                Access::Revoked => 0,
            })
            .fold(0usize, usize::saturating_add);
        let reserve = pending
            .saturating_mul(MAX_BODY + 64)
            .saturating_add(losses.saturating_mul(176))
            .saturating_add(if self.extended() { 0 } else { 9 });
        let bytes = self.encode()?.len();
        let events = self.events.len();
        let reserved_events = pending.saturating_add(losses);
        let total_bytes = bytes.saturating_add(reserve);
        let total_events =
            u64::try_from(events.saturating_add(reserved_events)).map_err(|_| INVALID)?;
        if total_bytes > CAPACITY || total_events > MAX_EVENTS {
            return Err(ErrorCategory::StorageFailure);
        }
        let removable = self
            .operations()
            .filter(|op| op.removable(self))
            .fold(0usize, |n, op| n.saturating_add(op.removable_bytes()));
        Ok(Capacity {
            events: count(events)?,
            event_limit: u32::try_from(MAX_EVENTS).map_err(|_| INVALID)?,
            reserved_events: count(reserved_events)?,
            bytes: count(bytes)?,
            byte_limit: count(CAPACITY)?,
            reserved_bytes: count(reserve)?,
            removable_bytes: count(removable)?,
            near_limit: total_bytes.saturating_mul(10) >= CAPACITY.saturating_mul(9)
                || total_events.saturating_mul(10) >= MAX_EVENTS.saturating_mul(9),
        })
    }

    pub(super) fn compacted(&self) -> bool {
        self.events
            .iter()
            .any(|e| matches!(e, Entry::Begin(p) if p.request.is_empty()))
    }

    pub(super) fn extended(&self) -> bool {
        self.closed_through != 0 || self.compacted() || self.timed()
    }

    pub(super) fn validate_bodies(&self) -> Result<()> {
        for op in self.operations() {
            let removed = op.pending.request.is_empty();
            if removed && op.is_pending() {
                return Err(INVALID);
            }
            if let Some(Outcome::Answer { reply, .. }) = op.outcome
                && (removed != reply.is_empty()
                    || (removed
                        && op.pending.incoming
                        && op.pending.deadline > self.closed_through
                        && !self.timed_out(op.pending.id)))
            {
                return Err(INVALID);
            }
        }
        Ok(())
    }

    pub(crate) fn prune(&mut self, now: u64, manual: bool) -> bool {
        let lifetime = u64::from(RETENTION_DAYS).saturating_mul(86_400);
        let ids: Vec<_> = self
            .operations()
            .filter(|op| {
                op.removable(self)
                    && (manual || now.saturating_sub(op.pending.deadline) >= lifetime)
            })
            .map(|op| op.pending.id)
            .collect();
        if ids.is_empty() {
            return false;
        }
        for event in &mut self.events {
            match event {
                Entry::Begin(p) if ids.contains(&p.id) => p.request.zeroize(),
                Entry::Finish(id, Outcome::Answer { reply, .. }) if ids.contains(id) => {
                    reply.zeroize();
                }
                _ => {}
            }
        }
        true
    }
}
