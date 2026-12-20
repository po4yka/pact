// SPDX-License-Identifier: MPL-2.0

use crate::recipient::{Binding, Index};
use pact_codec::{Reader, Writer};
use pact_crypto::secret::SecretBytes;
use pact_crypto::vault::{SystemEntropy, digest, open, seal};
use pact_types::ErrorCategory;
use rusqlite::{Connection, params};
use zeroize::Zeroizing;

type Result<T> = std::result::Result<T, ErrorCategory>;
type Id = [u8; 32];
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;
const STORAGE: ErrorCategory = ErrorCategory::StorageFailure;
const BOOT: &str = "CREATE TABLE bootstrap (singleton INTEGER PRIMARY KEY CHECK(singleton=1), id BLOB NOT NULL, salt BLOB NOT NULL, generation BLOB NOT NULL, version BLOB NOT NULL, nonce BLOB NOT NULL, sealed BLOB NOT NULL) STRICT";
const ROWS: &str =
    "CREATE TABLE records (id BLOB PRIMARY KEY, sealed BLOB NOT NULL) STRICT, WITHOUT ROWID";

pub(super) fn create_schema(db: &Connection) -> Result<()> {
    db.pragma_update(None, "user_version", 2)
        .map_err(|_| STORAGE)?;
    for ddl in [BOOT, ROWS] {
        db.execute_batch(ddl).map_err(|_| STORAGE)?;
    }
    Ok(())
}

pub(super) fn check_schema(db: &Connection) -> Result<()> {
    if db
        .pragma_query_value(None, "user_version", |row| row.get::<_, u32>(0))
        .map_err(|_| INVALID)?
        != 2
    {
        return Err(INVALID);
    }
    let mut stmt = db
        .prepare("SELECT sql FROM sqlite_schema ORDER BY name LIMIT 3")
        .map_err(|_| STORAGE)?;
    let mut rows = stmt.query([]).map_err(|_| STORAGE)?;
    for ddl in [BOOT, ROWS] {
        let row = rows.next().map_err(|_| STORAGE)?.ok_or(INVALID)?;
        if row
            .get_ref(0)
            .map_err(|_| INVALID)?
            .as_str()
            .map_err(|_| INVALID)?
            != ddl
        {
            return Err(INVALID);
        }
    }
    if rows.next().map_err(|_| STORAGE)?.is_some() {
        return Err(INVALID);
    }
    Ok(())
}

pub(super) struct Bootstrap {
    pub(super) vault: Id,
    pub(super) salt: Id,
    pub(super) generation: u64,
    pub(super) version: u64,
    nonce: [u8; 24],
    manifest: Vec<u8>,
}

impl Bootstrap {
    pub(super) fn matches(&self, other: &Self) -> bool {
        self.vault == other.vault
            && self.generation == other.generation
            && self.version == other.version
            && self.salt == other.salt
            && self.nonce == other.nonce
            && self.manifest == other.manifest
    }
    pub(super) fn read(db: &Connection) -> Result<Self> {
        check_schema(db)?;
        let count: i64 = db
            .query_row(
                "SELECT count(*) FROM (SELECT 1 FROM bootstrap LIMIT 2)",
                [],
                |r| r.get(0),
            )
            .map_err(|_| STORAGE)?;
        if count != 1 {
            return Err(INVALID);
        }
        let boot = db
            .query_row(
                "SELECT id, salt, generation, version, nonce, sealed FROM bootstrap
             WHERE singleton=1 AND length(id)=32 AND length(salt)=32
             AND length(generation)=8 AND length(version)=8 AND length(nonce)=24
             AND length(sealed) BETWEEN 16 AND 4096",
                [],
                |row| {
                    Ok(Self {
                        vault: row.get(0)?,
                        salt: row.get(1)?,
                        generation: u64::from_be_bytes(row.get(2)?),
                        version: u64::from_be_bytes(row.get(3)?),
                        nonce: row.get(4)?,
                        manifest: row.get(5)?,
                    })
                },
            )
            .map_err(|_| INVALID)?;
        if boot.generation == 0 || boot.version == 0 {
            return Err(INVALID);
        }
        Ok(boot)
    }

    fn store(&self, db: &Connection) -> Result<()> {
        db.execute(
            "INSERT OR REPLACE INTO bootstrap VALUES(1,?1,?2,?3,?4,?5,?6)",
            params![
                self.vault,
                self.salt,
                self.generation.to_be_bytes(),
                self.version.to_be_bytes(),
                self.nonce,
                self.manifest
            ],
        )
        .map_err(|_| STORAGE)?;
        Ok(())
    }

