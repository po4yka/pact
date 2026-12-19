// SPDX-License-Identifier: MPL-2.0

//! The broker sends no contact data to the secondary before a verified consent.
//! The last three packets use direct routes and never pass through the broker.

use super::{
    Card, Id, Journal, MAX_PACKET, Pending, Rejected, Result, Secret, Stale, TrialExchange,
    wire::{self, Message, fields, split},
};
use crate::{
    capsule,
    devices::{Authorization, Setup},
    pairing::Pairing,
};
use pact_crypto::vault::digest;
use pact_protocol::binding::Direction;
use pact_trust::Reading;
use zeroize::Zeroizing;

fn reject_existing(j: &Journal, peer: &Card) -> Result<()> {
    let local = j.local_card()?;
    if local.shares_signing_key(peer)
        || local.device == peer.device
        || local.encryption == peer.encryption
        || local.nonce == peer.nonce
    {
        return Err(Rejected);
    }
    for pin in &j.pins {
        let old = Card::read(&pin.peer)?;
        if peer.device == old.device
            || peer.shares_signing_key(&old)
            || peer.encryption == old.encryption
            || peer.nonce == old.nonce
        {
            return Err(Rejected);
        }
    }
    Ok(())
}

fn verify_offer(p: &Pending, bytes: &[u8], from: &Card, to: &Card) -> Result<Secret> {
    let offer = Message::read(bytes)?;
    if offer.step != 10 || offer.context != p.context {
        return Err(Rejected);
    }
    offer.verify(from, to)?;
    Ok(offer.body)
}

fn incoming(
    ex: &TrialExchange,
    j: &Journal,
    id: &[u8],
    packet: &[u8],
    p: Option<&Pending>,
) -> Result<(Message, Secret)> {
    if packet.len() > MAX_PACKET {
        return Err(Rejected);
    }
    let clear = if let Some(p) = p.filter(|p| matches!(p.step, 4 | 6 | 7)) {
        let profile = j.profile.as_ref().ok_or(Stale)?;
        let route = wire::direct(&Card::read(&p.peer)?, &j.local_card()?, &p.sent, &p.context)?;
        capsule::open(&capsule::derive(&profile.seed).0, &route, packet)?.0
    } else {
        let route_id = if let Some(p) = p.filter(|p| p.step == 1) {
            &p.contact
        } else {
            id
        };
        let mut pair = wire::paired(ex, j, route_id)?;
        let route = pair.ready()?.route(Direction::Request, false);
        pair.open(&route, packet)?.0
    };
    let msg = Message::read(&clear)?;
    Ok((msg, clear))
}

pub(super) struct Turn {
    pub p: Pending,
    pub step: u32,
    data: Secret,
}

impl Turn {
    pub(super) fn parse(
        ex: &TrialExchange,
        j: &Journal,
        id: &[u8],
        packet: &[u8],
        now: Reading,
    ) -> Result<Self> {
        let pending = j.introductions.pending.as_ref();
        let (msg, raw) = incoming(ex, j, id, packet, pending)?;
        let local = j.local_card()?;
        let primary = Card::read(&super::in_person(j, id)?.peer)?;
        let mut p = if let Some(p) = pending {
            if id != p.primary || p.context != msg.context {
                return Err(Rejected);
            }
            p.available(j)?;
            let sender = match (p.step, msg.step) {
                (1, 2) | (4, 6) | (6, 7) | (7, 8) => Card::read(&p.peer)?,
                (2, 5) | (3, 4) => primary,
                _ => return Err(Rejected),
            };
            msg.verify(&sender, &local)?;
            p.clone()
        } else {
            j.introductions.check_new(&msg.context)?;
            msg.verify(&primary, &local)?;
            Self::initial(
                j,
                id.try_into().map_err(|_| Rejected)?,
                &msg,
                &primary,
                &local,
                now,
            )?
        };
        p.check(now)?;
        p.previous = digest(packet);
        let step = msg.step;
        let data = Self::checked_data(&mut p, j, msg, raw)?;
        Ok(Self { p, step, data })
    }

