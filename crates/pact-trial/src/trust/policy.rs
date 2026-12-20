// SPDX-License-Identifier: MPL-2.0

use super::{DeviceId, Event, Journal, Link, Log, Permission, Policy, Rejected, Result, Stale};
use crate::TrialStatus;
use pact_trust::Reading;

pub(super) struct State {
    pub version: u64,
    pub hash: [u8; 64],
    pub permission: Permission,
    pub status: &'static str,
}

impl Log {
    pub(super) fn contains(&self, change: &Event) -> bool {
        self.0.iter().any(|e| {
            e.version == change.version && e.state == change.state && e.previous == change.previous
        })
    }

    pub(super) fn insert(&mut self, change: Event) -> Result<()> {
        if self.contains(&change) || self.0.len() >= 65 {
            return Err(Rejected);
        }
        let pos = self.0.partition_point(|e| e.version <= change.version);
        self.0.insert(pos, change);
        Ok(())
    }
}

impl Link {
    pub(super) fn state(&self, j: &Journal) -> Result<State> {
        let mut state = State {
            version: 2,
            hash: Policy::new(j, self)?.initial()?,
            permission: Permission::Linked,
            status: "current",
        };
        for change in &self.log.0 {
            if change.version <= state.version {
                state.status = if self
                    .log
                    .0
                    .last()
                    .is_some_and(|e| e.version > change.version)
                {
                    "rollback"
                } else {
                    "conflict"
                };
                break;
            }
            if change.version != state.version.saturating_add(1) {
                state.status = "missing";
                break;
            }
            if change.previous != state.hash || state.permission == Permission::Revoked {
                state.status = "conflict";
                break;
            }
            state.version = change.version;
            state.hash = change.state;
            state.permission = change.permission;
        }
        Ok(state)
    }

    pub(super) fn assess(&self, j: &Journal, incoming: &Event) -> Result<&'static str> {
        let current = self.state(j)?;
        if self.log.contains(incoming) {
            return Ok(
                if incoming.version < current.version && current.status == "current" {
                    "older"
                } else {
                    current.status
                },
            );
        }
        if matches!(current.status, "conflict" | "rollback")
            || current.permission == Permission::Revoked
        {
            return Err(Stale);
        }
        if incoming.version < current.version {
            return Ok("rollback");
        }
        if incoming.version == current.version
            || self.log.0.iter().any(|e| e.version == incoming.version)
        {
            return Ok("conflict");
        }
        if incoming.version > current.version.saturating_add(1) {
            return Ok("missing");
        }
        if incoming.previous != current.hash {
            return Ok("conflict");
        }
        Ok("current")
    }
}

impl Journal {
    pub(super) fn commit_change(&mut self, index: usize, event: Event, now: Reading) -> Result<()> {
        let link = self.links.get_mut(index).ok_or(Rejected)?;
        link.log.insert(event)?;
        let secondary = link.secondary;
        let state = self.links.get(index).ok_or(Rejected)?.state(self)?;
        let local = self.local_card()?.device == secondary;
        let affected: Vec<_> = self
            .pins
            .iter()
            .filter(|p| !p.revoked && (local || p.device == secondary))
            .map(|p| p.id)
            .collect();
        for id in affected {
            if !local && state.permission == Permission::Revoked {
                self.revoke(&id, &[], now)?;
            } else {
                self.introductions.invalidate(&id);
                let pin = self.pins.iter_mut().find(|p| p.id == id).ok_or(Rejected)?;
                if pin.live.as_ref().is_some_and(|l| l.status.open()) {
                    self.finish(&id, TrialStatus::Cancelled, None)?;
                } else {
                    pin.live = None;
                }
            }
        }
        Ok(())
    }

    // Only the endpoints of the accepted link share this scope. Sending its
    // hash to an unrelated peer would disclose a stable cross-contact tag.
    pub(crate) fn link_head(&self, peer: DeviceId) -> Result<Option<pact_protocol::TrustHead>> {
        use pact_types::{TrustStateHash, TrustStateVersion};
        for link in &self.links {
            if link.log.0.is_empty() || (link.primary != peer && link.secondary != peer) {
                continue;
            }
            let local = self.local_card()?.device;
            if local != link.primary && local != link.secondary {
                continue;
            }
            let state = link.state(self)?;
            return Ok(Some(pact_protocol::TrustHead {
                version: TrustStateVersion::new(state.version).ok_or(Rejected)?,
                state_hash: TrustStateHash::from_bytes(state.hash),
            }));
        }
        Ok(None)
    }

    pub(crate) fn check_operation(
        &self,
        local: DeviceId,
        peer: DeviceId,
        contact_check: bool,
    ) -> Result<()> {
        for link in &self.links {
            if link.log.0.is_empty() || (local != link.secondary && peer != link.secondary) {
                continue;
            }
            let state = link.state(self)?;
            if state.permission == Permission::Revoked
                || state.status != "current"
                || (state.permission == Permission::Checks && !contact_check)
            {
                return Err(Stale);
            }
        }
        Ok(())
    }
}
