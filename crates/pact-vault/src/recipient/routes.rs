// SPDX-License-Identifier: MPL-2.0

use pact_types::{ErrorCategory, Route};

/// Origin of a binding that the pairing layer has authenticated.
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Side {
    /// The local device is the recipient.
    Incoming,
    /// The peer is the recipient.
    Outgoing,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) struct Entry {
    pub side: Side,
    pub route: Route,
    pub public: [u8; 64],
}

impl Entry {
    fn local(&self) -> pact_types::Endpoint {
        match self.side {
            Side::Incoming => self.route.recipient,
            Side::Outgoing => self.route.sender,
        }
    }
}

pub(super) const LIMIT: u64 = 10;

#[derive(Default)]
pub(super) struct Routes(pub Vec<Entry>);

impl Routes {
    pub(super) fn contains(&self, side: Side, route: &Route) -> bool {
        self.0.iter().any(|e| e.side == side && &e.route == route)
    }

    pub(super) fn close(&mut self, generation: u64) {
        self.0
            .retain(|e| e.side != Side::Incoming || e.route.generation != generation);
    }

    pub(super) fn reserve(&mut self, entry: &Entry) -> Result<bool, ErrorCategory> {
        let route = entry.route;
        if route.generation == 0
            || route.capsule.profile != 2
            || route.capsule.reference.as_bytes() == &[0; 32]
            || route.sender.device == route.recipient.device
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        for current in &self.0 {
            if current == entry {
                return Ok(false);
            }
            if current.route.capsule.reference == route.capsule.reference {
                return Err(ErrorCategory::InvalidEvidence);
            }
            if entry.local() != current.local() {
                return Err(ErrorCategory::InvalidEvidence);
            }
            if entry.side == current.side
                && route.recipient.device == current.route.recipient.device
            {
                if (entry.public == current.public)
                    != (route.generation == current.route.generation)
                {
                    return Err(ErrorCategory::InvalidEvidence);
                }
                check_peer(&current.route, &route)?;
            }
        }
        self.0.retain(|current| {
            entry.side != Side::Outgoing
                || current.side != Side::Outgoing
                || current.route.recipient.device != route.recipient.device
                || current.route.generation == route.generation
        });
        if u64::try_from(self.0.len()).map_err(|_| ErrorCategory::StorageFailure)? >= LIMIT {
            return Err(ErrorCategory::StorageFailure);
        }
        self.0.push(*entry);
        Ok(true)
    }
}

fn check_peer(old: &Route, new: &Route) -> Result<(), ErrorCategory> {
    if old.recipient != new.recipient
        || new.generation < old.generation
        || (old.bundle == new.bundle) != (old.generation == new.generation)
        || (old.generation == new.generation
            && old.relationship == new.relationship
            && old.sender == new.sender
            && old.direction == new.direction)
    {
        return Err(ErrorCategory::StaleState);
    }
    Ok(())
}
