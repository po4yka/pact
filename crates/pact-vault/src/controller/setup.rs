// SPDX-License-Identifier: MPL-2.0

use super::{
    Connection, ErrorCategory, INVALID, Operation, Result, STORAGE, SecretBytes, SecretItem,
    Snapshot, VaultLease, digest, tx,
};
use crate::snapshot::create_schema;

impl Operation<'_> {
    fn resume_setup(&self, db: &Connection, previous_seed: bool) -> Result<()> {
        self.files()?;
        let dek = self.required(SecretItem::VaultDekA)?;
        let mut snapshot = self.read(db, &dek)?;
        if snapshot.boot.generation != 1 {
            return Err(INVALID);
        }
        // An older live database placed as the setup database fails here, as at an open.
        self.check_anchor(&snapshot.boot)?;
        if previous_seed {
            let seed = self.required(SecretItem::RecipientSeedA)?;
            if digest(seed.expose_secret()) != snapshot.seed_commitment()? {
                return Err(INVALID);
            }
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
        // Before the DEK, so a resumed setup always finds an anchor. This also removes an
        // anchor of an earlier vault.
        self.write_anchor(&snapshot.boot)?;
        self.protect(SecretItem::VaultDekA, &dek)?;
        self.protect(SecretItem::RecipientSeedA, &seed)?;
        Ok(())
    }

    fn confirm_setup(&self, db: &Connection) -> Result<SecretBytes> {
        let dek = self.required(SecretItem::VaultDekA)?;
        let snapshot = self.read(db, &dek)?;
        let seed = self.required(SecretItem::RecipientSeedA)?;
        if digest(seed.expose_secret()) != snapshot.seed_commitment()? {
            return Err(INVALID);
        }
        drop(seed);
        self.check_anchor(&snapshot.boot)?;
        Ok(dek)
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
        let previous_seed = contains(SecretItem::RecipientSeedA)?;
        let db = if contains(SecretItem::VaultDekA)? {
            if !lease.exists(true)? {
                return Err(STORAGE);
            }
            let db = lease.connect(true)?;
            self.resume_setup(&db, previous_seed)?;
            db
        } else {
            if previous_seed {
                return Err(STORAGE);
            }
            lease.discard_unprotected_setup()?;
            let db = lease.create()?;
            self.initialize_setup(&db)?;
            db
        };
        let dek = self.confirm_setup(&db)?;
        let (busy, pages, done): (i64, i64, i64) = db
            .query_row("PRAGMA wal_checkpoint(TRUNCATE)", [], |r| {
                Ok((r.get(0)?, r.get(1)?, r.get(2)?))
            })
            .map_err(|_| STORAGE)?;
        if busy != 0 || pages != done {
            return Err(STORAGE);
        }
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
