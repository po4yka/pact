// SPDX-License-Identifier: MPL-2.0

use core::time::Duration;

use pact_types::{ErrorCategory, MonotonicTime, UtcTime};

use crate::{ApprovalRequest, FreshnessProfile};

/// A local reading, never taken from the peer or the capsule.
#[derive(Clone, Copy, Debug)]
pub struct LocalTime {
    /// Wall clock used to check the signed interval.
    pub utc: UtcTime,
    /// Time since boot including sleep.
    pub elapsed: MonotonicTime,
    /// Local boot identity, absent if the platform cannot confirm it.
    pub boot: Option<[u8; 32]>,
}

/// Lifetime of one operation, including time spent in native prompts.
#[derive(Debug)]
pub struct Deadline {
    expires: UtcTime,
    interactive: bool,
    remaining: Duration,
    last: Option<LocalTime>,
}

impl Deadline {
    /// Starts timing before authorization.
    ///
    /// # Errors
    ///
    /// Rejects invalid intervals, missing interactive boot evidence and expiry.
    pub fn start(request: &ApprovalRequest, now: LocalTime) -> Result<Self, ErrorCategory> {
        let interactive = request.freshness == FreshnessProfile::Interactive;
        let limit = if interactive {
            Duration::from_mins(5)
        } else if matches!(
            request.intent,
            crate::Intent::ContactCheck
                | crate::Intent::ClaimConfirmation(_)
                | crate::Intent::DetailsConfirmation(_)
                | crate::Intent::PaymentOpinion(_)
        ) {
            Duration::from_hours(24)
        } else {
            return Err(ErrorCategory::InvalidEvidence);
        };
        let duration = request
            .expires_at
            .since_unix_epoch()
            .checked_sub(request.issued_at.since_unix_epoch())
            .ok_or(ErrorCategory::InvalidEvidence)?;
        if duration.is_zero() || duration > limit {
            return Err(ErrorCategory::InvalidEvidence);
        }
        if now.utc < request.issued_at
            || now.utc >= request.expires_at
            || (interactive && now.boot.is_none())
        {
            return Err(ErrorCategory::StaleState);
        }
        let remaining = request
            .expires_at
            .since_unix_epoch()
            .checked_sub(now.utc.since_unix_epoch())
            .ok_or(ErrorCategory::StaleState)?;
        Ok(Self {
            expires: request.expires_at,
            interactive,
            remaining,
            last: Some(now),
        })
    }

    /// Tracks the earliest certificate or status expiry in the current session.
    ///
    /// # Errors
    ///
    /// Rejects absent boot evidence or a deadline outside the next 24 hours.
    pub fn registration(expires: UtcTime, now: LocalTime) -> Result<Self, ErrorCategory> {
        let remaining = expires
            .since_unix_epoch()
            .checked_sub(now.utc.since_unix_epoch())
            .ok_or(ErrorCategory::StaleState)?;
        if now.boot.is_none() || remaining.is_zero() || remaining > Duration::from_hours(24) {
            return Err(ErrorCategory::StaleState);
        }
        Ok(Self {
            expires,
            interactive: true,
            remaining,
            last: Some(now),
        })
    }

    pub(super) fn tighten(
        &mut self,
        mut signing: Self,
        now: LocalTime,
    ) -> Result<(), ErrorCategory> {
        self.check(now)?;
        if signing.check(now).is_err()
            || signing.expires != self.expires
            || signing.interactive != self.interactive
        {
            self.last = None;
            return Err(ErrorCategory::StaleState);
        }
        self.remaining = self.remaining.min(signing.remaining);
        Ok(())
    }