    fn header(&self, nonce: &[u8; 24]) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.map(5)?;
        w.uint(0)?;
        w.uint(1)?;
        w.uint(1)?;
        w.bytes(&self.vault)?;
        w.uint(2)?;
        w.uint(self.generation)?;
        w.uint(3)?;
        w.uint(self.version)?;
        w.uint(4)?;
        w.bytes(nonce)?;
        Ok(w.finish())
    }
    /// The rollback anchor: the manifest version and a digest of each bootstrap field
    /// (`docs/VAULT-AND-ARCHIVE.md`, Rollback anchor).
    pub(super) fn anchor(&self) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(7)?;
        w.text("Pact/VaultAnchor/1")?;
        w.bytes(&self.vault)?;
        w.bytes(&self.salt)?;
        w.uint(self.generation)?;
        w.uint(self.version)?;
        w.bytes(&self.nonce)?;
        w.bytes(&self.manifest)?;
        let mut anchor = self.version.to_be_bytes().to_vec();
        anchor.extend_from_slice(&digest(&w.finish()));
        Ok(anchor)
    }
    fn context(&self) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(3)?;
        w.text("Pact/VaultManifest/1")?;
        w.bytes(&self.vault)?;
        w.uint(self.generation)?;
        Ok(w.finish())
    }
}

pub(crate) mod journal;
mod record;
use record::Record;

pub(super) struct Snapshot {
    pub(super) boot: Bootstrap,
    records: Vec<Record>,
}

impl Snapshot {
    pub(super) fn initial(seed: &SecretBytes) -> Result<Self> {
        let mut records = Vec::new();
        for kind in 1..=5 {
            let mut w = Writer::default();
            match kind {
                4 => w.text("")?,
                5 => Index::initial(Binding::new(1, seed)?).write(&mut w)?,
                _ => w.array(0)?,
            }
            records.push(Record {
                id: SystemEntropy::public_bytes()?,
                kind,
                version: 1,
                value: Zeroizing::new(w.finish()),
            });
        }
        records.sort_unstable_by_key(|r| r.id);
        if records
            .windows(2)
            .any(|pair| pair.first().map(|r| r.id) == pair.last().map(|r| r.id))
        {
            return Err(ErrorCategory::InternalFailure);
        }
        Ok(Self {
            boot: Bootstrap {
                vault: SystemEntropy::public_bytes()?,
                salt: SystemEntropy::public_bytes()?,
                generation: 1,
                version: 1,
                nonce: SystemEntropy::public_bytes()?,
                manifest: Vec::new(),
            },
            records,
        })
    }

    pub(super) fn read(db: &Connection, boot: Bootstrap, dek: &SecretBytes) -> Result<Self> {
        let manifest = open(
            dek,
            &boot.salt,
            &boot.context()?,
            &boot.nonce,
            &boot.header(&boot.nonce)?,
            &boot.manifest,
        )?;
        let mut r = Reader::new(&manifest);
        r.map(3)?;
        r.require(0)?;
        let format = r.uint()?;
        r.require(1)?;
        r.array(3)?;
        let roots: [Id; 3] = [r.fixed()?, r.fixed()?, r.fixed()?];
        r.require(2)?;
        let count = match format {
            2 => {
                r.array(5)?;
                5
            }
            3 => r.array_in(6..=journal::LAST_KIND)?,
            _ => return Err(INVALID),
        };
        let mut stmt = db
            .prepare("SELECT id,sealed FROM records ORDER BY id LIMIT 21")
            .map_err(|_| STORAGE)?;
        let mut rows = stmt.query([]).map_err(|_| STORAGE)?;
        let mut records = Vec::with_capacity(5);
        for _ in 0..count {
            let row = rows.next().map_err(|_| STORAGE)?.ok_or(INVALID)?;
            let rec = Record::open(&mut r, &boot, dek, row)?;
            if records
                .iter()
                .any(|previous: &Record| previous.kind == rec.kind)
            {
                return Err(INVALID);
            }
            records.push(rec);
        }
        if rows.next().map_err(|_| STORAGE)?.is_some() {
            return Err(INVALID);
        }
        r.finish()?;
        let snapshot = Self { boot, records };
        snapshot.check_roots(roots)?;
        snapshot.label()?;
        snapshot.index()?;
        snapshot.journal()?;
        Ok(snapshot)
    }

    fn check_roots(&self, roots: [Id; 3]) -> Result<()> {
        for (kind, root) in (1..=3).zip(roots) {
            let rec = self.record(kind)?;
            if rec.id != root {
                return Err(INVALID);
            }
            #[cfg(feature = "test-exchange")]
            if kind == 2 {
                self.trial_history()?;
                continue;
            }
            #[cfg(feature = "test-exchange")]
            if kind == 3 {
                crate::AdmissionRecord::read(&rec.value)?;
                continue;
            }
            let mut r = Reader::new(&rec.value);
            r.array(0)?;
            r.finish()?;
        }
        Ok(())
    }

