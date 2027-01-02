// SPDX-License-Identifier: MPL-2.0

use super::{Journal, Pairing, Result, Secret, Stale, TrialExchange, TrialStatus, digest, pin_mut};
use crate::{deferred::clock_moved, session::Session};
use pact_protocol::binding::{AddressedRequest, LocalTime};
use pact_trust::Reading;
use pact_types::{CapsuleBinding, Route};

impl Journal {
    pub(crate) fn tick_rotation(&mut self, now: Reading) -> Result<()> {
        self.tick_device(now)?;
        let available = self.device_keys.is_empty() || self.device_keys.overlap.is_some();
        let mut expired = Vec::new();
        for pin in &mut self.pins {
            if let Some(old) = &mut pin.rotation.retired {
                if available && old.permits(now) {
                    if clock_moved(old.last, now.elapsed) {
                        old.last = now.elapsed;
                    }
                } else {
                    if pin
                        .live
                        .as_ref()
                        .is_some_and(|l| l.status.open() && old.live_hash == digest(&l.content))
                    {
                        expired.push(pin.id);
                    }
                    pin.rotation.retired = None;
                }
            }
        }
        for id in expired {
            self.finish(&id, TrialStatus::Expired, None)?;
        }
        Ok(())
    }
}

impl Session {
    pub(crate) fn receive(
        &mut self,
        e: &TrialExchange,
        route: &mut Route,
        packet: &[u8],
    ) -> Result<(Secret, CapsuleBinding)> {
        if pact_codec::Capsule::read(packet)?.binding == route.capsule {
            return self.pairing.open(route, packet);
        }
        let id = route.relationship.as_bytes();
        let mut previous = Pairing::for_update(e, &self.journal, id, true)?;
        *route = previous.ready()?.route(route.direction, false);
        let result = previous.open(route, packet)?;
        self.pairing.used_previous = true;
        Ok(result)
    }

    pub(crate) fn bind_incoming(
        &mut self,
        e: &TrialExchange,
        content: &[u8],
        now: LocalTime,
    ) -> Result<AddressedRequest> {
        let current = self.pairing.ready()?;
        if !self.pairing.used_previous {
            return current.bind(content, false, now);
        }
        let id = current.relationship.as_bytes();
        let mut previous = Pairing::for_update(e, &self.journal, id, true)?;
        previous.bind_link(&self.journal)?;
        let bound = previous.ready()?.bind(content, false, now)?;
        pin_mut(&mut self.journal, id)?
            .rotation
            .retired
            .as_mut()
            .ok_or(Stale)?
            .live_hash = digest(content).to_vec();
        Ok(bound)
    }

    pub(crate) fn restore_request(
        &self,
        e: &TrialExchange,
        content: &[u8],
        outbound: bool,
        start: LocalTime,
    ) -> Result<AddressedRequest> {
        let current = self.pairing.ready()?;
        let id = current.relationship.as_bytes();
        if self
            .journal
            .active(id)?
            .rotation
            .retired
            .as_ref()
            .is_some_and(|r| r.live_hash == digest(content))
        {
            let mut previous = Pairing::for_update(e, &self.journal, id, true)?;
            previous.bind_link(&self.journal)?;
            previous.ready()?.bind(content, outbound, start)
        } else {
            current.bind(content, outbound, start)
        }
    }

    pub(crate) fn check_previous(&mut self, now: Reading) -> Result<()> {
        let id = self.pairing.ready()?.relationship.as_bytes();
        let old = pin_mut(&mut self.journal, id)?
            .rotation
            .retired
            .as_mut()
            .ok_or(Stale)?;
        if !old.permits(now) {
            return Err(Stale);
        }
        if clock_moved(old.last, now.elapsed) {
            old.last = now.elapsed;
        }
        if let Some(cut) = &mut self.journal.device_keys.overlap {
            if now.elapsed < cut.last {
                return Err(Stale);
            }
            if clock_moved(cut.last, now.elapsed) {
                cut.last = now.elapsed;
            }
        }
        Ok(())
    }
}
