// SPDX-License-Identifier: MPL-2.0

use super::{
    ErrorCategory, PayloadHash, Result, Route, Side, Vault, VaultLease, Zeroizing, digest,
};
use crate::AdmissionRecord;

fn index_hash(index: &super::Index) -> Result<[u8; 64]> {
    let mut w = pact_codec::Writer::default();
    index.write(&mut w)?;
    Ok(digest(&Zeroizing::new(w.finish())))
}

const STALE: ErrorCategory = ErrorCategory::StaleState;

impl Vault {
    /// Opens the dedicated admission vault after user authorization. Only explicit setup can create it.
    ///
    /// # Errors
    /// Rejects an absent vault on resume, a locked key store or an invalid snapshot.
    pub fn open_admission_vault(&self, create: bool) -> Result<()> {
        if create && !VaultLease::acquire(&self.directory)?.exists(false)? {
            self.create()?;
        } else {
            self.unlock()?;
        }
        Ok(())
    }

    /// Returns the authenticated live exchange. Advances the clock watermark before release.
    ///
    /// # Errors
    /// Rejects a reboot, a closed exchange or a changed generation.
    pub fn read_admission(&self) -> Result<(crate::BootTime, Zeroizing<Vec<u8>>)> {
        self.perform(
            PayloadHash::from_bytes(digest(b"read-admission")),
            false,
            true,
            |op, lease| {
                let (_, mut snapshot, dek) =
                    op.authenticated_with(lease, false, |boot| op.admission_key(boot))?;
                let mut index = snapshot.index()?;
                let mut record = snapshot.admission()?.ok_or(STALE)?;
                let now = op.clock()?;
                let live = record.live(index.current.generation, now)
                    && record.index_hash == index_hash(&index)?;
                let body = Zeroizing::new(if live {
                    record.body.to_vec()
                } else {
                    Vec::new()
                });
                if live && now.is_some_and(|n| n.millis == record.latest) {
                    return Ok((snapshot, now.map(|n| (n, body))));
                }
                if live {
                    record.latest = now.ok_or(STALE)?.millis;
                } else {
                    record.body = &[];
                    index = super::Index::initial(index.current);
                    record.index_hash = index_hash(&index)?;
                }
                let next = record.encode()?;
                snapshot.set_admission(next)?;
                let mut saved = op.persist(lease, &dek, snapshot, &index)?;
                if !live {
                    return Ok((saved, None));
                }
                let last = op.clock()?;
                let mut confirmed = saved.admission()?.ok_or(STALE)?;
                if confirmed.live(index.current.generation, last) {
                    return Ok((saved, last.map(|n| (n, body))));
                }
                confirmed.body = &[];
                let empty = super::Index::initial(index.current);
                confirmed.index_hash = index_hash(&empty)?;
                let closed = confirmed.encode()?;
                saved.set_admission(closed)?;
                Ok((op.persist(lease, &dek, saved, &empty)?, None))
            },
        )?
        .1
        .ok_or(STALE)
    }

    /// Atomically replaces the preceding admission state and installs any confirmed routes.
    ///
    /// # Errors
    /// Rejects concurrent transitions, stale generation, expiry or conflicting routes.
    pub fn commit_admission(
        &self,
        generation: u64,
        card_hash: [u8; 64],
        previous: Option<[u8; 64]>,
        body: &[u8],
        entries: &[(Route, Side, &[u8])],
    ) -> Result<()> {
        if body.is_empty() || body.len() > crate::ADMISSION_LIMIT || entries.len() > 4 {
            return Err(ErrorCategory::MalformedInput);
        }
        self.perform(
            PayloadHash::from_bytes(digest(body)),
            false,
            true,
            |op, lease| {
                let (_, mut snapshot, dek) =
                    op.authenticated_with(lease, false, |boot| op.admission_key(boot))?;
                let mut index = snapshot.index()?;
                if index.current.generation != generation {
                    return Err(STALE);
                }
                let now = op.clock()?.filter(|n| n.boot != [0; 32]).ok_or(STALE)?;
                let record = snapshot.admission()?;
                let start = match (record, previous) {
                    (None, None) => now,
                    (Some(r), Some(hash))
                        if r.card_hash == card_hash
                            && r.live(generation, Some(now))
                            && digest(r.body) == hash
                            && r.index_hash == index_hash(&index)? =>
                    {
                        r.start
                    }
                    _ => return Err(STALE),
                };
                for (route, side, key) in entries {
                    index.register(*route, *side, key)?;
                }
                let next = AdmissionRecord {
                    generation,
                    start,
                    latest: now.millis,
                    card_hash,
                    index_hash: index_hash(&index)?,
                    body,
                }
                .encode()?;
                snapshot.set_admission(next)?;
                Ok((op.persist(lease, &dek, snapshot, &index)?, ()))
            },
        )
        .map(|_| ())
    }

    /// Ends the dedicated trial and removes its routes and replay data in one commit.
    ///
    /// # Errors
    /// Rejects a locked vault or a failed durable commit.
    pub fn cancel_admission(&self, expected: Option<[u8; 64]>) -> Result<()> {
        self.perform(
            PayloadHash::from_bytes(digest(b"cancel-admission")),
            false,
            true,
            |op, lease| {
                let (_, mut snapshot, dek) = op.authenticated(lease, false)?;
                if snapshot.admission()?.map(|r| r.card_hash) != expected {
                    return Err(STALE);
                }
                let index = super::Index::initial(snapshot.index()?.current);
                snapshot.set_admission(Zeroizing::new(vec![0x80]))?;
                Ok((op.persist(lease, &dek, snapshot, &index)?, ()))
            },
        )
        .map(|_| ())
    }
}

impl Vault {
    /// Returns the current trial identity for explicit cancellation, including after expiry.
    ///
    /// # Errors
    /// Rejects an inaccessible vault or an unauthenticated snapshot.
    pub fn admission_identity(&self) -> Result<Option<[u8; 64]>> {
        self.perform(
            PayloadHash::from_bytes(digest(b"admission-identity")),
            false,
            false,
            |op, lease| {
                let (_, snapshot, _) = op.authenticated(lease, false)?;
                let card = snapshot.admission()?.map(|r| r.card_hash);
                Ok((snapshot, card))
            },
        )
        .map(|(_, card)| card)
    }
}
