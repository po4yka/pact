// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, ErrorCategory, PayloadHash, Result, Snapshot, Vault, VaultStatus, digest, tx,
};
use crate::journal::{Entry, Journal};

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

    /// Upgrades only an authenticated local vault. No input from the trial store.
    ///
    /// # Errors
    /// Rejects a locked session, a conflicting snapshot or an incomplete commit.
    pub fn migrate_journal(&self) -> Result<VaultStatus> {
        self.write_journal(None, 0).map(|(status, _)| status)
    }

    /// Stores an entry validated by the core. The caller supplies the current
    /// time on the same time base as the request deadline.
    ///
    /// # Errors
    /// Rejects a conflict, an expired decision or an unconfirmed transaction.
    pub fn record(&self, entry: Entry, now: u64) -> Result<Journal> {
        self.write_journal(Some(entry), now)
            .map(|(_, journal)| journal)
    }

    fn write_journal(&self, entry: Option<Entry>, now: u64) -> Result<(VaultStatus, Journal)> {
        let mut payload = pact_codec::Writer::with_cleanup(zeroize::Zeroize::zeroize);
        payload.array(3)?;
        payload.text("vault-journal")?;
        payload.uint(now)?;
        if let Some(event) = &entry {
            event.check_size()?;
            payload.bytes(&event.encoded()?)?;
        } else {
            payload.null()?;
        }
        let hash = PayloadHash::from_bytes(digest(&zeroize::Zeroizing::new(payload.finish())));
        self.perform(hash, false, false, |op, lease| {
            let (db, mut snapshot, key) = op.authenticated(lease, false)?;
            let original = snapshot.journal()?;
            let legacy = original.is_none();
            let mut journal = original.unwrap_or_default();
            let changed = match entry {
                Some(event) => journal.apply(event, now)?,
                None => legacy,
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
