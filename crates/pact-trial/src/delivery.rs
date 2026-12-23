// SPDX-License-Identifier: MPL-2.0

//! The local contact whose route a received capsule names (ADR-051).

use crate::{
    TrialExchange, error::Result, identity::Enrollment, journal::reading, signer::local_time,
};
use pact_codec::Capsule;

#[uniffi::export]
impl TrialExchange {
    /// Finds the active contact whose inbound route the clear header names.
    ///
    /// The result is only a hint for the selection. This call opens no key, selects no contact and
    /// proves nothing about the sender. Returns nothing for a malformed capsule, an unknown or
    /// expired route, and a reference that more than one contact uses.
    ///
    /// # Errors
    ///
    /// Fails on a lock, a clock failure or invalid pins.
    pub fn delivery_contact(&self, packet: Vec<u8>) -> Result<Option<Vec<u8>>> {
        self.run(move |s| {
            let Ok(capsule) = Capsule::read(&packet) else {
                return Ok(None);
            };
            let now = reading(local_time(self)?)?;
            let mut found = None;
            for pin in s.journal.pins.iter().filter(|p| !p.revoked) {
                let original = Enrollment::read(&pin.sent)?;
                if !pin
                    .rotation
                    .receives(&original, capsule.binding.reference, now)
                {
                    continue;
                }
                if found.replace(pin.id.to_vec()).is_some() {
                    return Ok(None);
                }
            }
            Ok(found)
        })
    }
}