    fn checked_data(p: &mut Pending, j: &Journal, msg: Message, raw: Secret) -> Result<Secret> {
        let data = match msg.step {
            1 | 3 => Secret::default(),
            2 if msg.body.is_empty() => raw,
            4 | 5 => {
                let peer = Card::read(&p.peer)?;
                let received = if msg.step == 4 {
                    verify_offer(
                        p,
                        &msg.body,
                        &Card::read(&j.active(&p.primary)?.peer)?,
                        &peer,
                    )?
                } else {
                    verify_offer(p, &msg.body, &peer, &j.local_card()?)?
                };
                if msg.step == 5
                    && let Some(pin) = p.recovery_pin(j)?
                {
                    if pin.received != received {
                        return Err(Rejected);
                    }
                } else {
                    wire::unique(j, &received)?;
                }
                p.received = received;
                msg.body
            }
            6 => {
                let (reply, challenge) = split(&msg.body)?;
                let (offer, enrol) = split(reply)?;
                if offer != digest(&p.sent) || challenge.len() != 32 {
                    return Err(Rejected);
                }
                wire::unique(j, enrol)?;
                p.received = Zeroizing::new(enrol.to_vec());
                Zeroizing::new(digest(challenge).to_vec())
            }
            7 | 8 => p.verify_ack(&msg)?,
            _ => return Err(Rejected),
        };
        Ok(data)
    }

    fn initial(
        j: &Journal,
        id: Id,
        msg: &Message,
        primary: &Card,
        local: &Card,
        now: Reading,
    ) -> Result<Pending> {
        let ctx = &msg.context;
        if primary.hash != ctx.primary || !now.permits(now, ctx.expires) {
            return Err(Rejected);
        }
        let (peer, event) = match msg.step {
            1 if local.hash == ctx.contact && j.active(&id)?.head == ctx.head => {
                let setup = Setup::candidate(j, &msg.body)?;
                if setup.primary.hash != ctx.primary || setup.secondary.hash != ctx.secondary {
                    return Err(Rejected);
                }
                (setup.secondary, msg.body.to_vec())
            }
            3 if local.hash == ctx.secondary => {
                let (card, consent) = split(&msg.body)?;
                let contact = Card::read(card)?;
                let proof = Message::read(consent)?;
                if contact.hash != ctx.contact
                    || proof.context != *ctx
                    || proof.step != 2
                    || !proof.body.is_empty()
                {
                    return Err(Rejected);
                }
                proof.verify(&contact, primary)?;
                let link = j
                    .links
                    .iter()
                    .find(|l| l.primary == primary.device && l.secondary == local.device)
                    .ok_or(Stale)?;
                (contact, link.event.clone())
            }
            _ => return Err(Rejected),
        };
        if digest(&event) != ctx.event {
            return Err(Rejected);
        }
        let mut pending = Pending::begin(ctx.clone(), id, peer, event, now);
        let peer = Card::read(&pending.peer)?;
        if msg.step == 1 {
            if let Some(pin) = pending.recovery_pin(j)? {
                pending.contact = pin.id;
                return Ok(pending);
            }
            j.check_unlinked(primary.device, peer.device)?;
        }
        reject_existing(j, &peer)?;
        Ok(pending)
    }

