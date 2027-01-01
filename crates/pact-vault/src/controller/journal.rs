// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, ErrorCategory, PayloadHash, Result, Snapshot, Vault, VaultStatus, digest, tx,
};
use crate::journal::{Entry, Journal, Observation, Pending, Timing};
use pact_types::RequestId;
use zeroize::Zeroizing;

/// Changes the journal and returns whether it did.
type Update<'a> = Box<dyn FnOnce(&mut Journal) -> bool + 'a>;

enum Command<'a> {
    Output(RequestId),
    Unlock,
    Prepare,
    Recover,
    Clean,
    Append(Box<Entry>, Option<Timing>),
    Trust(&'a [u8], Update<'a>),
}

impl Command<'_> {
    fn requires_journal(&self) -> bool {
        matches!(self, Self::Recover | Self::Clean | Self::Output(_))
    }

    fn apply(self, journal: &mut Journal, time: Observation, legacy: bool) -> Result<bool> {
        match self {
            Command::Append(event, timing) => match (*event, timing) {
                (Entry::Begin(pending), Some(policy)) => journal.begin_timed(pending, policy, time),
                (event, None) => journal.apply(event, time.now()),
                _ => Err(ErrorCategory::InvalidEvidence),
            },
            Command::Trust(_, update) => Ok(update(journal)),
            Command::Prepare => Ok(legacy),
            _ => Ok(false),
        }
    }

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
            Self::Append(event, timing) => {
                if let Some(profile) = timing {
                    payload.array(2)?;
                    payload.text(match profile {
                        Timing::Interactive => "interactive",
                        Timing::Deferred => "deferred",
                    })?;
                }
                event.check_size()?;
                payload.bytes(&event.encoded()?)?;
            }
            Self::Trust(input, _) => {
                payload.array(2)?;
                payload.text("trust")?;
                payload.bytes(input)?;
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
    /// time on the same time base as the request deadline. A new request
    /// uses the interactive rule unless the caller selects a verified deferred profile.
    ///
    /// # Errors
    /// Rejects a conflict, an expired decision or an unconfirmed transaction.
    pub fn record(&self, entry: Entry, now: u64) -> Result<Journal> {
        if let Entry::Begin(pending) = entry {
            return self.begin_timed(pending, Timing::Interactive, now);
        }
        self.write_journal(Command::Append(Box::new(entry), None), now)
            .map(|(_, journal)| journal)
    }

    /// Lets the trust layer read the journal and commits its entries in the same transaction: all or none. `input` is what the caller received. A refusal adds no entry and keeps the vault open, because a remote party can cause it. `decide` runs at most once. It returns one or more updates in the order of preference, and the vault commits the first one for which the journal has space.
    ///
    /// # Errors
    /// Returns the error of `decide`. Rejects entries that are not trust records, contacts or trust changes, a full journal or an unconfirmed transaction.
    pub fn update_trust<T>(
        &self,
        input: &[u8],
        now: u64,
        decide: impl FnOnce(&Journal) -> Result<Vec<(Vec<Entry>, T)>>,
    ) -> Result<T> {
        let mut decision = Err(ErrorCategory::InternalFailure);
        let update = |journal: &mut Journal| {
            let updates = match decide(journal) {
                Ok(updates) => updates,
                Err(error) => {
                    decision = Err(error);
                    return false;
                }
            };
            for (entries, value) in updates {
                match journal.update(entries) {
                    Ok(changed) => {
                        decision = Ok(value);
                        return changed;
                    }
                    Err(error) => decision = Err(error),
                }
                if !matches!(decision, Err(ErrorCategory::StorageFailure)) {
                    break;
                }
            }
            false
        };
        self.write_journal(Command::Trust(input, Box::new(update)), now)?;
        decision
    }

    /// Create a pre-checkpoint journal for migration and compatibility tests.
    #[cfg(test)]
    pub(super) fn legacy_begin(&self, entry: Entry, now: u64) -> Result<Journal> {
        assert!(matches!(entry, Entry::Begin(_)));
        self.write_journal(Command::Append(Box::new(entry), None), now)
            .map(|(_, journal)| journal)
    }

    /// Record the first observation of a verified request with its exact time policy.
    /// The caller must check that the signed request permits this profile.
    ///
    /// # Errors
    /// Rejects missing boot evidence, an expired or conflicting request or a failed write.
    pub fn begin_timed(&self, pending: Pending, timing: Timing, now: u64) -> Result<Journal> {
        self.write_journal(
            Command::Append(Box::new(Entry::Begin(pending)), Some(timing)),
            now,
        )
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

    fn write_journal(&self, entry: Command<'_>, now: u64) -> Result<(VaultStatus, Journal)> {
        self.with_journal(entry, now, |_, journal, _| Ok(journal))
    }

    fn with_journal<T>(
        &self,
        entry: Command<'_>,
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
            if legacy && entry.requires_journal() {
                return Err(ErrorCategory::StaleState);
            }
            let mut journal = original.unwrap_or_default();
            let skip_clock = legacy && matches!(entry, Command::Prepare | Command::Unlock);
            let timed = journal.timed() || matches!(entry, Command::Append(_, Some(_)));
            let clock = || -> Result<Observation> {
                Ok(Observation {
                    wall: if skip_clock {
                        now
                    } else {
                        op.callback(|| (self.unix_time)())?
                    },
                    lower_bound: now,
                    boot: if timed { op.clock()? } else { None },
                })
            };
            let mut time = clock().map_err(|error| op.journal_error(error))?;
            let expired = journal.observe(time, true)?;
            let pruned = journal.prune(time.now(), matches!(entry, Command::Clean));
            let change = entry.apply(&mut journal, time, legacy);
            let mut changed = expired || pruned || matches!(change, Ok(true));
            while changed {
                op.commit_journal(lease, &mut snapshot, &key, &journal)
                    .map_err(|error| op.journal_error(error))?;
                if !output {
                    break;
                }
                time = clock().map_err(|_| ErrorCategory::OutcomeUnknown)?;
                changed = journal
                    .observe(time, false)
                    .map_err(|_| ErrorCategory::OutcomeUnknown)?;
            }
            change?;
            let result = finish(&snapshot, journal, time.now())?;
            Ok((snapshot, result))
        })
    }
}

impl super::Operation<'_> {
    fn journal_error(&self, error: ErrorCategory) -> ErrorCategory {
        if self.index_committed.get() {
            ErrorCategory::OutcomeUnknown
        } else {
            error
        }
    }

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
        drop(db);
        *snapshot = self.release(lease, &snapshot.boot, key, None)?;
        Ok(())
    }
}
