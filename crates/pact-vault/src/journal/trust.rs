// SPDX-License-Identifier: MPL-2.0

//! The records of the trust layer.

use super::{Entry, INVALID, Journal, Result};

impl Journal {
    /// The records of the trust layer in the order of their commits.
    pub fn trust_records(&self) -> impl Iterator<Item = &[u8]> {
        self.events.iter().filter_map(|event| match event {
            Entry::Trust(record) => Some(record.as_slice()),
            _ => None,
        })
    }

    /// Appends trust records with the contacts and the changes that they cause, all or none.
    pub(crate) fn update(&mut self, entries: Vec<Entry>) -> Result<bool> {
        if entries
            .iter()
            .any(|entry| matches!(entry, Entry::Begin(_) | Entry::Finish(..)))
        {
            return Err(INVALID);
        }
        let changes = !entries.is_empty();
        let before = self.events.len();
        let result = entries
            .into_iter()
            .try_for_each(|entry| self.append(entry))
            .and_then(|()| self.capacity().map(drop));
        if result.is_err() {
            self.events.truncate(before);
        }
        result.map(|()| changes)
    }
}
