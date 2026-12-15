// SPDX-License-Identifier: MPL-2.0

use crate::BootTime;
use pact_codec::{Reader, Writer};
use pact_types::ErrorCategory;
use zeroize::Zeroizing;

pub(crate) const ADMISSION_LIMIT: usize = 512 * 1024;
pub(crate) struct AdmissionRecord<'a> {
    pub generation: u64,
    pub start: BootTime,
    pub card_hash: [u8; 64],
    pub index_hash: [u8; 64],
    pub latest: u64,
    pub body: &'a [u8],
}

impl<'a> AdmissionRecord<'a> {
    pub(crate) fn read(bytes: &'a [u8]) -> Result<Option<Self>, ErrorCategory> {
        if bytes == [0x80] {
            return Ok(None);
        }
        let mut r = Reader::new(bytes);
        r.array(8)?;
        r.require(1)?;
        let record = Self {
            generation: r.uint()?,
            start: BootTime {
                boot: r.fixed()?,
                millis: r.uint()?,
            },
            latest: r.uint()?,
            card_hash: r.fixed()?,
            index_hash: r.fixed()?,
            body: r.bytes(ADMISSION_LIMIT)?,
        };
        r.finish()?;
        if record.generation == 0
            || record.start.boot == [0; 32]
            || record.latest < record.start.millis
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(Some(record))
    }

    pub(crate) fn encode(&self) -> Result<Zeroizing<Vec<u8>>, ErrorCategory> {
        if self.body.len() > ADMISSION_LIMIT {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        w.array(8)?;
        w.uint(1)?;
        w.uint(self.generation)?;
        w.bytes(&self.start.boot)?;
        w.uint(self.start.millis)?;
        w.uint(self.latest)?;
        w.bytes(&self.card_hash)?;
        w.bytes(&self.index_hash)?;
        w.bytes(self.body)?;
        Ok(Zeroizing::new(w.finish()))
    }

    pub(crate) fn live(&self, generation: u64, now: Option<BootTime>) -> bool {
        now.is_some_and(|n| {
            n.boot == self.start.boot
                && self.latest <= n.millis
                && n.millis
                    .checked_sub(self.start.millis)
                    .is_some_and(|ms| ms < 300_000)
        }) && self.generation == generation
            && !self.body.is_empty()
    }
}
