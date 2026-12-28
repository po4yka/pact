// SPDX-License-Identifier: MPL-2.0

use super::{Journal, MAX_USED, Reader, Rejected, Result, Unavailable, Writer, size};

impl Journal {
    pub(super) fn read_used(&mut self, r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(1..=MAX_USED)? {
            if !self.used.insert(r.fixed()?) {
                return Err(Rejected);
            }
        }
        Ok(())
    }

    /// A full list stops the commit: the phone cannot forget a value.
    pub(super) fn write_used(&self, w: &mut Writer) -> Result<()> {
        let count = size(self.used.len())?;
        if count > MAX_USED {
            return Err(Unavailable);
        }
        w.array(count)?;
        for id in &self.used {
            w.bytes(id)?;
        }
        Ok(())
    }
}
