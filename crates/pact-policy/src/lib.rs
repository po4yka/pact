// SPDX-License-Identifier: MPL-2.0

//! Recipient key access during rotation and emergency withdrawal
//! (`docs/RECIPIENT-KEY-LIFECYCLE.md`).

#![forbid(unsafe_code)]
#![deny(missing_docs)]

use core::time::Duration;

/// The permitted uses of one key, subject to all other policy checks.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum RecipientKeyAccess {
    /// Seal, open and release stored capsules.
    Current,
    /// Only open incoming capsules.
    ReceiveOnly,
    /// Reject all use and delivery under this key.
    Closed,
}

/// One monotonic platform reading, including elapsed time during suspend.
/// The platform supplies the identity of the current boot with each reading.
pub struct BootReading<B> {
    /// A stable local identifier that changes at reboot.
    pub boot: B,
    /// The time since the monotonic origin for this boot.
    pub elapsed: Duration,
}

enum Phase<B> {
    Current,
    ReceiveOnly {
        cutover: BootReading<B>,
        last: Duration,
    },
    Closed,
}

/// The Rust policy for one recipient key. The phase and clock evidence
/// belong to the same durable record as the key generation.
pub struct RecipientKeyPolicy<B> {
    phase: Phase<B>,
}

impl<B: Eq> RecipientKeyPolicy<B> {
    /// Creates the policy for a newly activated key generation.
    #[must_use]
    pub const fn for_new_key() -> Self {
        Self {
            phase: Phase::Current,
        }
    }

    /// Records the first planned cutover. Subsequent events can shorten
    /// the overlap when the clock check fails but cannot change its origin.
    pub fn retire(&mut self, clock: Option<BootReading<B>>) {
        if matches!(self.phase, Phase::Current) {
            self.phase = match clock {
                Some(cutover) => Phase::ReceiveOnly {
                    last: cutover.elapsed,
                    cutover,
                },
                None => Phase::Closed,
            };
        } else {
            let _ = self.access(clock.as_ref());
        }
    }

    /// Disables this generation immediately after compromise, revocation or withdrawal.
    pub fn close(&mut self) {
        self.phase = Phase::Closed;
    }

    /// Checks access just before use. Supply `None` if the platform cannot
    /// establish the current boot or monotonic time. The operation must
    /// durably commit the resulting clock evidence and phase before release.
    #[must_use]
    pub fn access(&mut self, clock: Option<&BootReading<B>>) -> RecipientKeyAccess {
        match &mut self.phase {
            Phase::Current => return RecipientKeyAccess::Current,
            Phase::Closed => return RecipientKeyAccess::Closed,
            Phase::ReceiveOnly { cutover, last } => {
                if let Some(now) = clock
                    && now.boot == cutover.boot
                    && now.elapsed >= *last
                    && now.elapsed.saturating_sub(cutover.elapsed) < Duration::from_hours(24)
                {
                    *last = now.elapsed;
                    return RecipientKeyAccess::ReceiveOnly;
                }
            }
        }
        self.close();
        RecipientKeyAccess::Closed
    }
}

#[cfg(test)]
mod tests;
