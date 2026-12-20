// SPDX-License-Identifier: MPL-2.0

use super::{Journal, Result, STALE};
use crate::recipient::{Index, Side};
use pact_codec::Capsule;
use pact_types::{Direction, RequestId};

impl Journal {
    /// A peer can replace its route without a change to the local trust head.
    /// Check the stored capsule against the index from the same snapshot.
    pub(crate) fn routed_output(&self, id: RequestId, now: u64, index: &Index) -> Result<&[u8]> {
        let (packet, pending, contact) = self.checked_output(id, now)?;
        let route = index.lookup_on_side(Capsule::read(packet)?.binding, Side::Outgoing)?;
        let direction = if pending.incoming {
            Direction::Response
        } else {
            Direction::Request
        };
        if route.direction != direction
            || route.relationship != pending.relationship
            || route.recipient.device != contact.device
            || route.bundle != contact.pin
        {
            return Err(STALE);
        }
        Ok(packet)
    }
}
