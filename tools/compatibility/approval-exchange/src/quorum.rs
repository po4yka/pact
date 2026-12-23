// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{
        Exchange,
        ExchangeError::{Rejected, Stale},
        Result,
    },
    capsule,
    journal::Journal,
    pairing::{fingerprint, management},
};
use hpke::Deserializable;
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_types::{ErrorCategory::InvalidEvidence, Route};
use pact_vault::{TrialPolicy, TrialResult};
use zeroize::Zeroizing;

mod api;
mod envelope;
mod event;
mod roster;
#[cfg(test)]
mod tests;
use QuorumRole::{Collector, Reader as ReaderRole, Relay, Voter};
use envelope::Envelope;
use event::Event;
use roster::Roster;

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, uniffi::Enum)]
pub enum QuorumRole {
    Collector,
    Voter,
    Relay,
    Reader,
}

impl QuorumRole {
    fn read(r: &mut Reader<'_>) -> Result<Self> {
        match r.uint()? {
            0 => Ok(Collector),
            1 => Ok(Voter),
            2 => Ok(Relay),
            3 => Ok(ReaderRole),
            _ => Err(Rejected),
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum QuorumScope {
    Identity,
    Relationship,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum QuorumResult {
    Applied,
    Duplicate,
    Conflict,
}

struct Outgoing {
    id: u8,
    route: Route,
    event: [u8; 64],
    hash: [u8; 64],
    vote: bool,
}

struct Accepted {
    event: [u8; 64],
    envelope: Zeroizing<Vec<u8>>,
}

pub(crate) struct Trial {
    roster: Roster,
    pins: Option<TrialPolicy>,
    own: Option<Zeroizing<Vec<u8>>>,
    accepted: Option<Accepted>,
    outgoing: Option<Outgoing>,
    exports: std::collections::BTreeMap<QuorumRole, [u8; 64]>,
}

impl Trial {
    fn pins(&self) -> Result<&TrialPolicy> {
        self.pins.as_ref().ok_or(Stale)
    }

    fn confirm(&mut self, e: &Exchange) -> Result<String> {
        if self.pins.is_some() {
            return Err(Stale);
        }
        let pins = self.roster.pin(e)?;
        self.pins = Some(pins);
        let scope = match self.roster.scope {
            QuorumScope::Identity => e
                .language
                .choose("the test identity", "всей тестовой идентичности"),
            QuorumScope::Relationship => e
                .language
                .choose("only the relationship with Relay", "связи с Посредником"),
        };
        let voter = fingerprint(pins.devices[1].0.as_bytes());
        Ok(match e.language {
            crate::ExchangeLanguage::English => format!(
                "Version 1 to 2 for {scope}. Remove test approval permission from Voter ({voter}). Both management permissions remain. Collector and Voter must both sign. No payment is authorized."
            ),
            crate::ExchangeLanguage::Russian => format!(
                "Смена версии 1 на 2 для {scope}. Отозвать у Голосующего ({voter}) право тестового подтверждения. Оба права управления сохранятся. Нужны подписи Сборщика и Голосующего. Этот тест не разрешает никаких платежей."
            ),
        })
    }

    fn proposed(&self) -> Result<Event> {
        Event::new(
            self.pins()?,
            self.roster.scope,
            self.roster.reference(Collector)?,
        )
    }

    fn vote(&mut self, e: &Exchange, journal: &Journal) -> Result<Option<Vec<u8>>> {
        let local = self.roster.role;
        if !matches!(local, Collector | Voter) {
            return Err(Rejected);
        }
        let event = self.proposed()?;
        let tbs = event.object(&self.roster, self.pins()?, local)?;
        e.vault.reserve_trial_vote(self.pins()?, event.hash)?;
        let vote = management::endorse(e, self.roster.card(local)?, &tbs)?;
        if local == Collector {
            self.own = Some(vote);
            return Ok(None);
        }
        let clear = Envelope {
            body: &event.body,
            votes: vec![capsule::parse(&vote)?],
        }
        .encode()?;
        Ok(Some(
            self.export(e, journal, Collector, event.hash, &clear)?,
        ))
    }

    fn export(
        &mut self,
        e: &Exchange,
        journal: &Journal,
        to: QuorumRole,
        event: [u8; 64],
        clear: &[u8],
    ) -> Result<Vec<u8>> {
        if self.outgoing.is_some() {
            return Err(Stale);
        }
        let vote = self.roster.role == Voter;
        let route = self.roster.route(self.roster.role, to)?;
        e.vault
            .check_trial_export(self.pins()?, event, vote, &route)?;
        let id = to as u8;
        let packet = if let Some(hash) = self.exports.get(&to) {
            journal.read(id, hash)?
        } else {
            let packet = capsule::seal(&self.roster.card(to)?.encryption, &route, clear)?;
            e.save(journal, id, &packet)?;
            self.exports.insert(to, digest(&packet));
            packet
        };
        self.outgoing = Some(Outgoing {
            id,
            route,
            event,
            hash: digest(&packet),
            vote,
        });
        Ok(packet)
    }

    fn handoff(&mut self, e: &Exchange, journal: &Journal, packet: &[u8]) -> Result<()> {
        let sent = self.outgoing.take().ok_or(Stale)?;
        e.vault
            .check_trial_export(self.pins()?, sent.event, sent.vote, &sent.route)?;
        if journal.read(sent.id, &sent.hash)? != packet {
            return Err(Stale);
        }
        Ok(())
    }

    fn open(&self, e: &Exchange, from: QuorumRole, packet: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
        let route = self.roster.route(from, self.roster.role)?;
        if pact_codec::Capsule::read(packet)?.binding != route.capsule {
            return Err(Rejected);
        }
        let (_, clear) = e.vault.receive(packet, |seed, selected, bytes| {
            if *selected != route {
                return Err(InvalidEvidence);
            }
            let key =
                capsule::Private::from_bytes(seed.expose_secret()).map_err(|_| InvalidEvidence)?;
            capsule::open(&key, selected, bytes).map_err(|_| InvalidEvidence)
        })?;
        Ok(clear)
    }

    fn collect(&mut self, e: &Exchange, packet: &[u8]) -> Result<QuorumResult> {
        if self.roster.role != Collector {
            return Err(Rejected);
        }
        let own = capsule::parse(self.own.as_ref().ok_or(Stale)?)?;
        let clear = self.open(e, Voter, packet)?;
        let mut partial = Envelope::read(&clear, 1)?;
        if partial.body != self.proposed()?.body.as_slice() {
            return Err(Rejected);
        }
        partial.votes.insert(0, own);
        self.apply_verified(e, partial.encode()?)
    }

    fn apply_verified(&mut self, e: &Exchange, clear: Zeroizing<Vec<u8>>) -> Result<QuorumResult> {
        let pins = self.pins()?;
        let threshold = pins.devices.len();
        let envelope = Envelope::read(&clear, threshold as u64)?;
        let event = Event::read(envelope.body, pins, self.roster.scope)?;
        let permitted = |role| -> Result<_> {
            Ok((
                self.roster.card(role)?,
                event.object(&self.roster, pins, role)?,
            ))
        };
        envelope.verify(&[permitted(Collector)?, permitted(Voter)?], threshold)?;
        match e.vault.apply_trial_event(pins, event.hash)? {
            TrialResult::Applied => {
                self.accepted = Some(Accepted {
                    event: event.hash,
                    envelope: clear,
                });
                Ok(QuorumResult::Applied)
            }
            TrialResult::Duplicate => Ok(QuorumResult::Duplicate),
            TrialResult::Conflict => {
                self.accepted = None;
                self.outgoing = None;
                Ok(QuorumResult::Conflict)
            }
        }
    }

    fn apply(&mut self, e: &Exchange, packet: &[u8]) -> Result<QuorumResult> {
        let from = match self.roster.role {
            Relay | Voter => Collector,
            ReaderRole if self.roster.scope == QuorumScope::Identity => Relay,
            _ => return Err(Rejected),
        };
        let clear = self.open(e, from, packet)?;
        self.apply_verified(e, clear)
    }

    fn send(&mut self, e: &Exchange, journal: &Journal, to: QuorumRole) -> Result<Vec<u8>> {
        match (self.roster.role, to) {
            (Collector, Voter | Relay) => (),
            (Relay, ReaderRole)
                if self.roster.scope == QuorumScope::Identity && self.roster.circle => {}
            _ => return Err(Rejected),
        }
        let accepted = self.accepted.take().ok_or(Stale)?;
        let packet = self.export(e, journal, to, accepted.event, &accepted.envelope)?;
        self.accepted = Some(accepted);
        Ok(packet)
    }
}
