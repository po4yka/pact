// SPDX-License-Identifier: MPL-2.0

use super::{Entry, INVALID, Journal, MAX_EVENTS, OperationState, Outcome, Pending, Result, STALE};
use crate::BootTime;
use pact_codec::{Reader, Writer};
use pact_types::RequestId;

/// Local continuity rule selected by the validated request profile.
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Timing {
    /// A short request needs continuous evidence of the same boot.
    Interactive,
    /// The wall deadline remains binding across a reboot.
    Deferred,
}

impl Timing {
    fn limit(self) -> u64 {
        match self {
            Self::Interactive => 300_000,
            Self::Deferred => 86_400_000,
        }
    }
}

/// Compare platform readings for rollback. The caller can only shorten the deadline.
#[derive(Clone, Copy)]
pub(crate) struct Observation {
    pub wall: u64,
    pub lower_bound: u64,
    pub boot: Option<BootTime>,
}

impl Observation {
    pub(crate) fn now(self) -> u64 {
        self.wall.max(self.lower_bound)
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) struct Checkpoint {
    id: RequestId,
    timing: Timing,
    wall: u64,
    boot: BootTime,
    remaining: u64,
}

impl Checkpoint {
    fn update(&mut self, wall: u64, boot: BootTime) {
        let elapsed = if self.boot.boot == boot.boot {
            boot.millis.checked_sub(self.boot.millis)
        } else if self.timing == Timing::Deferred {
            wall.checked_sub(self.wall).map(|s| s.saturating_mul(1000))
        } else {
            None
        };
        if wall < self.wall || elapsed.is_none() {
            self.remaining = 0;
            return;
        }
        self.remaining = self.remaining.saturating_sub(elapsed.unwrap_or_default());
        self.wall = wall;
        self.boot = boot;
    }

    fn write(self, w: &mut Writer) -> Result<()> {
        w.array(6)?;
        w.bytes(self.id.as_bytes())?;
        w.uint(u64::from(self.timing == Timing::Deferred))?;
        w.bytes(&self.wall.to_be_bytes())?;
        w.bytes(&self.boot.boot)?;
        w.bytes(&self.boot.millis.to_be_bytes())?;
        w.bytes(&self.remaining.to_be_bytes())
    }

    fn read(r: &mut Reader<'_>) -> Result<Self> {
        r.array(6)?;
        let id = RequestId::from_bytes(r.fixed()?);
        let timing = match r.uint()? {
            0 => Timing::Interactive,
            1 => Timing::Deferred,
            _ => return Err(INVALID),
        };
        let wall = u64::from_be_bytes(r.fixed()?);
        let boot = BootTime {
            boot: r.fixed()?,
            millis: u64::from_be_bytes(r.fixed()?),
        };
        let remaining = u64::from_be_bytes(r.fixed()?);
        if remaining > timing.limit() || boot.boot == [0; 32] {
            return Err(INVALID);
        }
        Ok(Self {
            id,
            timing,
            wall,
            boot,
            remaining,
        })
    }
}

impl Journal {
    pub(crate) fn timed(&self) -> bool {
        !self.clocks.is_empty()
    }

    pub(crate) fn begin_timed(
        &mut self,
        pending: Pending,
        timing: Timing,
        time: Observation,
    ) -> Result<bool> {
        if pending.request.is_empty() {
            return Err(INVALID);
        }
        let id = pending.id;
        let remaining = pending
            .deadline
            .saturating_sub(time.now())
            .saturating_mul(1000);
        let event = Entry::Begin(pending);
        if self.events.contains(&event) {
            return if self.clocks.iter().any(|c| c.id == id && c.timing == timing) {
                Ok(false)
            } else {
                Err(STALE)
            };
        }
        if remaining == 0 || remaining > timing.limit() {
            return Err(STALE);
        }
        let boot = time.boot.filter(|t| t.boot != [0; 32]).ok_or(STALE)?;
        self.clocks.push(Checkpoint {
            id,
            timing,
            wall: time.wall,
            boot,
            remaining,
        });
        let change = self.apply(event, time.now());
        if change.is_err() {
            self.clocks.pop();
        }
        change
    }

    pub(super) fn timed_out(&self, id: RequestId) -> bool {
        self.clocks.iter().any(|c| c.id == id && c.remaining == 0)
    }

    pub(crate) fn observe(&mut self, time: Observation, save_progress: bool) -> Result<bool> {
        let now = time.now();
        if !self.timed() {
            return self.expire(now);
        }
        let mut changed = false;
        let live: Vec<_> = self
            .operations()
            .filter(|op| self.live(op))
            .map(|op| (op.pending.id, op.pending.deadline))
            .collect();
        for checkpoint in &mut self.clocks {
            if checkpoint.remaining == 0 {
                continue;
            }
            let Some((_, deadline)) = live.iter().find(|(id, _)| *id == checkpoint.id) else {
                continue;
            };
            let mut next = *checkpoint;
            match time.boot {
                Some(current) if current.boot != [0; 32] => next.update(time.wall, current),
                _ => next.remaining = 0,
            }
            next.remaining = next
                .remaining
                .min(deadline.saturating_sub(now).saturating_mul(1000));
            if (save_progress || next.remaining == 0) && next != *checkpoint {
                *checkpoint = next;
                changed = true;
            }
        }
        let expired = self.expire(now)?;
        Ok(changed || expired)
    }

    fn live(&self, op: &OperationState<'_>) -> bool {
        op.is_pending()
            || (op.pending.incoming
                && op.pending.deadline > self.closed_through
                && matches!(op.outcome, Some(Outcome::Answer { .. })))
    }

    pub(super) fn write_clocks(&self, w: &mut Writer) -> Result<()> {
        w.array(u64::try_from(self.clocks.len()).map_err(|_| INVALID)?)?;
        for checkpoint in &self.clocks {
            checkpoint.write(w)?;
        }
        Ok(())
    }

    pub(super) fn read_clocks(&mut self, r: &mut Reader<'_>) -> Result<()> {
        let count = r.array_in(1..=MAX_EVENTS)?;
        let mut operations = self.operations();
        let mut clocks = Vec::new();
        for _ in 0..count {
            let c = Checkpoint::read(r)?;
            let op = operations.find(|op| op.pending.id == c.id).ok_or(INVALID)?;
            if (c.remaining == 0 && op.is_pending())
                || c.remaining
                    > op.pending
                        .deadline
                        .saturating_sub(c.wall)
                        .saturating_mul(1000)
            {
                return Err(INVALID);
            }
            clocks.push(c);
        }
        drop(operations);
        self.clocks = clocks;
        Ok(())
    }
}
