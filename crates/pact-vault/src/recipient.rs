// SPDX-License-Identifier: MPL-2.0

use pact_crypto::{secure_storage::SecretItem, vault::digest};
use pact_types::{CapsuleBinding, ErrorCategory, Route};

mod codec;
mod route_codec;
mod routes;
mod time;

pub use routes::Side;
use routes::{Entry, Routes};
pub use time::BootTime;
use time::Window;

type Result<T> = std::result::Result<T, ErrorCategory>;
const STALE: ErrorCategory = ErrorCategory::StaleState;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;

#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) struct Binding {
    pub generation: u64,
    pub seed: [u8; 64],
    pub public: [u8; 64],
}

impl Binding {
    pub(crate) fn new(generation: u64, seed: &pact_crypto::secret::SecretBytes) -> Result<Self> {
        let public = pact_crypto::vault::recipient_public(seed)?;
        Ok(Self {
            generation,
            seed: digest(seed.expose_secret()),
            public: digest(&public),
        })
    }

    pub(crate) fn verify(&self, seed: &pact_crypto::secret::SecretBytes) -> Result<Vec<u8>> {
        if digest(seed.expose_secret()) != self.seed {
            return Err(INVALID);
        }
        let public = pact_crypto::vault::recipient_public(seed)?;
        if digest(&public) != self.public {
            return Err(INVALID);
        }
        Ok(public)
    }

    pub(crate) fn slot(self) -> SecretItem {
        if self.generation.is_multiple_of(2) {
            SecretItem::RecipientSeedB
        } else {
            SecretItem::RecipientSeedA
        }
    }
    pub(crate) fn opposite(self) -> SecretItem {
        if self.slot() == SecretItem::RecipientSeedA {
            SecretItem::RecipientSeedB
        } else {
            SecretItem::RecipientSeedA
        }
    }
}

pub(crate) struct Index {
    pub current: Binding,
    retiring: Option<(Binding, Window)>,
    routes: Routes,
}

impl Index {
    pub(crate) fn initial(current: Binding) -> Self {
        Self {
            current,
            retiring: None,
            routes: Routes::default(),
        }
    }

    pub(crate) fn overlaps(&self) -> bool {
        self.retiring.is_some()
    }

    pub(crate) fn retiring(&self) -> Option<u64> {
        self.retiring.as_ref().map(|(key, _)| key.generation)
    }

    pub(crate) fn close(&mut self) {
        if let Some((old, _)) = self.retiring.take() {
            self.routes.close(old.generation);
        }
    }

    pub(crate) fn observe(&mut self, now: Option<BootTime>) -> bool {
        let Some((_, window)) = self.retiring.as_mut() else {
            return false;
        };
        if let Some(now) = now.filter(|t| window.permits(*t)) {
            let changed = now.millis != window.latest;
            window.latest = now.millis;
            changed
        } else {
            self.close();
            true
        }
    }

    pub(crate) fn activate(&mut self, next: Binding, now: Option<BootTime>) -> Result<()> {
        let old = self.current;
        if self.overlaps()
            || old.generation.checked_add(1) != Some(next.generation)
            || next.seed == old.seed
            || next.public == old.public
        {
            return Err(INVALID);
        }
        self.current = next;
        if let Some(window) = now.and_then(Window::start) {
            self.retiring = Some((old, window));
        } else {
            self.routes.close(old.generation);
        }
        Ok(())
    }

    pub(crate) fn register(&mut self, route: Route, side: Side, public: &[u8]) -> Result<bool> {
        if public.len() != 1216 {
            return Err(INVALID);
        }
        if side == Side::Incoming
            && (route.generation != self.current.generation
                || digest(public) != self.current.public)
        {
            return Err(STALE);
        }
        self.routes.reserve(&Entry {
            route,
            side,
            public: digest(public),
        })
    }

    pub(crate) fn lookup(&self, header: CapsuleBinding) -> Result<Route> {
        self.lookup_on_side(header, Side::Incoming)
    }

    pub(crate) fn lookup_on_side(&self, header: CapsuleBinding, side: Side) -> Result<Route> {
        self.routes
            .0
            .iter()
            .find(|e| e.side == side && e.route.capsule == header)
            .map(|e| e.route)
            .ok_or(STALE)
    }

    pub(crate) fn route_hash(
        route: Route,
        side: Side,
        public: &[u8],
    ) -> Result<pact_types::PayloadHash> {
        let mut w = pact_codec::Writer::default();
        Entry {
            route,
            side,
            public: digest(public),
        }
        .write(&mut w)?;
        Ok(pact_types::PayloadHash::from_bytes(digest(&w.finish())))
    }

    #[cfg(feature = "test-exchange")]
    pub(crate) fn suspend_pair(&mut self, route: &Route) -> Result<()> {
        self.outgoing(route)?;
        self.routes.0.retain(|entry| {
            entry.side != Side::Outgoing
                || entry.route.relationship != route.relationship
                || entry.route.recipient != route.recipient
        });
        Ok(())
    }

    pub(crate) fn outgoing(&self, sealed: &Route) -> Result<()> {
        self.routes
            .contains(Side::Outgoing, sealed)
            .then_some(())
            .ok_or(STALE)
    }

    pub(crate) fn incoming(&self, route: &Route) -> Result<Binding> {
        if !self.routes.contains(Side::Incoming, route) {
            return Err(STALE);
        }
        if route.generation == self.current.generation {
            return Ok(self.current);
        }
        self.retiring
            .as_ref()
            .filter(|(old, _)| old.generation == route.generation)
            .map(|(old, _)| *old)
            .ok_or(STALE)
    }
}

#[cfg(test)]
mod tests;
