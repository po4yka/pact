// SPDX-License-Identifier: MPL-2.0

//! The journal retains the signed UTC limit and time already spent on each boot.

use crate::{
    TrialError::{Rejected, Unavailable},
    TrialExchange, TrialPayment, TrialReviewTerms,
    error::Result,
    exchange::guard,
};
use pact_codec::{Reader, Writer};
use pact_protocol::{ApprovalRequest, FreshnessProfile};
use pact_trust::Reading;
use std::time::Duration;

pub(crate) const MAX_DELAY: Duration = Duration::from_hours(24);

/// A stored clock reading moves only in steps of this size, so that a read of
/// the journal does not write it. A clock that goes back by less than one step
/// is not seen (ADR-045).
pub(crate) const CLOCK_STEP: u64 = 60_000;

/// Whether the stored reading must move to the new one.
pub(crate) const fn clock_moved(last: u64, now: u64) -> bool {
    now.saturating_sub(last) >= CLOCK_STEP
}

pub(crate) fn reading_moved(last: Reading, now: Reading) -> bool {
    last.boot != now.boot
        || clock_moved(last.utc, now.utc)
        || clock_moved(last.elapsed, now.elapsed)
}

#[uniffi::export]
impl TrialExchange {
    /// Asks a saved contact for a check with a signed deadline of 24 hours.
    ///
    /// # Errors
    ///
    /// Requires a persistent exchange and an available contact. The errors
    /// of signing and committing a request match those of `request`.
    pub fn request_deferred(&self) -> Result<Vec<u8>> {
        self.deferred(&TrialReviewTerms::ContactCheck)
    }

    /// Asks a saved contact to confirm a payment within 24 hours.
    ///
    /// # Errors
    ///
    /// Rejects invalid terms before authorization. Other failures match
    /// those of `request_deferred`.
    pub fn request_payment_deferred(&self, payment: TrialPayment) -> Result<Vec<u8>> {
        guard(|| {
            self.check()?;
            payment.claim()?;
            self.deferred(&TrialReviewTerms::ClaimConfirmation { payment })
        })
    }
}

impl TrialExchange {
    pub(crate) fn deferred(&self, terms: &TrialReviewTerms) -> Result<Vec<u8>> {
        self.check()?;
        if self.store.is_none() {
            return Err(Unavailable);
        }
        self.run(|s| s.request_with_profile(self, terms, FreshnessProfile::Deferred))
    }
}

#[derive(Clone, Copy)]
pub(crate) struct Window {
    pub(crate) start: Reading,
    last: Reading,
    expires: u64,
    remaining: Option<u64>,
}

impl Window {
    pub(crate) fn new(start: Reading, request: &ApprovalRequest) -> Result<Self> {
        let expires = u64::try_from(request.expires_at.since_unix_epoch().as_millis())
            .map_err(|_| Rejected)?;
        let remaining = match request.freshness {
            FreshnessProfile::Interactive => None,
            FreshnessProfile::Deferred => Some(expires.checked_sub(start.utc).ok_or(Rejected)?),
        };
        Ok(Self {
            start,
            last: start,
            expires,
            remaining,
        })
    }

    pub(crate) fn matches(self, request: &ApprovalRequest) -> Result<bool> {
        let signed = Self::new(self.start, request)?;
        Ok(
            signed.expires == self.expires
                && signed.remaining.is_some() == self.remaining.is_some(),
        )
    }

    /// Checks the deadline. Keeps the new reading only after a clock step.
    pub(crate) fn advance(self, now: Reading) -> Option<Self> {
        let next = self.at(now)?;
        Some(if reading_moved(self.last, now) {
            next
        } else {
            self
        })
    }

    fn at(mut self, now: Reading) -> Option<Self> {
        if let Some(remaining) = self.remaining {
            if now.utc < self.last.utc {
                return None;
            }
            let elapsed = if now.boot == self.last.boot {
                now.elapsed.checked_sub(self.last.elapsed)?
            } else {
                0
            };
            let left = remaining
                .checked_sub(elapsed)?
                .min(self.expires.checked_sub(now.utc)?);
            if left == 0 {
                return None;
            }
            self.remaining = Some(left);
        } else if !self.start.permits(now, self.expires) || !self.last.permits(now, self.expires) {
            return None;
        }
        self.last = now;
        Some(self)
    }

    pub(crate) fn read(r: &mut Reader<'_>, deferred: bool) -> Result<Self> {
        let start = Reading {
            utc: r.uint()?,
            elapsed: r.uint()?,
            boot: r.fixed()?,
        };
        let last = Reading {
            utc: r.uint()?,
            elapsed: r.uint()?,
            boot: if deferred { r.fixed()? } else { start.boot },
        };
        let expires = r.uint()?;
        let budget = expires.checked_sub(start.utc).ok_or(Rejected)?;
        if Duration::from_millis(budget) > MAX_DELAY {
            return Err(Rejected);
        }
        let initial = Self {
            start,
            last: start,
            expires,
            remaining: deferred.then_some(budget),
        };
        let mut window = initial.at(last).ok_or(Rejected)?;
        if let Some(limit) = window.remaining {
            let remaining = r.uint()?;
            if remaining == 0 || remaining > limit {
                return Err(Rejected);
            }
            window.remaining = Some(remaining);
        }
        Ok(window)
    }

    /// Returns the current size of the two variable clock fields for the journal reserve.
    pub(crate) fn write(self, w: &mut Writer) -> Result<usize> {
        w.array(if self.remaining.is_some() { 11 } else { 9 })?;
        w.uint(self.start.utc)?;
        w.uint(self.start.elapsed)?;
        w.bytes(&self.start.boot)?;
        let before = w.byte_count();
        w.uint(self.last.utc)?;
        w.uint(self.last.elapsed)?;
        let size = w.byte_count().saturating_sub(before);
        if self.remaining.is_some() {
            w.bytes(&self.last.boot)?;
        }
        w.uint(self.expires)?;
        if let Some(remaining) = self.remaining {
            w.uint(remaining)?;
        }
        Ok(size)
    }
}
