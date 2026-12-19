// SPDX-License-Identifier: MPL-2.0

//! Assisted replacement. The recovered card never supplies a key for a new pairing.

use super::restored;
use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, capsule,
    error::Result,
    identity::Card,
    journal::Journal,
    pairing::fingerprint,
};

/// Recovery progress for an imported archive. Never a source of signing authority.
#[derive(uniffi::Record)]
pub struct TrialReplacement {
    /// The public identity that exported this archive.
    pub source_id: String,
    /// The name on the archived card.
    pub source_name: String,
    /// The new local fingerprint to compare at the next pairing.
    pub replacement_id: String,
    /// Remaining historical contacts. Blocked devices are not suggested.
    pub remaining_ids: Vec<String>,
}

fn cards(journal: &Journal) -> Result<Option<(Card, Card)>> {
    let Some(source) = restored(journal)?.source else {
        return Ok(None);
    };
    let current = Card::read(&journal.profile.as_ref().ok_or(Stale)?.card)?;
    if source.device == current.device || source.shares_signing_key(&current) {
        return Err(Rejected);
    }
    Ok(Some((source, current)))
}

pub(super) fn check_replacement(journal: &Journal) -> Result<()> {
    cards(journal).map(drop)
}

#[uniffi::export]
impl TrialExchange {
    /// Returns no plan for an older archive without its exporting card.
    ///
    /// # Errors
    /// Fails on invalid records or a closed session.
    pub fn replacement_plan(&self) -> Result<Option<TrialReplacement>> {
        self.run(|s| {
            let Some((source, current)) = cards(&s.journal)? else {
                return Ok(None);
            };
            let remaining_ids = restored(&s.journal)?
                .display()?
                .contacts
                .into_iter()
                .filter(|c| {
                    !c.revoked
                        && !s
                            .journal
                            .pins
                            .iter()
                            .any(|p| fingerprint(p.device.as_bytes()) == c.device_id)
                })
                .map(|c| c.device_id)
                .collect();
            Ok(Some(TrialReplacement {
                source_id: fingerprint(source.device.as_bytes()),
                source_name: source.name.as_str().to_owned(),
                replacement_id: fingerprint(current.device.as_bytes()),
                remaining_ids,
            }))
        })
    }

    /// Checks the separately kept self-revocation against the archived public
    /// card. The caller may share the original file with the old contacts.
    /// This check cannot block a local device or confirm remote delivery.
    ///
    /// # Errors
    /// Fails if the archive lacks the old card or the session has expired.
    pub fn check_lost_device(&self, event: Vec<u8>) -> Result<bool> {
        self.run(move |s| {
            let (source, _) = cards(&s.journal)?.ok_or(Stale)?;
            if event.len() > 8192 {
                return Ok(false);
            }
            let Ok(sig) = capsule::parse(&event) else {
                return Ok(false);
            };
            Ok(sig.evidence.is_none()
                && source
                    .authority()?
                    .check_revocation(sig.message, sig.classic, sig.quantum)
                    .is_ok())
        })
    }
}