    pub(super) fn respond(
        mut self,
        ex: &TrialExchange,
        j: &Journal,
        auth: &mut Authorization<'_>,
    ) -> Result<Pending> {
        let p = &mut self.p;
        let step = self.step.checked_add(1).ok_or(Rejected)?;
        if step == 9 {
            p.step = 9;
            p.output.clear();
            return Ok(self.p);
        }
        let body = match step {
            2 => Secret::default(),
            3 => fields(&[&p.peer, &self.data])?,
            4 => {
                p.sent = j
                    .introductions
                    .reserved
                    .get(&p.context.contact)
                    .map_or_else(|| wire::new_enrollment(j), |route| Ok(route.clone()))?;
                p.signed_offer(j, auth)?
            }
            5 => self.data,
            6 => {
                p.sent = if let Some(pin) = p.recovery_pin(j)? {
                    pin.sent.clone()
                } else {
                    wire::new_enrollment(j)?
                };
                p.direct_pair(ex, j)?;
                let challenge = capsule::generate()?;
                p.challenge = digest(challenge.as_ref());
                fields(&[
                    &fields(&[&digest(&p.received), &p.sent])?,
                    challenge.as_ref(),
                ])?
            }
            7 => {
                p.direct_pair(ex, j)?;
                let challenge = capsule::generate()?;
                p.challenge = digest(challenge.as_ref());
                fields(&[&p.ack(&self.data)?, challenge.as_ref()])?
            }
            8 => p.ack(&self.data)?,
            _ => return Err(Rejected),
        };
        p.send(ex, j, auth, step, body)?;
        Ok(self.p)
    }
}

impl Pending {
    fn signed_offer(&self, j: &Journal, auth: &mut Authorization<'_>) -> Result<Secret> {
        Message::sign(
            auth,
            &self.context,
            10,
            &j.local_card()?,
            &Card::read(&self.peer)?,
            self.sent.clone(),
        )
    }

    /// A fresh signed exchange can finish a lost acknowledgement without replacing any pin.
    pub(super) fn recovery_pin<'a>(&self, j: &'a Journal) -> Result<Option<&'a super::Pin>> {
        let Some(pin) = j.pins.iter().find(|p| p.peer == self.peer) else {
            return Ok(None);
        };
        if pin.revoked
            || !pin.rotation.original_routes()
            || !j.introductions.was_introduced(&pin.id)
            || !j.links.iter().any(|link| link.event == self.event)
        {
            return Err(Rejected);
        }
        Ok(Some(pin))
    }

    fn ack(&self, proof: &[u8]) -> Result<Secret> {
        fields(&[&digest(&self.sent), &digest(&self.received), proof])
    }

    fn verify_ack(&self, msg: &Message) -> Result<Secret> {
        let (ack, secret) = if msg.step == 7 {
            let (ack, challenge) = split(&msg.body)?;
            if challenge.len() != 32 {
                return Err(Rejected);
            }
            (ack, Zeroizing::new(digest(challenge).to_vec()))
        } else {
            (msg.body.as_slice(), Secret::default())
        };
        let expected = fields(&[
            &digest(&self.received),
            &digest(&self.sent),
            &self.challenge,
        ])?;
        if ack != expected.as_slice() {
            return Err(Rejected);
        }
        Ok(secret)
    }

    pub(super) fn direct_pair(&self, ex: &TrialExchange, j: &Journal) -> Result<Pairing> {
        let mut pair = wire::attach(ex, j)?;
        pair.introduced(&self.peer, &self.sent, &self.received)?;
        Ok(pair)
    }

    pub(super) fn send(
        &mut self,
        ex: &TrialExchange,
        j: &Journal,
        auth: &mut Authorization<'_>,
        step: u32,
        body: Secret,
    ) -> Result<()> {
        let local = j.local_card()?;
        self.output = if step <= 5 {
            let id = if matches!(step, 1 | 5) {
                self.contact
            } else {
                self.primary
            };
            let peer = Card::read(&j.active(&id)?.peer)?;
            let pair = wire::paired(ex, j, &id)?;
            let route = pair.ready()?.route(Direction::Request, true);
            let signed = Message::sign(auth, &self.context, step, &local, &peer, body)?;
            pair.seal(&route, &signed)?
        } else {
            let peer = Card::read(&self.peer)?;
            let route = wire::direct(&local, &peer, &self.received, &self.context)?;
            let signed = Message::sign(auth, &self.context, step, &local, &peer, body)?;
            capsule::seal(&peer.encryption, &route, &signed)?
        };
        if self.output.len() > MAX_PACKET {
            return Err(Rejected);
        }
        self.step = step;
        Ok(())
    }
}
