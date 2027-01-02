// SPDX-License-Identifier: MPL-2.0

//! Signed changes to an already verified link. Each accepted link has its
//! own history. As for links, the sender transfers evidence explicitly.

mod event;
mod policy;

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, TrialManagement,
    devices::{Authorization, Link},
    error::Result,
    journal::{Journal, reading},
    pairing::fingerprint,
    signer::local_time,
};
use event::{Event, Policy};
use pact_codec::{Reader, Writer};
use pact_types::DeviceId;

#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) enum Permission {
    Linked = 0,
    Full = 1,
    Checks = 2,
    Revoked = 3,
}

impl Permission {
    fn value(self) -> u64 {
        match self {
            Self::Linked => 0,
            Self::Full => 1,
            Self::Checks => 2,
            Self::Revoked => 3,
        }
    }

    fn label(self) -> &'static str {
        match self {
            Self::Linked => "linked",
            Self::Full => "full",
            Self::Checks => "checks",
            Self::Revoked => "revoked",
        }
    }
}

/// A transferable, signed change. Version two is the original device link.
#[derive(uniffi::Record)]
pub struct TrialTrustEvent {
    /// Position in the history of this primary and secondary.
    pub version: u64,
    /// One of linked, checks, full and revoked.
    pub permission: String,
    /// Original evidence for inspection or authorized delivery. Empty for other readers.
    pub packet: Vec<u8>,
}

/// A view of one policy and the evidence available on this installation.
#[derive(uniffi::Record)]
pub struct TrialTrustHistory {
    /// Fingerprint of the sole managing device.
    pub primary_id: String,
    /// Name on the accepted primary card.
    pub primary_name: String,
    /// Fingerprint of the affected secondary.
    pub secondary_id: String,
    /// Name on the accepted secondary card.
    pub secondary_name: String,
    /// Only the primary can issue a successor under this policy.
    pub can_manage: bool,
    /// A managing primary can only revoke a blocked device or use its last slot to revoke.
    pub revocation_only: bool,
    /// True if the local phone is subject to the restrictions of this policy.
    pub local_secondary: bool,
    /// Current, missing, older, conflict, rollback or blocked in lower case.
    pub status: String,
    /// Highest contiguous version after this action. During inspection this is a preview.
    pub version: u64,
    /// Link followed by updates. Inspection puts the incoming change last.
    pub events: Vec<TrialTrustEvent>,
}

impl Event {
    fn view(&self, include_packet: bool) -> TrialTrustEvent {
        TrialTrustEvent {
            version: self.version,
            permission: self.permission.label().into(),
            packet: if include_packet {
                self.packet.clone()
            } else {
                Vec::new()
            },
        }
    }
}

#[derive(Default)]
pub(crate) struct Log(Vec<Event>);

impl Journal {
    /// A terminal packet and its CBOR length, the version-six envelope and
    /// at most 64 extra pin wrappers. Leave the self-revocation budget intact.
    pub(crate) fn trust_reserve(&self) -> usize {
        self.links
            .iter()
            .filter(|l| !l.log.terminal())
            .count()
            .saturating_mul(event::MAX_PACKET + 256)
    }

    pub(crate) fn has_events(&self) -> bool {
        self.links.iter().any(|l| !l.log.0.is_empty())
    }

    pub(crate) fn write_events(&self, w: &mut Writer) -> Result<()> {
        let count = self.links.iter().map(|l| l.log.0.len()).sum::<usize>();
        w.array(u64::try_from(count).map_err(|_| Rejected)?)?;
        for event in self.links.iter().flat_map(|l| &l.log.0) {
            w.bytes(&event.packet)?;
        }
        Ok(())
    }

    /// Skips the events of an outdated journal: they bind an earlier link.
    pub(crate) fn skip_events(r: &mut Reader<'_>) -> Result<()> {
        for _ in 0..r.array_in(0..=32 * event::MAX_VERSION)? {
            r.bytes(event::MAX_PACKET)?;
        }
        Ok(())
    }

    pub(crate) fn read_events(&mut self, r: &mut Reader<'_>, version: u64) -> Result<()> {
        let minimum = u64::from(version == 6);
        for _ in 0..r.array_in(minimum..=32 * event::MAX_VERSION)? {
            let (index, event) = Event::read(self, r.bytes(event::MAX_PACKET)?.to_vec())?;
            self.links
                .get_mut(index)
                .ok_or(Rejected)?
                .log
                .insert(event)?;
        }
        for link in &self.links {
            let state = link.state(self)?;
            if state.permission == Permission::Revoked
                && self
                    .pins
                    .iter()
                    .any(|p| p.device == link.secondary && !p.revoked)
            {
                return Err(Rejected);
            }
        }
        Ok(())
    }