    #[cfg(feature = "test-exchange")]
    pub(super) fn trial_history(&self) -> Result<Option<crate::quorum::History>> {
        crate::quorum::History::read(&self.record(2)?.value)
    }

    #[cfg(feature = "test-exchange")]
    pub(super) fn set_history(&mut self, history: &crate::quorum::History) -> Result<()> {
        let rec = self
            .records
            .iter_mut()
            .find(|r| r.kind == 2)
            .ok_or(INVALID)?;
        rec.value = history.encode()?;
        rec.version = rec.version.checked_add(1).ok_or(STORAGE)?;
        Ok(())
    }

    #[cfg(feature = "test-exchange")]
    pub(super) fn admission(&self) -> Result<Option<crate::AdmissionRecord<'_>>> {
        crate::AdmissionRecord::read(&self.record(3)?.value)
    }

    #[cfg(feature = "test-exchange")]
    pub(super) fn set_admission(&mut self, value: Zeroizing<Vec<u8>>) -> Result<()> {
        let record = self
            .records
            .iter_mut()
            .find(|r| r.kind == 3)
            .ok_or(INVALID)?;
        record.version = record.version.checked_add(1).ok_or(STORAGE)?;
        record.value = value;
        Ok(())
    }

    fn record(&self, kind: u64) -> Result<&Record> {
        self.records.iter().find(|r| r.kind == kind).ok_or(INVALID)
    }
    pub(super) fn label(&self) -> Result<&str> {
        let mut r = Reader::new(&self.record(4)?.value);
        let label = r.text(128)?;
        r.finish()?;
        Ok(label)
    }
    pub(super) fn set_label(&mut self, label: &str) -> Result<()> {
        if label.len() > 128 {
            return Err(ErrorCategory::MalformedInput);
        }
        let rec = self
            .records
            .iter_mut()
            .find(|r| r.kind == 4)
            .ok_or(INVALID)?;
        let mut w = Writer::default();
        w.text(label)?;
        rec.value = Zeroizing::new(w.finish());
        rec.version = rec.version.checked_add(1).ok_or(STORAGE)?;
        Ok(())
    }
    pub(super) fn replace_seed_commitment(&mut self, seed: &SecretBytes) -> Result<()> {
        self.set_index(&Index::initial(Binding::new(1, seed)?))
    }

    pub(super) fn set_index(&mut self, index: &Index) -> Result<()> {
        let rec = self
            .records
            .iter_mut()
            .find(|r| r.kind == 5)
            .ok_or(INVALID)?;
        let mut w = Writer::default();
        index.write(&mut w)?;
        rec.value = Zeroizing::new(w.finish());
        rec.version = rec.version.checked_add(1).ok_or(STORAGE)?;
        self.boot.version = self.boot.version.checked_add(1).ok_or(STORAGE)?;
        Ok(())
    }

    pub(super) fn index(&self) -> Result<Index> {
        Index::read(&self.record(5)?.value)
    }

    /// The caller holds a SQLite write transaction until every row and the manifest are ready.
    pub(super) fn write(&mut self, db: &Connection, dek: &SecretBytes) -> Result<()> {
        let mut m = Writer::default();
        m.map(3)?;
        m.uint(0)?;
        m.uint(if self.records.len() == 5 { 2 } else { 3 })?;
        m.uint(1)?;
        m.array(3)?;
        for kind in 1..=3 {
            m.bytes(&self.record(kind)?.id)?;
        }
        m.uint(2)?;
        m.array(self.record_count()?)?;
        for rec in &self.records {
            let (nonce, sealed) = seal(
                dek,
                &self.boot.salt,
                &rec.context(&self.boot.vault)?,
                |nonce| {
                    let mut h = Writer::default();
                    rec.header(&self.boot, nonce, &mut h)?;
                    Ok(h.finish())
                },
                &rec.value,
            )?;
            db.execute(
                "INSERT OR REPLACE INTO records(id,sealed) VALUES(?1,?2)",
                params![rec.id, sealed],
            )
            .map_err(|_| STORAGE)?;
            #[cfg(test)]
            tests::interrupt_after_row_write();
            m.array(2)?;
            rec.header(&self.boot, &nonce, &mut m)?;
            m.bytes(&digest(&sealed))?;
        }
        let manifest = Zeroizing::new(m.finish());
        (self.boot.nonce, self.boot.manifest) = seal(
            dek,
            &self.boot.salt,
            &self.boot.context()?,
            |nonce| self.boot.header(nonce),
            &manifest,
        )?;
        self.boot.store(db)
    }
}

#[cfg(test)]
mod tests;
