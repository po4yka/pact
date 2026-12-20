// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, ErrorCategory, PayloadHash, Result, Snapshot, Vault, VaultStatus, digest, tx,
};
use crate::journal::{Entry, Journal};
use pact_types::RequestId;
use zeroize::Zeroizing;

enum Write {
    Unlock,
    Prepare,
    Recover,
    Append(Box<Entry>),
}

impl Write {
    fn hash(&self, now: u64) -> Result<PayloadHash> {
        let mut payload = pact_codec::Writer::with_cleanup(zeroize::Zeroize::zeroize);
        payload.array(3)?;
        payload.text("vault-journal")?;
        payload.uint(now)?;
        match self {
            Self::Unlock => payload.text("unlock")?,
            Self::Prepare => payload.null()?,
            Self::Recover => payload.text("recover")?,
            Self::Append(event) => {
                event.check_size()?;
                payload.bytes(&event.encoded()?)?;
            }
        }
        Ok(PayloadHash::from_bytes(digest(&Zeroizing::new(
            payload.finish(),
        ))))
    }
}

impl Vault {
    /// Reads a fresh, authenticated snapshot after platform authorization.
    ///
    /// # Errors
    /// Rejects a closed session, a rollback or an invalid journal.
    pub fn read_journal(&self) -> Result<Option<Journal>> {
        self.perform(
            PayloadHash::from_bytes(digest(b"read-journal")),
            false,
            false,
            |op, lease| {
                let (_, snapshot, _) = op.authenticated(lease, false)?;
                let journal = snapshot.journal()?;
                Ok((snapshot, journal))
            },
        )
        .map(|(_, journal)| journal)
    }

    /// Opens the vault and commits any deadlines reached at the start of
    /// unlock. A legacy manifest remains unchanged. No second prompt is needed.
    ///
    /// # Errors
    /// Rejects a failed authorization or an unconfirmed recovery write.
    pub fn unlock_at(&self, now: u64) -> Result<VaultStatus> {
        self.write_journal(Write::Unlock, now)
            .map(|(status, _)| status)
    }

    /// Upgrades only an authenticated local vault. No input from the trial store.
    ///
    /// # Errors
    /// Rejects a locked session, a conflicting snapshot or an incomplete commit.
    pub fn migrate_journal(&self) -> Result<VaultStatus> {
        self.write_journal(Write::Prepare, 0)
            .map(|(status, _)| status)
    }

    /// Stores an entry validated by the core. The caller supplies the current
    /// time on the same time base as the request deadline.
    ///
    /// # Errors
    /// Rejects a conflict, an expired decision or an unconfirmed transaction.
    pub fn record(&self, entry: Entry, now: u64) -> Result<Journal> {
        self.write_journal(Write::Append(Box::new(entry)), now)
            .map(|(_, journal)| journal)
    }

    /// Close expired operations after a restart. A live request stays
    /// available for a fresh review. No review or prompt resumes on its own.
    ///
    /// # Errors
    /// Requires an unlocked, migrated vault and a confirmed commit.
    pub fn recover_journal(&self, now: u64) -> Result<Journal> {
        self.write_journal(Write::Recover, now)
            .map(|(_, journal)| journal)
    }

    /// Reads the original committed output under a fresh vault lease.
    /// The protocol still has to check profile admission and clock continuity.
    ///
    /// # Errors
    /// Rejects revoked, expired or completed outgoing requests and missing replies.
    pub fn saved_output(&self, id: RequestId, now: u64) -> Result<Zeroizing<Vec<u8>>> {
        let mut payload = pact_codec::Writer::default();
        payload.array(3)?;
        payload.text("vault-output")?;
        payload.bytes(id.as_bytes())?;
        payload.uint(now)?;
        let hash = PayloadHash::from_bytes(digest(&payload.finish()));
        self.perform(hash, false, false, |op, lease| {
            let (_, snapshot, _) = op.authenticated(lease, false)?;
            let journal = snapshot.journal()?.ok_or(ErrorCategory::StaleState)?;
            let output = journal.outgoing(id, now)?;
            Ok((snapshot, Zeroizing::new(output.to_vec())))
        })
        .map(|(_, bytes)| bytes)
    }

    fn write_journal(&self, entry: Write, now: u64) -> Result<(VaultStatus, Journal)> {
        let hash = entry.hash(now)?;
        let unlock = matches!(entry, Write::Unlock);
        self.perform(hash, unlock, false, |op, lease| {
            let (db, mut snapshot, key) = op.authenticated(lease, unlock)?;
            if unlock {
                op.delete(super::other(super::slot(snapshot.boot.generation)))?;
            }
            let original = snapshot.journal()?;
            let legacy = original.is_none();
            let mut journal = original.unwrap_or_default();
            let changed = match entry {
                Write::Append(event) => journal.apply(*event, now)?,
                Write::Prepare => legacy,
                Write::Recover if legacy => return Err(ErrorCategory::StaleState),
                Write::Unlock | Write::Recover => journal.expire(now)?,
            };
            if !changed {
                return Ok((snapshot, journal));
            }
            let transaction = tx(&db)?;
            op.files()?;
            let current = Bootstrap::read(&transaction)?;
            if !snapshot.boot.matches(&current) {
                return Err(ErrorCategory::StaleState);
            }
            snapshot = Snapshot::read(&transaction, current, &key)?;
            snapshot.set_journal(&journal)?;
            snapshot.write(&transaction, &key)?;
            Snapshot::read(&transaction, Bootstrap::read(&transaction)?, &key)?;
            op.commit(transaction)?;
            op.index_committed.set(true);
            drop(db);
            let confirmed = op
                .release(lease, &snapshot.boot, &key, None)
                .map_err(|_| ErrorCategory::OutcomeUnknown)?;
            Ok((confirmed, journal))
        })
    }
}
