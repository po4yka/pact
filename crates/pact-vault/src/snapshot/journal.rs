// SPDX-License-Identifier: MPL-2.0

use super::{INVALID, Record, Result, STORAGE, Snapshot, SystemEntropy};
use crate::journal::Journal;
use pact_codec::{Reader, Writer};
use zeroize::{Zeroize, Zeroizing};

const LAST_KIND: u64 = 305;
const PAGE: usize = 4000;
pub(crate) const CAPACITY: usize = PAGE * 300;

impl Snapshot {
    pub(crate) fn journal(&self) -> Result<Option<Journal>> {
        if self.records.len() == 5 {
            return Ok(None);
        }
        self.check_isolation()?;
        let mut bytes = Zeroizing::new(Vec::with_capacity(
            self.records.len().saturating_sub(5).saturating_mul(PAGE),
        ));
        let last = self.record_count()?;
        for kind in 6..=last {
            let rec = self.record(kind)?;
            let mut r = Reader::new(&rec.value);
            let chunk = r.bytes(PAGE)?;
            if chunk.is_empty() || (kind < last && chunk.len() != PAGE) {
                return Err(INVALID);
            }
            bytes.extend_from_slice(chunk);
            r.finish()?;
        }
        Journal::decode(&bytes).map(Some)
    }

    fn check_isolation(&self) -> Result<()> {
        for kind in 1..=3 {
            let mut r = Reader::new(&self.record(kind)?.value);
            r.array(0)?;
            r.finish()?;
        }
        Ok(())
    }

    pub(super) fn record_count(&self) -> Result<u64> {
        u64::try_from(self.records.len()).map_err(|_| INVALID)
    }

    pub(crate) fn set_journal(&mut self, journal: &Journal, db: &super::Connection) -> Result<()> {
        self.check_isolation()?;
        let bytes = journal.encode()?;
        if bytes.len() > CAPACITY {
            return Err(STORAGE);
        }
        let version = self.boot.version.checked_add(1).ok_or(STORAGE)?;
        let mut pages = 5;
        for (kind, chunk) in (6..=LAST_KIND).zip(bytes.chunks(PAGE)) {
            let mut w = Writer::with_cleanup(Zeroize::zeroize);
            w.bytes(chunk)?;
            let value = Zeroizing::new(w.finish());
            if let Some(rec) = self.records.iter_mut().find(|rec| rec.kind == kind) {
                rec.value = value;
                rec.version = rec.version.checked_add(1).ok_or(STORAGE)?;
            } else {
                self.records.push(Record {
                    id: SystemEntropy::public_bytes()?,
                    kind,
                    version: 1,
                    value,
                });
            }
            pages = kind;
        }
        for old in self.records.iter().filter(|r| r.kind > pages) {
            old.remove(db)?;
        }
        self.records.retain(|r| r.kind <= pages);
        if self.record_count()? != pages {
            return Err(INVALID);
        }
        self.records.sort_unstable_by_key(|r| r.id);
        self.boot.version = version;
        Ok(())
    }
}