    /// Reduces the remaining interval after each native callback.
    ///
    /// # Errors
    ///
    /// Returns `StaleState` on expiry or clock failure.
    pub fn check(&mut self, now: LocalTime) -> Result<(), ErrorCategory> {
        let stale = ErrorCategory::StaleState;
        let last = self.last.take().ok_or(stale)?;
        if now.utc < last.utc || now.utc >= self.expires {
            return Err(stale);
        }
        let same_boot = now.boot.is_some() && now.boot == last.boot;
        if self.interactive && !same_boot {
            return Err(stale);
        }
        if same_boot {
            let elapsed = now
                .elapsed
                .since_origin()
                .checked_sub(last.elapsed.since_origin())
                .ok_or(stale)?;
            self.remaining = self.remaining.checked_sub(elapsed).ok_or(stale)?;
            if self.remaining.is_zero() {
                return Err(stale);
            }
        }
        self.remaining = self.remaining.min(
            self.expires
                .since_unix_epoch()
                .checked_sub(now.utc.since_unix_epoch())
                .ok_or(stale)?,
        );
        self.last = Some(now);
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{Intent, request::tests::request};

    fn now(seconds: u64) -> LocalTime {
        LocalTime {
            utc: UtcTime::from_unix_epoch(Duration::from_secs(seconds)),
            elapsed: MonotonicTime::from_origin(Duration::from_secs(seconds)),
            boot: Some([1; 32]),
        }
    }

    #[test]
    fn registration_expires_during_commit_even_if_the_wall_clock_stops() {
        let mut valid = Deadline::registration(now(101).utc, now(100)).unwrap();
        valid.check(now(100)).unwrap();
        assert!(
            valid
                .check(LocalTime {
                    elapsed: now(101).elapsed,
                    ..now(100)
                })
                .is_err()
        );
        assert!(valid.check(now(100)).is_err());
    }

    #[test]
    fn binding_does_not_reset_the_last_authorization_clock() {
        let mut signing = Deadline::registration(now(200).utc, now(100)).unwrap();
        signing.check(now(160)).unwrap();
        let mut bound = Deadline::registration(now(200).utc, now(100)).unwrap();
        assert!(bound.tighten(signing, now(150)).is_err());
        assert!(bound.check(now(165)).is_err());
    }

    #[test]
    fn request_window_rejects_future_issue_overlong_lifetimes_and_expiry() {
        let mut req = request(Intent::ContactCheck);
        req.issued_at = now(100).utc;
        req.expires_at = now(401).utc;
        assert!(Deadline::start(&req, now(100)).is_err());
        req.expires_at = now(400).utc;
        assert!(Deadline::start(&req, now(99)).is_err());
        assert!(Deadline::start(&req, now(400)).is_err());
        assert!(
            Deadline::start(
                &req,
                LocalTime {
                    boot: None,
                    ..now(100)
                }
            )
            .is_err()
        );
        let mut deadline = Deadline::start(&req, now(399)).unwrap();
        assert!(
            deadline
                .check(LocalTime {
                    elapsed: now(400).elapsed,
                    ..now(399)
                })
                .is_err()
        );
    }

    #[test]
    fn proposals_and_call_checks_require_an_interactive_deadline() {
        let target = crate::DeviceTarget {
            device: pact_types::DeviceId::from_bytes([1; 32]),
            bundle: pact_types::KeyBundleHash::from_bytes([2; 64]),
        };
        for intent in [
            Intent::DeviceAdmission(target),
            Intent::DeviceRevocation(target),
            Intent::CallCheck(crate::CallChannel::Voice),
        ] {
            let mut req = request(intent);
            let current = now(1_800_000_000);
            assert!(Deadline::start(&req, current).is_ok());
            req.freshness = FreshnessProfile::Deferred;
            assert!(matches!(
                Deadline::start(&req, current),
                Err(ErrorCategory::InvalidEvidence)
            ));
        }
    }

    #[test]
    fn details_and_opinions_can_use_the_deferred_deadline() {
        for intent in [
            Intent::DetailsConfirmation(crate::request::tests::phone()),
            Intent::PaymentOpinion(crate::request::tests::opinion()),
        ] {
            let mut req = request(intent);
            req.freshness = FreshnessProfile::Deferred;
            req.issued_at = now(100).utc;
            req.expires_at = now(86_500).utc;
            assert!(Deadline::start(&req, now(100)).is_ok());
        }
    }

    #[test]
    fn deferred_window_survives_reboot_but_never_a_wall_clock_rollback() {
        let mut req = request(Intent::ContactCheck);
        req.freshness = FreshnessProfile::Deferred;
        req.issued_at = now(100).utc;
        req.expires_at = now(86_501).utc;
        assert!(Deadline::start(&req, now(100)).is_err());
        req.expires_at = now(86_500).utc;
        let mut deadline = Deadline::start(&req, now(100)).unwrap();
        let restarted = LocalTime {
            boot: Some([2; 32]),
            elapsed: now(0).elapsed,
            ..now(800)
        };
        assert_eq!(deadline.check(restarted), Ok(()));
        assert!(
            deadline
                .check(LocalTime {
                    utc: now(799).utc,
                    ..restarted
                })
                .is_err()
        );
        assert!(deadline.check(restarted).is_err());
    }
}
