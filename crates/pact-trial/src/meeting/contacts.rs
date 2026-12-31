// SPDX-License-Identifier: MPL-2.0

//! The rules of the pairing registry for the stored contacts.

use super::{
    items::{DOMAIN, Former, Met, Terms, core, state},
    state::Choice,
};
use crate::{
    TrialStatus,
    error::{
        Result,
        TrialError::{Rejected, Stale, Unavailable},
    },
    identity::{Card, Enrollment},
    journal::{Journal, Pin, Secret},
};
use pact_protocol::pairing::{KnownDevice, Party, refuse_known_relationship};
use pact_trust::Reading;
use pact_types::{RelationshipId, RoutingReference};

const MAX_CONTACTS: usize = 64;

fn routes(pin: &Pin) -> Result<[RoutingReference; 2]> {
    Ok([
        Enrollment::read(&pin.sent)?.route,
        Enrollment::read(&pin.received)?.route,
    ])
}

/// The stored values of one contact: the current relationship and the ended ones.
fn describe(pin: &Pin) -> Result<Vec<KnownDevice>> {
    let card = Card::read(&pin.peer)?;
    let bundle = core(&card)?;
    let current = KnownDevice {
        member: card.member(),
        device: card.device,
        bundle_hash: bundle.hash(DOMAIN)?,
        state: state(&bundle)?.hash(DOMAIN)?,
        bundle,
        biometric: pin.biometric.peer.clone(),
        relationship: RelationshipId::from_bytes(pin.id),
        routes: routes(pin)?,
        active: !pin.revoked,
    };
    let former = pin.met.iter().flat_map(|met| &met.former);
    let mut known: Vec<_> = former
        .map(|old| KnownDevice {
            relationship: RelationshipId::from_bytes(old.id),
            routes: old.routes,
            active: false,
            ..current.clone()
        })
        .collect();
    known.push(current);
    Ok(known)
}

impl Pin {
    /// Whether the new relationship takes the place of this one. The peer must
    /// show the same card, with the same name. A meeting also completes a
    /// remote contact (ADR-046).
    pub(super) fn gives_way(&self, choice: &Choice, peer: &[u8]) -> bool {
        let selected = match choice {
            Choice::New => self.remote.is_some(),
            Choice::Change(id) => self.id == *id,
            Choice::Replace(_) => false,
        };
        selected && !self.revoked && self.peer == peer
    }
}

impl Journal {
    /// Refuses a choice that cannot succeed, before the phones exchange codes.
    /// A device link needs the pairing of its two devices, so it stays.
    pub(super) fn check_choice(&self, choice: &Choice) -> Result<()> {
        if let Some(id) = choice.contact() {
            let pin = self.active(id)?;
            if self.links.iter().any(|link| link.has(pin.device)) {
                return Err(Rejected);
            }
            if matches!(choice, Choice::Change(_)) {
                let used = pin.met.as_ref().map_or(0, |met| met.former.len());
                return if used < Met::MAX_FORMER {
                    Ok(())
                } else {
                    Err(Unavailable)
                };
            }
        }
        let remote = |pin: &Pin| pin.remote.is_some() && !pin.revoked;
        if self.pins.len() < MAX_CONTACTS || self.pins.iter().any(remote) {
            Ok(())
        } else {
            Err(Unavailable)
        }
    }

    fn earlier(&self, choice: &Choice, peer: &[u8]) -> Option<usize> {
        self.pins.iter().position(|pin| pin.gives_way(choice, peer))
    }

    /// Checks the peer against all stored contacts, also the blocked ones. The
    /// keys of a remote contact that this meeting completes are not new. Its
    /// routes and its relationship must still not occur again.
    pub(super) fn admit_met(
        &self,
        choice: &Choice,
        relationship: Option<RelationshipId>,
        card: &Card,
        peer: &Party,
    ) -> Result<()> {
        self.check_choice(choice)?;
        let earlier = self.earlier(choice, &card.bytes);
        if earlier.is_none() {
            if matches!(choice, Choice::Change(_)) {
                return Err(Rejected);
            }
            if self.pins.len() >= MAX_CONTACTS {
                return Err(Unavailable);
            }
        }
        let (mut known, mut completed) = (Vec::new(), Vec::new());
        for (index, pin) in self.pins.iter().enumerate() {
            let values = describe(pin)?;
            if *choice == Choice::New && earlier == Some(index) {
                completed = values;
            } else {
                known.extend(values);
            }
        }
        choice.action(&known)?.check(peer, &known)?;
        let route = &peer.offer().route;
        if completed.iter().any(|old| old.routes.contains(route)) {
            return Err(Rejected);
        }
        if let Some(id) = relationship {
            refuse_known_relationship(id, &known)?;
            refuse_known_relationship(id, &completed)?;
            let routes = Enrollment::read(&Terms::of(peer).enrollment(id)?)?;
            for pin in &self.pins {
                if pin.rotation.conflicts(&routes)? {
                    return Err(Rejected);
                }
            }
        }
        Ok(())
    }

    /// Stores the contact after all messages of the peer were verified. The
    /// earlier relationship or the replaced contact ends in the same commit.
    pub(super) fn store_met(&mut self, mut next: Pin, choice: &Choice, now: Reading) -> Result<()> {
        self.prepare_new_route(&mut next)?;
        if !self.remote.is_empty() && crate::remote::involves(&self.remote, &next.peer, &next.id)? {
            self.remote = Secret::default();
        }
        if let Some(index) = self.earlier(choice, &next.peer) {
            return self.supersede(index, next);
        }
        match choice {
            Choice::New => (),
            Choice::Replace(id) => self.revoke(id, &[], now)?,
            Choice::Change(_) => return Err(Stale),
        }
        if self.pins.len() >= MAX_CONTACTS {
            return Err(Unavailable);
        }
        self.pins.push(next);
        Ok(())
    }

    /// Puts the new relationship with a device in the place of the earlier one.
    /// The history keeps its rows. A consent for the circle ends.
    fn supersede(&mut self, index: usize, mut next: Pin) -> Result<()> {
        let old = self.pins.get(index).ok_or(Stale)?;
        let id = old.id;
        if old.live.as_ref().is_some_and(|live| live.status.open()) {
            self.finish(&id, TrialStatus::Cancelled, None)?;
        }
        self.introductions.forget(&id);
        self.circle.remove(&id);
        self.seen.retain(|(relationship, _)| *relationship != id);
        if let Some(alias) = self.aliases.remove(&id) {
            self.aliases.insert(next.id, alias);
        }
        let old = self.pins.get_mut(index).ok_or(Stale)?;
        let met = next.met.as_mut().ok_or(Rejected)?;
        met.former = old
            .met
            .as_mut()
            .map_or_else(Vec::new, |met| std::mem::take(&mut met.former));
        met.former.push(Former {
            id,
            routes: routes(old)?,
        });
        next.rotation.keep_used(&mut old.rotation)?;
        let check = old.remote.take().map(|check| (id, check));
        next.previous = check.or_else(|| old.previous.take());
        *old = next;
        Ok(())
    }
}