    pub(crate) fn display_trust(&self, index: usize) -> Result<TrialTrustHistory> {
        let link = self.links.get(index).ok_or(Rejected)?;
        self.trust_view(link, &link.state(self)?)
    }

    fn trust_view(&self, link: &Link, state: &policy::State) -> Result<TrialTrustHistory> {
        let info = link.display(self)?;
        let local = self.local_card()?.device;
        let mut events = vec![TrialTrustEvent {
            version: 2,
            permission: "linked".into(),
            packet: info.event,
        }];
        events.extend(link.log.0.iter().map(|e| e.view(local == link.primary)));
        let blocked = !link.active(self) || state.permission == Permission::Revoked;
        Ok(TrialTrustHistory {
            primary_id: info.primary_id,
            secondary_id: info.secondary_id,
            primary_name: info.primary_name,
            secondary_name: info.secondary_name,
            version: state.version,
            status: if blocked && matches!(state.status, "current" | "older") {
                "blocked"
            } else {
                state.status
            }
            .into(),
            can_manage: state.permission != Permission::Revoked
                && state.status == "current"
                && local == link.primary,
            revocation_only: blocked || state.version >= event::MAX_VERSION - 1,
            local_secondary: local == link.secondary,
            events,
        })
    }

    fn preview(&self, packet: Vec<u8>) -> Result<(usize, Event, TrialTrustHistory)> {
        let (idx, event) = Event::read(self, packet)?;
        let link = self.links.get(idx).ok_or(Rejected)?;
        let mut view = self.trust_view(link, &link.assess(self, &event)?)?;
        view.events.push(event.view(true));
        Ok((idx, event, view))
    }
}

#[uniffi::export]
impl TrialExchange {
    /// List links and the complete locally verified history, including lost devices.
    ///
    /// # Errors
    /// Fails if the store is unavailable or stale.
    pub fn trust_history(&self) -> Result<Vec<TrialTrustHistory>> {
        self.run(|s| {
            (0..s.journal.links.len())
                .map(|i| s.journal.display_trust(i))
                .collect()
        })
    }

    /// Verify the proposed action and display the two pinned identities.
    /// This step cannot change trust.
    ///
    /// # Errors
    /// Rejects invalid signatures, unknown links and untrusted authorities.
    pub fn inspect_trust(&self, packet: Vec<u8>) -> Result<TrialTrustHistory> {
        self.run(move |s| Ok(s.journal.preview(packet)?.2))
    }

    /// After confirmation, verify again and commit before reporting success.
    ///
    /// # Errors
    /// Rejects unverified evidence and failures to commit.
    pub fn apply_trust(&self, packet: Vec<u8>) -> Result<TrialTrustHistory> {
        self.run(move |s| {
            let (idx, event, _) = s.journal.preview(packet)?;
            if s.journal
                .links
                .get(idx)
                .ok_or(Rejected)?
                .log
                .contains(&event)
            {
                return s.journal.display_trust(idx);
            }
            s.journal
                .commit_change(idx, event, reading(local_time(self)?)?)?;
            s.deselect();
            s.journal.display_trust(idx)
        })
    }

    /// Restrict the linked device, restore ordinary operations or revoke it.
    /// No event grants a new route or permission to manage other devices.
    ///
    /// # Errors
    /// Fails on a stale policy, a wrong device, cancellation or a failed write.
    pub fn change_trust(
        &self,
        primary_id: String,
        secondary_id: String,
        permission: String,
        signer: Box<dyn TrialManagement>,
    ) -> Result<Vec<u8>> {
        self.run(move |s| {
            let journal = &mut s.journal;
            let (idx, link) = journal
                .links
                .iter()
                .enumerate()
                .find(|(_, l)| {
                    fingerprint(l.primary.as_bytes()) == primary_id
                        && fingerprint(l.secondary.as_bytes()) == secondary_id
                })
                .ok_or(Rejected)?;
            let current = journal.display_trust(idx)?;
            if !current.can_manage {
                return Err(Stale);
            }
            let state = link.state(journal)?;
            let permission = match permission.as_str() {
                "full" => Permission::Full,
                "checks" => Permission::Checks,
                "revoked" => Permission::Revoked,
                _ => return Err(Rejected),
            };
            if state.permission == permission
                || (current.revocation_only && permission != Permission::Revoked)
            {
                return Err(Stale);
            }
            let mut auth = Authorization::new(self, signer.as_ref(), &journal.original)?;
            let packet = Event::sign(
                &Policy::new(journal, link)?,
                &mut auth,
                state.version.checked_add(1).ok_or(Rejected)?,
                state.hash,
                permission,
            )?;
            let (index, event) = Event::read(journal, packet.clone())?;
            if index != idx {
                return Err(Rejected);
            }
            journal.commit_change(idx, event, reading(local_time(self)?)?)?;
            s.deselect();
            Ok(packet)
        })
    }
}
