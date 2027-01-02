// SPDX-License-Identifier: MPL-2.0

//! The wait of ADR-053 before a remote contact can use more than contact
//! checks, and the request types that each saved contact can use.

use crate::{
    TrialError::{NotOpen, Rejected},
    TrialExchange, TrialIntentKind,
    deferred::clock_moved,
    error::Result,
    journal::{Journal, Pin, reading},
    meeting,
    signer::local_time,
};
use pact_trust::Reading;

/// The wait from the acceptance of a remote contact.
pub(crate) const WAIT_MILLIS: u64 = 24 * 60 * 60 * 1000;
const CONTACT_CHECK: u64 = 1;
/// The intent types that open for a remote contact after the wait. The trial
/// does not offer `call_check`.
const AFTER_WAIT: [u64; 3] = [2, 8, 9];
/// The other intent types of a contact without a pinned policy.
const UNPINNED: [u64; 6] = [2, 3, 4, 5, 8, 9];

/// The local clock of one acceptance. The UTC time of the acceptance is
/// `TrialRemoteVerification::verified_millis`.
#[derive(Clone, Copy)]
pub(crate) struct Wait {
    pub(crate) elapsed: u64,
    pub(crate) boot: [u8; 32],
    /// The latest UTC reading of the wait.
    pub(crate) last: u64,
}

impl Wait {
    /// Returns the earliest time at which the wait can end, or nothing after
    /// its end. In the boot of the acceptance, the UTC clock and the elapsed
    /// time must both reach the end. After a restart only UTC is available.
    pub(crate) fn opens(&self, accepted: u64, now: Reading) -> Option<u64> {
        let mut opens = accepted.saturating_add(WAIT_MILLIS).max(self.last);
        if now.boot == self.boot {
            let end = self.elapsed.saturating_add(WAIT_MILLIS);
            let left = end.saturating_sub(now.elapsed);
            opens = opens.max(now.utc.saturating_add(left));
        }
        (now.utc < opens).then_some(opens)
    }

    /// Keeps the latest clock step of a running wait, so that an earlier clock
    /// keeps the wait closed.
    pub(crate) fn advance(&mut self, accepted: u64, now: Reading) {
        if self.opens(accepted, now).is_some() && clock_moved(self.last, now.utc) {
            self.last = now.utc;
        }
    }
}

/// What a saved contact can ask and answer on this phone now.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialRequestAccess {
    /// The request types that work now.
    pub kinds: Vec<TrialIntentKind>,
    /// For a remote contact in its wait: the time when more types open, in
    /// UTC milliseconds.
    pub opens_millis: Option<u64>,
}

impl Journal {
    /// Refuses a request type that a remote contact cannot use now. A contact
    /// from a pairing in person or from a linked phone has no wait.
    pub(crate) fn check_remote(&self, id: &[u8], intent: u64, now: Reading) -> Result<()> {
        let pin = self.active(id)?;
        let Some(check) = &pin.remote else {
            return Ok(());
        };
        if intent == CONTACT_CHECK {
            return Ok(());
        }
        if !AFTER_WAIT.contains(&intent) {
            return Err(Rejected);
        }
        let wait = pin.wait.as_ref().ok_or(Rejected)?;
        match wait.opens(check.verified_millis, now) {
            None => Ok(()),
            Some(opens_millis) => Err(NotOpen { opens_millis }),
        }
    }

    pub(crate) fn access(&self, pin: &Pin, now: Reading) -> Result<TrialRequestAccess> {
        let mut intents = Vec::new();
        let mut opens_millis = None;
        let local = self.local_card()?.device;
        if !pin.rotation.blocked() && self.check_operation(local, pin.device, true).is_ok() {
            if let Some(check) = &pin.remote {
                intents.push(CONTACT_CHECK);
                if let Some(wait) = &pin.wait {
                    opens_millis = wait.opens(check.verified_millis, now);
                    if opens_millis.is_none() {
                        intents.extend(AFTER_WAIT);
                    }
                }
            } else if let Some(met) = &pin.met {
                intents.extend_from_slice(met.policy.intents());
            } else {
                intents.push(CONTACT_CHECK);
                intents.extend(UNPINNED);
            }
            if self.check_operation(local, pin.device, false).is_err() {
                intents.retain(|intent| *intent == CONTACT_CHECK);
                opens_millis = None;
            }
        }
        Ok(TrialRequestAccess {
            kinds: intents
                .into_iter()
                .map(meeting::kind)
                .collect::<Result<_>>()?,
            opens_millis,
        })
    }
}

#[uniffi::export]
impl TrialExchange {
    /// Returns the request types of a saved contact and the end of its wait.
    ///
    /// # Errors
    ///
    /// Rejects an unknown or revoked contact and an unavailable clock.
    pub fn request_access(&self, relationship_id: Vec<u8>) -> Result<TrialRequestAccess> {
        self.run(move |s| {
            let now = reading(local_time(self)?)?;
            let pin = s.journal.active(&relationship_id)?;
            s.journal.access(pin, now)
        })
    }
}
