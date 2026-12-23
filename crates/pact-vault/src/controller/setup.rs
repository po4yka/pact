// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, Connection, ErrorCategory, INVALID, Operation, Result, STORAGE, SecretBytes,
    SecretItem, Snapshot, VaultLease, tx,
};
use crate::snapshot::create_schema;

/// The next local action. This does not establish authenticity or open a session.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum VaultEntry {
    /// No database or protected slot exists.
    Create,
    /// A setup file exists. Creation must verify it before recovery.
    Resume,
    /// The published database must be authenticated.
    Unlock,
    /// Protected slots exist, but no database or setup file does. Only [`super::Vault::reset`] leaves this state.
    Orphaned,
}

const SLOTS: [SecretItem; 6] = [
    SecretItem::VaultDekA,
    SecretItem::VaultDekB,
    SecretItem::RecipientSeedA,
    SecretItem::RecipientSeedB,
    SecretItem::VaultAnchorA,
    SecretItem::VaultAnchorB,
];

impl super::Vault {
    /// Checks only the local file and slot metadata, without a prompt.
    ///
    /// # Errors
    ///
    /// Rejects a retired handle, an unavailable lease or ambiguous state.
    pub fn entry(&self) -> Result<VaultEntry> {
        self.require_open()?;
        self.inspect(&VaultLease::acquire(&self.directory)?)
    }

    /// Deletes the protected slots that have no database. The caller must first get the
    /// confirmation of the user, because a database that comes back can then not open.
    ///
    /// # Errors
    ///
    /// Refuses each state other than [`VaultEntry::Orphaned`] without a deletion. After an
    /// interruption, the slots that remain keep that state, so a new call can complete it.
    pub fn reset(&self) -> Result<()> {
        self.require_open()?;
        let lease = VaultLease::acquire(&self.directory)?;
        if self.inspect(&lease)? != VaultEntry::Orphaned {
            return Err(ErrorCategory::StaleState);
        }
        for item in SLOTS {
            self.require_open()?;
            self.storage.delete(item)?;
        }
        match self.inspect(&lease)? {
            VaultEntry::Create => Ok(()),
            _ => Err(STORAGE),
        }
    }

    fn require_open(&self) -> Result<()> {
        if self.closed.load(std::sync::atomic::Ordering::Acquire) {
            return Err(ErrorCategory::Locked);
        }
        Ok(())
    }

    fn inspect(&self, lease: &VaultLease) -> Result<VaultEntry> {
        (self.protect_files)()?;
        let entry = if lease.exists(false)? {
            VaultEntry::Unlock
        } else {
            lease.require_empty_destination()?;
            if lease.exists(true)? {
                VaultEntry::Resume
            } else {
                lease.require_empty_setup()?;
                let mut orphaned = false;
                for item in SLOTS {
                    orphaned |= self.storage.contains(item)?;
                }
                if orphaned {
                    VaultEntry::Orphaned
                } else {
                    VaultEntry::Create
                }
            }
        };
        self.require_open()?;
        Ok(entry)
    }
}

