// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, ErrorCategory, PayloadHash, Result, Snapshot, Vault, VaultStatus, digest, tx,
};
use crate::journal::{Entry, Journal};
use pact_types::RequestId;
use zeroize::Zeroizing;

enum Command {
    Output(RequestId),
    Unlock,
    Prepare,
    Recover,
    Clean,
    Append(Box<Entry>),
}

impl Command {
    fn hash(&self, now: u64) -> Result<PayloadHash> {
        let mut payload = pact_codec::Writer::with_cleanup(zeroize::Zeroize::zeroize);
        payload.array(3)?;
        payload.text("vault-journal")?;
        payload.uint(now)?;
        match self {
            Self::Output(id) => {
                payload.array(2)?;
                payload.text("output")?;
                payload.bytes(id.as_bytes())?;
            }
            Self::Unlock => payload.text("unlock")?,
            Self::Prepare => payload.null()?,
            Self::Recover => payload.text("recover")?,
            Self::Clean => payload.text("clean")?,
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

    /// Opens the vault and commits expiry after authorization. Use the supplied
    /// Unix second as a lower bound. A legacy manifest remains unchanged. No second prompt is needed.
    ///
    /// # Errors
    /// Rejects a failed authorization or an unconfirmed recovery write.
    pub fn unlock_at(&self, now: u64) -> Result<VaultStatus> {
        self.write_journal(Command::Unlock, now)
            .map(|(status, _)| status)
    }

    /// Upgrades only an authenticated local vault. No input from the trial store.
    ///
    /// # Errors
    /// Rejects a locked session, a conflicting snapshot or an incomplete commit.
    pub fn migrate_journal(&self) -> Result<VaultStatus> {
        self.write_journal(Command::Prepare, 0)
            .map(|(status, _)| status)
    }

    /// Remove closed packet bodies in the same transaction as deadline recovery.
    ///
    /// # Errors
    /// Rejects a locked or unmigrated vault, failed clock or incomplete commit.
    pub fn clean_journal(&self) -> Result<VaultStatus> {
        self.write_journal(Command::Clean, 0)
            .map(|(status, _)| status)
    }

    /// Stores an entry validated by the core. The caller supplies the current
    /// time on the same time base as the request deadline.
    ///
    /// # Errors
    /// Rejects a conflict, an expired decision or an unconfirmed transaction.
    pub fn record(&self, entry: Entry, now: u64) -> Result<Journal> {
        self.write_journal(Command::Append(Box::new(entry)), now)
            .map(|(_, journal)| journal)
    }

    /// Close expired operations after a restart. A live request stays
    /// available for a fresh review. No review or prompt resumes on its own.
    ///
    /// # Errors
    /// Requires an unlocked, migrated vault and a confirmed commit.
    pub fn recover_journal(&self, now: u64) -> Result<Journal> {
        self.write_journal(Command::Recover, now)
            .map(|(_, journal)| journal)
    }

    /// Reads the original committed output under a fresh vault lease.
    /// The protocol still has to check profile admission and clock continuity.
    ///
    /// # Errors
    /// Rejects revoked, expired or completed outgoing requests and missing replies.
    pub fn saved_output(&self, id: RequestId, now: u64) -> Result<Zeroizing<Vec<u8>>> {
        self.with_journal(Command::Output(id), now, |snapshot, journal, time| {
            let bytes = journal.routed_output(id, time, &snapshot.index()?)?;
            Ok(Zeroizing::new(bytes.to_vec()))
        })
        .map(|(_, bytes)| bytes)
    }

    fn write_journal(&self, entry: Command, now: u64) -> Result<(VaultStatus, Journal)> {
        self.with_journal(entry, now, |_, journal, _| Ok(journal))
    }

    fn with_journal<T>(
        &self,
        entry: Command,
        now: u64,
        finish: impl FnOnce(&Snapshot, Journal, u64) -> Result<T>,
    ) -> Result<(VaultStatus, T)> {
        let hash = entry.hash(now)?;
        let unlock = matches!(entry, Command::Unlock);
        let output = matches!(entry, Command::Output(_));
        self.perform(hash, unlock, false, |op, lease| {
            let (_, mut snapshot, key) = op.authenticated(lease, unlock)?;
            if unlock {
                op.delete(super::other(super::slot(snapshot.boot.generation)))?;
            }
            let original = snapshot.journal()?;
            let legacy = original.is_none();
            if legacy
                && matches!(
                    entry,
                    Command::Recover | Command::Clean | Command::Output(_)
                )
            {
                return Err(ErrorCategory::StaleState);
            }
            let mut journal = original.unwrap_or_default();
            let clock = || op.callback(|| (self.unix_time)()).map(|read| read.max(now));
            let mut time = match entry {
                Command::Prepare => now,
                Command::Unlock if legacy => now,
                _ => clock()?,
            };
            let expired = journal.expire(time)?;
            let pruned = journal.prune(time, matches!(entry, Command::Clean));
            let change = match entry {
                Command::Append(event) => journal.apply(*event, time),
                Command::Prepare => Ok(legacy),
                _ => Ok(false),
            };
            let mut changed = expired || pruned || matches!(change, Ok(true));
            while changed {
                op.commit_journal(lease, &mut snapshot, &key, &journal)?;
                snapshot = op
                    .release(lease, &snapshot.boot, &key, None)
                    .map_err(|_| ErrorCategory::OutcomeUnknown)?;
                if !output {
                    break;
                }
                time = clock()?.max(time);
                changed = journal.expire(time)?;
            }
            change?;
            let result = finish(&snapshot, journal, time)?;
            Ok((snapshot, result))
        })
    }
}

impl super::Operation<'_> {
    fn commit_journal(
        &self,
        lease: &super::VaultLease,
        snapshot: &mut Snapshot,
        key: &super::SecretBytes,
        journal: &Journal,
    ) -> Result<()> {
        let db = lease.connect(false)?;
        let transaction = tx(&db)?;
        self.files()?;
        let current = Bootstrap::read(&transaction)?;
        if !snapshot.boot.matches(&current) {
            return Err(ErrorCategory::StaleState);
        }
        *snapshot = Snapshot::read(&transaction, current, key)?;
        snapshot.set_journal(journal, &transaction)?;
        snapshot.write(&transaction, key)?;
        Snapshot::read(&transaction, Bootstrap::read(&transaction)?, key)?;
        self.commit(transaction)?;
        self.index_committed.set(true);
        Ok(())
    }
}
