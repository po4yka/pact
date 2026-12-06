// SPDX-License-Identifier: MPL-2.0

use super::{ErrorCategory, Index, PayloadHash, Result, Vault};
use crate::{TrialPolicy, TrialResult, quorum::History};
use pact_types::Route;

const STALE: ErrorCategory = ErrorCategory::StaleState;

impl Vault {
    /// Pins the compared initial policy once per recipient generation.
    ///
    /// # Errors
    ///
    /// Rejects a repeated setup, stale generation or incomplete commit.
    pub fn pin_quorum(
        &self,
        generation: u64,
        pins: TrialPolicy,
        entries: &[(Route, crate::Side, &[u8])],
    ) -> Result<()> {
        if entries.len() > 3 {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let token = *pins.head(false)?.as_bytes();
        self.perform(PayloadHash::from_bytes(token), false, true, |op, lease| {
            let (_, mut snapshot, dek) = op.authenticated(lease, false)?;
            let mut index = snapshot.index()?;
            if generation != index.current.generation
                || snapshot
                    .trial_history()?
                    .is_some_and(|h| h.generation >= generation)
            {
                return Err(STALE);
            }
            for (route, side, public) in entries {
                index.register(*route, *side, public)?;
            }
            snapshot.set_history(&History {
                generation,
                pins,
                vote: None,
                event: None,
                conflict: None,
            })?;
            Ok((op.persist(lease, &dek, snapshot, &index)?, ()))
        })
        .map(|_| ())
    }

    fn quorum<T>(
        &self,
        pins: &TrialPolicy,
        event: [u8; 64],
        change: impl FnOnce(&Index, &mut History) -> Result<(bool, T)>,
    ) -> Result<T> {
        self.perform(PayloadHash::from_bytes(event), false, true, |op, lease| {
            let (_, mut snapshot, dek) = op.authenticated(lease, false)?;
            let index = snapshot.index()?;
            let mut record = snapshot.trial_history()?.ok_or(STALE)?;
            if record.generation != index.current.generation || record.pins != *pins {
                return Err(STALE);
            }
            let (write, result) = change(&index, &mut record)?;
            if write {
                snapshot.set_history(&record)?;
                snapshot = op.persist(lease, &dek, snapshot, &index)?;
            }
            Ok((snapshot, result))
        })
        .map(|(_, result)| result)
    }

    /// Reserves one local vote before either signing prompt.
    ///
    /// # Errors
    ///
    /// Rejects another vote, a completed trial or a stale binding.
    pub fn reserve_trial_vote(&self, pins: &TrialPolicy, event: [u8; 64]) -> Result<()> {
        self.quorum(pins, event, |_, h| {
            if h.vote.is_some() || h.event.is_some() {
                return Err(STALE);
            }
            h.vote = Some(event);
            Ok((true, ()))
        })
    }

    /// Applies the verified transition once, or records a conflicting event.
    /// The Stage B verifier checks the full quorum before this call.
    ///
    /// # Errors
    ///
    /// Rejects changed pins, a different local vote or an incomplete write.
    pub fn apply_trial_event(&self, pins: &TrialPolicy, event: [u8; 64]) -> Result<TrialResult> {
        self.quorum(pins, event, |_, h| {
            if h.conflict.is_some() {
                return Ok((false, TrialResult::Conflict));
            }
            if let Some(previous) = h.event {
                if previous == event {
                    return Ok((false, TrialResult::Duplicate));
                }
                h.conflict = Some(event);
                return Ok((true, TrialResult::Conflict));
            }
            if h.vote.is_some_and(|vote| vote != event) {
                return Err(STALE);
            }
            h.event = Some(event);
            Ok((true, TrialResult::Applied))
        })
    }

    /// Rechecks the committed vote or full event and its outbound route.
    ///
    /// # Errors
    ///
    /// Rejects a superseded vote, conflict, changed route or stale generation.
    pub fn check_trial_export(
        &self,
        pins: &TrialPolicy,
        event: [u8; 64],
        vote: bool,
        route: &Route,
    ) -> Result<()> {
        self.quorum(pins, event, |index, h| {
            index.outgoing(route)?;
            if h.conflict.is_some()
                || if vote {
                    h.event.is_some() || h.vote != Some(event)
                } else {
                    h.event != Some(event)
                }
            {
                return Err(STALE);
            }
            Ok((false, ()))
        })
    }
}
