// SPDX-License-Identifier: MPL-2.0

use super::{Journal, MAX_PINS, Reader, Rejected, Result, Writer, size};

impl Journal {
    pub(super) fn read_aliases(&mut self, r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(1..=MAX_PINS)? {
            r.array(2)?;
            let id = r.fixed()?;
            let alias = r.text(crate::name::MAX_DEVICE_NAME)?;
            crate::name::check(alias)?;
            if !self.pins.iter().any(|pin| pin.id == id)
                || self.aliases.insert(id, alias.to_owned()).is_some()
            {
                return Err(Rejected);
            }
        }
        Ok(())
    }

    pub(super) fn write_aliases(&self, w: &mut Writer) -> Result<()> {
        w.array(size(self.aliases.len())?)?;
        for (id, value) in &self.aliases {
            w.array(2)?;
            w.bytes(id)?;
            w.text(value)?;
        }
        Ok(())
    }
}
