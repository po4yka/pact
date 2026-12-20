// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, Connection, INVALID, Reader, Record, Result, STORAGE, SecretBytes, Snapshot,
    SystemEntropy, Writer, Zeroizing, digest, params, seal,
};
use zeroize::Zeroize;

const LEAVES: usize = 20;
const FIRST_INDEX: u64 = 306;
pub(super) const LAST_KIND: u64 = 320;

impl Record {
    pub(super) fn remove(&self, db: &Connection) -> Result<()> {
        if db
            .execute("DELETE FROM records WHERE id=?1", params![self.id])
            .map_err(|_| STORAGE)?
            != 1
        {
            return Err(INVALID);
        }
        Ok(())
    }

    fn store(
        &self,
        db: &Connection,
        boot: &Bootstrap,
        dek: &SecretBytes,
        m: &mut Writer,
    ) -> Result<()> {
        let (nonce, sealed) = seal(
            dek,
            &boot.salt,
            &self.context(&boot.vault)?,
            |nonce| {
                let mut h = Writer::default();
                self.header(boot, nonce, &mut h)?;
                Ok(h.finish())
            },
            &self.value,
        )?;
        db.execute(
            "INSERT OR REPLACE INTO records(id,sealed) VALUES(?1,?2)",
            params![self.id, sealed],
        )
        .map_err(|_| STORAGE)?;
        #[cfg(test)]
        super::tests::interrupt_after_row_write();
        m.array(2)?;
        self.header(boot, &nonce, m)?;
        m.bytes(&digest(&sealed))
    }
}

impl Snapshot {
    pub(super) fn load_records(
        &mut self,
        db: &Connection,
        dek: &SecretBytes,
        r: &mut Reader<'_>,
        format: u64,
    ) -> Result<()> {
        let schema = db
            .pragma_query_value(None, "user_version", |row| row.get::<_, u32>(0))
            .map_err(|_| INVALID)?;
        if u64::from(schema) != format {
            return Err(INVALID);
        }
        let count = match format {
            2 => {
                r.array(5)?;
                5
            }
            3 => r.array_in(6..=20)?,
            _ => return Err(INVALID),
        };
        let mut last = None;
        for _ in 0..count {
            let record = Record::open(r, &self.boot, dek, db)?;
            if last.is_some_and(|id| id >= record.id) {
                return Err(INVALID);
            }
            last = Some(record.id);
            match record.kind {
                1..=5 => self.records.push(record),
                FIRST_INDEX..=LAST_KIND if format == 3 => self.pages.push(record),
                _ => return Err(INVALID),
            }
        }
        if self.records.len() != 5 {
            return Err(INVALID);
        }
        self.load_pages(db, dek)?;
        let rows: u32 = db
            .query_row(
                "SELECT count(*) FROM (SELECT 1 FROM records LIMIT 321)",
                [],
                |row| row.get(0),
            )
            .map_err(|_| STORAGE)?;
        let expected = u64::try_from(self.records.len().saturating_add(self.pages.len()))
            .map_err(|_| INVALID)?;
        if u64::from(rows) != expected {
            return Err(INVALID);
        }
        self.records.sort_unstable_by_key(|record| record.id);
        Ok(())
    }

    fn load_pages(&mut self, db: &Connection, dek: &SecretBytes) -> Result<()> {
        self.pages.sort_unstable_by_key(|page| page.kind);
        let mut previous = None;
        for (kind, page) in (FIRST_INDEX..).zip(&self.pages) {
            if page.kind != kind {
                return Err(INVALID);
            }
            let mut index = Reader::new(&page.value);
            let count = index.array_up_to(20)?;
            if count < 20 && self.pages.last().is_none_or(|last| last.kind != kind) {
                return Err(INVALID);
            }
            for _ in 0..count {
                let record = Record::open(&mut index, &self.boot, dek, db)?;
                if !(6..FIRST_INDEX).contains(&record.kind)
                    || previous.is_some_and(|id| id >= record.id)
                {
                    return Err(INVALID);
                }
                previous = Some(record.id);
                self.records.push(record);
            }
            index.finish()?;
        }
        Ok(())
    }

    pub(super) fn store_records(
        &mut self,
        db: &Connection,
        dek: &SecretBytes,
        m: &mut Writer,
    ) -> Result<()> {
        let leaves: Vec<_> = self.records.iter().filter(|r| r.kind > 5).collect();
        let mut indexes = Vec::new();
        for (kind, chunk) in (FIRST_INDEX..).zip(leaves.chunks(LEAVES)) {
            if kind > LAST_KIND {
                return Err(STORAGE);
            }
            let mut index = Writer::with_cleanup(Zeroize::zeroize);
            index.array(u64::try_from(chunk.len()).map_err(|_| STORAGE)?)?;
            for record in chunk {
                record.store(db, &self.boot, dek, &mut index)?;
            }
            let (id, version) = match self.pages.iter().find(|r| r.kind == kind) {
                Some(page) => (page.id, page.version.checked_add(1).ok_or(STORAGE)?),
                None => (SystemEntropy::public_bytes()?, 1),
            };
            indexes.push(Record {
                id,
                kind,
                version,
                value: Zeroizing::new(index.finish()),
            });
        }
        for old in self.pages.iter().skip(indexes.len()) {
            old.remove(db)?;
        }
        self.pages = indexes;
        let mut roots: Vec<_> = self
            .records
            .iter()
            .filter(|r| r.kind <= 5)
            .chain(&self.pages)
            .collect();
        roots.sort_unstable_by_key(|r| r.id);
        m.array(u64::try_from(roots.len()).map_err(|_| STORAGE)?)?;
        for record in roots {
            record.store(db, &self.boot, dek, m)?;
        }
        Ok(())
    }
}
