// SPDX-License-Identifier: MPL-2.0

use super::{Bootstrap, INVALID, Operation, Result, STORAGE, anchor_slots};

impl Operation<'_> {
    /// Rejects an authenticated snapshot that is older than the anchor, before any slot change.
    ///
    /// A stop between the anchor write of the next version and the deletion of this
    /// slot leaves both anchors. The other slot then proves a newer snapshot, so a
    /// matching anchor in this slot is not sufficient.
    pub(super) fn check_anchor(&self, boot: &Bootstrap) -> Result<()> {
        let (current, other) = anchor_slots(boot.version);
        if let Some(found) = self.open_anchor(current)? {
            if found.expose_secret() != boot.anchor()?.as_slice() {
                return Err(INVALID);
            }
            if let Some(newer) = self.open_anchor(other)? {
                let version = newer.expose_secret().first_chunk().ok_or(INVALID)?;
                if u64::from_be_bytes(*version) > boot.version {
                    return Err(INVALID);
                }
            }
            return self.delete(other);
        }
        let previous = boot.version.checked_sub(1).ok_or(STORAGE)?.to_be_bytes();
        let found = self.open_anchor(other)?.ok_or(STORAGE)?;
        if found.expose_secret().get(..previous.len()) != Some(previous.as_slice()) {
            return Err(INVALID);
        }
        self.write_anchor(boot)
    }
}
