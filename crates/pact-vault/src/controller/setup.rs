// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, Connection, ErrorCategory, INVALID, Operation, Result, STORAGE, SecretBytes,
    SecretItem, Snapshot, VaultLease, digest, tx,
};
use crate::snapshot::create_schema;

impl Operation<'_> {
    fn resume_setup(&self, db: &Connection, previous_seed: bool) -> Result<()> {
        self.files()?;
        // Reject an unknown schema before the key prompt opens DEK A.
        Bootstrap::read(db)?;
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
        Bootstrap::read(db)?;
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
        // Setup creates the staged database before it protects a slot, and only after all four
        // slots report absence. Thus while it exists, each A slot belongs to this unpublished
        // setup. A slot that fails its presence check is treated as an interrupted write, for
        // example a wrapping key without its file. A transient failure restarts only this setup.
        let staged = lease.exists(true)?;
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
                // Without a staged database, a seed is the state of a lost vault.
                if !staged {
                    return Err(STORAGE);
                }
                // No DEK opens the staged database, so its seed binding cannot be confirmed.
                self.delete(SecretItem::RecipientSeedA)?;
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
