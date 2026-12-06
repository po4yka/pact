// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, Connection, ErrorCategory, INVALID, Operation, Result, STORAGE, SecretBytes,
    SecretItem, Snapshot, VaultLease, tx,
};
use crate::snapshot::create_schema;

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
            self.write_anchor(&snapshot.boot)?;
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
        self.write_anchor(&snapshot.boot)?;
        self.protect(SecretItem::VaultDekA, &dek)?;
        self.protect(SecretItem::RecipientSeedA, &seed)?;
        Ok(())
    }

    fn confirm_setup(&self, db: &Connection) -> Result<SecretBytes> {
        Bootstrap::read(db)?;
        let dek = self.required(SecretItem::VaultDekA)?;
        let snapshot = self.read(db, &dek)?;
        let seed = self.required(SecretItem::RecipientSeedA)?;
        snapshot.index()?.current.verify(&seed)?;
        drop(seed);
        self.check_anchor(&snapshot.boot)?;
        Ok(dek)
    }

    fn check_staged(&self, lease: &VaultLease) -> Result<()> {
        let db = lease.connect(true)?;
        let query = "SELECT user_version=0 AND NOT EXISTS (SELECT 1 FROM sqlite_schema)
                     FROM pragma_user_version";
        let empty: bool = db
            .query_row(query, [], |row| row.get(0))
            .map_err(|_| STORAGE)?;
        if empty {
            for item in [
                SecretItem::VaultDekA,
                SecretItem::RecipientSeedA,
                SecretItem::VaultAnchorA,
                SecretItem::VaultAnchorB,
            ] {
                if self.callback(|| self.vault.storage.contains(item))? {
                    return Err(STORAGE);
                }
            }
        } else {
            crate::snapshot::check_schema(&db)?;
        }
        Ok(())
    }

    pub(super) fn setup(&self, lease: &VaultLease) -> Result<Snapshot> {
        if lease.exists(false)? {
            return Err(ErrorCategory::StaleState);
        }
        self.files()?;
        let contains = |item| self.callback(|| self.vault.storage.contains(item));
        if contains(SecretItem::VaultDekB)? || contains(SecretItem::RecipientSeedB)? {
            return Err(STORAGE);
        }
        let staged = lease.exists(true)?;
        if staged {
            self.check_staged(lease)?;
        }
        let present = |item| match contains(item) {
            Err(ErrorCategory::StorageFailure) if staged => self.delete(item).map(|()| false),
            result => result,
        };
        let previous_seed = present(SecretItem::RecipientSeedA)?;
        let db = if present(SecretItem::VaultDekA)? {
            if !staged {
                return Err(STORAGE);
            }
            let db = lease.connect(true)?;
            self.resume_setup(&db, previous_seed)?;
            db
        } else {
            if previous_seed {
                if !staged {
                    return Err(STORAGE);
                }
                self.delete(SecretItem::RecipientSeedA)?;
            }
            lease.discard_unprotected_setup()?;
            let db = lease.create()?;
            self.initialize_setup(&db)?;
            db
        };
        let dek = self.confirm_setup(&db)?;
        checkpoint(&db)?;
        drop(db);
        {
            let _session = self.guard()?;
            lease.publish()?;
        }
        let live = lease.connect(false)?;
        self.files()?;
        self.read(&live, &dek)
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