impl Operation<'_> {
    fn resume_setup(&self, db: &Connection, previous_seed: bool) -> Result<()> {
        self.files()?;
        Bootstrap::read(db)?;
        let dek = self.required(SecretItem::VaultDekA)?;
        let mut snapshot = self.read(db, &dek)?;
        if snapshot.boot.generation != 1 {
            return Err(INVALID);
        }
        self.check_anchor(&snapshot.boot)?;
        if previous_seed {
            let seed = self.required(SecretItem::RecipientSeedA)?;
            snapshot.index()?.current.verify(&seed)?;
        } else {
            let seed = Self::fresh()?;
            snapshot.replace_seed_commitment(&seed)?;
            let t = tx(db)?;
            self.files()?;
            snapshot.write(&t, &dek)?;
            self.commit(t)?;
            self.mark_setup(&snapshot.boot)?;
            self.protect(SecretItem::RecipientSeedA, &seed)?;
        }
        Ok(())
    }

    fn initialize_setup(&self, db: &Connection) -> Result<()> {
        let dek = Self::fresh()?;
        let seed = Self::fresh()?;
        let mut snapshot = Snapshot::initial(&seed)?;
        let t = tx(db)?;
        self.files()?;
        create_schema(&t)?;
        snapshot.write(&t, &dek)?;
        self.commit(t)?;
        self.mark_setup(&snapshot.boot)?;
        self.protect(SecretItem::VaultDekA, &dek)?;
        self.protect(SecretItem::RecipientSeedA, &seed)?;
        Ok(())
    }

    fn confirm_setup(&self, db: &Connection) -> Result<(SecretBytes, Bootstrap)> {
        Bootstrap::read(db)?;
        let dek = self.required(SecretItem::VaultDekA)?;
        let snapshot = self.read(db, &dek)?;
        let seed = self.required(SecretItem::RecipientSeedA)?;
        snapshot.index()?.current.verify(&seed)?;
        drop(seed);
        self.check_anchor(&snapshot.boot)?;
        Ok((dek, snapshot.boot))
    }

    fn mark_setup(&self, boot: &Bootstrap) -> Result<()> {
        let other = self.protect_anchor(boot)?;
        self.delete(other)?;
        let marker = SecretBytes::from_vec(boot.anchor()?)?;
        self.callback(|| {
            self.vault
                .storage
                .protect(other, super::ANCHOR, &marker)
                .map(|_| ())
        })
    }

    fn require_unpublished(&self, staged: Option<&Bootstrap>) -> Result<()> {
        let boot = staged.filter(|b| b.generation == 1).ok_or(STORAGE)?;
        let expected = boot.anchor()?;
        for slot in [SecretItem::VaultAnchorA, SecretItem::VaultAnchorB] {
            if self.open_anchor(slot)?.ok_or(STORAGE)?.expose_secret() != expected {
                return Err(STORAGE);
            }
        }
        Ok(())
    }

    fn staged_snapshot(lease: &VaultLease) -> Result<Option<Bootstrap>> {
        if !lease.exists(true)? {
            return Ok(None);
        }
        let db = lease.connect(true)?;
        let query = "SELECT user_version=0 AND NOT EXISTS (SELECT 1 FROM sqlite_schema)
                     FROM pragma_user_version";
        let empty: bool = db
            .query_row(query, [], |row| row.get(0))
            .map_err(|_| STORAGE)?;
        if empty {
            return Ok(None);
        }
        Bootstrap::read(&db).map(Some)
    }

    pub(super) fn setup(&self, lease: &VaultLease) -> Result<Snapshot> {
        lease.require_empty_destination()?;
        self.files()?;
        let contains = |item| self.callback(|| self.vault.storage.contains(item));
        if contains(SecretItem::VaultDekB)? || contains(SecretItem::RecipientSeedB)? {
            return Err(STORAGE);
        }
        let staged = Self::staged_snapshot(lease)?;
        let present = |item| match contains(item) {
            Err(ErrorCategory::StorageFailure) => {
                self.require_unpublished(staged.as_ref())?;
                self.delete(item)?;
                Ok(false)
            }
            result => result,
        };
        let previous_seed = present(SecretItem::RecipientSeedA)?;
        let db = if present(SecretItem::VaultDekA)? {
            if staged.is_none() {
                return Err(STORAGE);
            }
            let db = lease.connect(true)?;
            self.resume_setup(&db, previous_seed)?;
            db
        } else {
            if previous_seed {
                self.require_unpublished(staged.as_ref())?;
                self.delete(SecretItem::RecipientSeedA)?;
            }
            lease.discard_unprotected_setup()?;
            let db = lease.create()?;
            self.initialize_setup(&db)?;
            db
        };
        let (dek, expected) = self.confirm_setup(&db)?;
        checkpoint(&db)?;
        drop(db);
        {
            let _session = self.guard()?;
            lease.publish()?;
        }
        self.read_published(lease, &dek, &expected)
            .map_err(|_| ErrorCategory::OutcomeUnknown)
    }

    fn read_published(
        &self,
        lease: &VaultLease,
        dek: &SecretBytes,
        expected: &Bootstrap,
    ) -> Result<Snapshot> {
        let live = lease.connect(false)?;
        self.files()?;
        let snapshot = self.read(&live, dek)?;
        let (current, _) = super::anchor_slots(expected.version);
        if !snapshot.boot.matches(expected)
            || self.open_anchor(current)?.ok_or(STORAGE)?.expose_secret() != expected.anchor()?
        {
            return Err(INVALID);
        }
        Ok(snapshot)
    }
}

fn checkpoint(db: &Connection) -> Result<()> {
    let (busy, pages, done): (i64, i64, i64) = db
        .query_row("PRAGMA wal_checkpoint(TRUNCATE)", [], |r| {
            Ok((r.get(0)?, r.get(1)?, r.get(2)?))
        })
        .map_err(|_| STORAGE)?;
    if busy != 0 || pages != done {
        return Err(STORAGE);
    }
    Ok(())
}
