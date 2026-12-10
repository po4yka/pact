// SPDX-License-Identifier: MPL-2.0

//! Local operations for the separately built single-contact trial.

use super::{
    ErrorCategory, Index, PayloadHash, Result, Route, SecretBytes, Side, Vault, VaultLease,
    Zeroizing, digest,
};

impl Vault {
    /// Reports permanent retirement of this handle without opening storage.
    #[must_use]
    pub fn trial_retired(&self) -> bool {
        self.closed.load(std::sync::atomic::Ordering::Acquire)
    }

    /// Opens the isolated Stage B vault for a new, unrelated session.
    /// A new pairing never inherits a key, route or overlap from the old pairing.
    ///
    /// # Errors
    ///
    /// Rejects unrecognized state and failed authorization or cleanup.
    pub fn start_trial(&self) -> Result<(u64, Vec<u8>)> {
        if VaultLease::acquire(&self.directory)?.exists(false)? {
            self.unlock()?;
            self.perform(
                PayloadHash::from_bytes(digest(b"new-test-pair")),
                false,
                true,
                |op, lease| {
                    let (_, snapshot, dek) = op.authenticated(lease, false)?;
                    if snapshot.admission()?.is_some() {
                        return Err(ErrorCategory::StaleState);
                    }
                    let rotated = op.rotate_recipient(lease, &dek, snapshot)?;
                    let key = rotated.index()?.current;
                    let clean = op.persist(lease, &dek, rotated, &Index::initial(key))?;
                    op.delete(key.opposite())
                        .map_err(|_| ErrorCategory::OutcomeUnknown)?;
                    Ok((clean, ()))
                },
            )?;
        } else {
            self.create()?;
        }
        self.recipient_public()
    }

    /// Opens a pairing or possession challenge with the current protected key only.
    /// The Rust caller supplies the expected generation and verifies the transcript.
    ///
    /// # Errors
    ///
    /// Rejects changed generations, invalid slots, cancellation or decryption errors.
    pub fn open_trial_challenge(
        &self,
        generation: u64,
        packet: &[u8],
        open: impl FnOnce(&SecretBytes) -> Result<Zeroizing<Vec<u8>>>,
    ) -> Result<Zeroizing<Vec<u8>>> {
        self.perform(
            PayloadHash::from_bytes(digest(packet)),
            false,
            false,
            |op, lease| {
                let (_, snapshot, _) = op.authenticated(lease, false)?;
                let key = snapshot.index()?.current;
                if key.generation != generation {
                    return Err(ErrorCategory::StaleState);
                }
                let seed = op.required(key.slot())?;
                key.verify(&seed)?;
                let result = op.callback(|| open(&seed))?;
                Ok((snapshot, result))
            },
        )
        .map(|(_, clear)| clear)
    }

    /// Removes all outbound pins for the peer before proof of a new key.
    ///
    /// # Errors
    ///
    /// Rejects a missing predecessor, authorization failure or incomplete commit.
    pub fn suspend_trial_peer(&self, predecessor: &Route, offer_hash: [u8; 64]) -> Result<()> {
        self.perform(
            PayloadHash::from_bytes(offer_hash),
            false,
            true,
            |op, lease| {
                let (_, snapshot, dek) = op.authenticated(lease, false)?;
                let mut index = snapshot.index()?;
                index.suspend_pair(predecessor)?;
                Ok((op.persist(lease, &dek, snapshot, &index)?, ()))
            },
        )
        .map(|_| ())
    }

    /// Commits both directions of the trial contact under the verified local generation.
    ///
    /// # Errors
    ///
    /// Rejects conflicts, changed keys and incomplete commits.
    pub fn confirm_trial_routes(&self, local: u64, entries: &[(Route, Side, &[u8])]) -> Result<()> {
        if entries.is_empty() || entries.len() > 4 {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let mut pins = Zeroizing::new(Vec::new());
        for (route, side, public) in entries {
            pins.extend_from_slice(Index::route_hash(*route, *side, public)?.as_bytes());
        }
        self.perform(
            PayloadHash::from_bytes(digest(&pins)),
            false,
            true,
            |op, lease| {
                let (_, snapshot, dek) = op.authenticated(lease, false)?;
                let mut index = snapshot.index()?;
                if index.current.generation != local {
                    return Err(ErrorCategory::StaleState);
                }
                for (route, side, public) in entries {
                    index.register(*route, *side, public)?;
                }
                Ok((op.persist(lease, &dek, snapshot, &index)?, ()))
            },
        )
        .map(|_| ())
    }
}
