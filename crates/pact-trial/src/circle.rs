// SPDX-License-Identifier: MPL-2.0

//! One explicit local circle. Each report concerns one verified third device.
//! Only the original device signatures can change its trust state.

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, TrialManagement, capsule,
    devices::Authorization,
    error::Result,
    identity::Card,
    journal::{Id, Journal, Pin, reading},
    pairing::{Pairing, fingerprint},
    signer::local_time,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_protocol::binding::Direction;
use zeroize::Zeroize;

/// A local block has no portable authority.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialCircleStatus {
    /// No block recorded here.
    Paired,
    /// Only this installation blocked the device.
    LocalBlock,
    /// The signed event is available for forwarding.
    Revoked,
}

/// A local circle never implies permission to sign for another device.
#[derive(uniffi::Record)]
pub struct TrialCircleMember {
    /// Stable local selection token, even after a revocation.
    pub id: Vec<u8>,
    /// Name from the original paired card.
    pub name: String,
    /// Full device identifier from the same card.
    pub fingerprint: String,
    /// Local consent to share trust updates with this circle.
    pub member: bool,
    /// The strongest evidence available on this installation.
    pub status: TrialCircleStatus,
    /// An introduced route was not confirmed by an in-person pairing.
    pub introduced: bool,
}

/// A peer reports only the state they have seen. Absence of a revocation
/// cannot override a block, change a pin or prove that the device is current.
#[derive(uniffi::Record)]
pub struct TrialTrustUpdate {
    /// The exact local pin to which this report refers.
    pub subject: TrialCircleMember,
    /// Time claimed by the forwarding device, not a proof of freshness.
    pub issued_millis: u64,
    /// True if this file includes the verified original event.
    pub revocation: bool,
}

impl Journal {
    fn member(&self, pin: &Pin) -> Result<TrialCircleMember> {
        Ok(TrialCircleMember {
            id: pin.id.to_vec(),
            name: Card::read(&pin.peer)?.name.as_str().to_owned(),
            fingerprint: fingerprint(pin.device.as_bytes()),
            member: self.circle.contains(&pin.id),
            status: if !pin.revoked {
                TrialCircleStatus::Paired
            } else if pin.evidence.is_empty() {
                TrialCircleStatus::LocalBlock
            } else {
                TrialCircleStatus::Revoked
            },
            introduced: self.introductions.was_introduced(&pin.id),
        })
    }

    fn circle_route(&self, e: &TrialExchange, peer: &[u8]) -> Result<Pairing> {
        let pin = self.active(peer)?;
        self.check_operation(self.local_card()?.device, pin.device, false)?;
        if !self.circle.contains(&pin.id) {
            return Err(Rejected);
        }
        let mut pair = Pairing::default();
        pair.attach(
            self.profile.as_ref().ok_or(Stale)?,
            &e.callback(|n| n.keys())?,
            &e.callback(|n| n.management_keys())?,
        )?;
        pair.restore(pin)?;
        Ok(pair)
    }

    fn subject(&self, peer: &[u8], subject: &[u8]) -> Result<&Pin> {
        self.pins
            .iter()
            .find(|p| p.id == subject && p.id != peer && self.circle.contains(&p.id))
            .ok_or(Rejected)
    }
}

fn verify_event(card: &Card, event: &[u8]) -> Result<()> {
    if !event.is_empty() {
        let proof = capsule::parse(event)?;
        if proof.evidence.is_some() || event.len() > 8192 {
            return Err(Rejected);
        }
        card.authority()?
            .check_revocation(proof.message, proof.classic, proof.quantum)?;
    }
    Ok(())
}

fn statement(
    pair: &Pairing,
    outgoing: bool,
    card: &Card,
    issued: u64,
    event: &[u8],
) -> Result<Vec<u8>> {
    verify_event(card, event)?;
    let (a, b) = pair.cards()?;
    let (sender, recipient) = if outgoing { (a, b) } else { (b, a) };
    let mut w = Writer::with_cleanup(Zeroize::zeroize);
    w.array(9)?;
    w.text("Pact/Trial/Circle/1")?;
    w.bytes(pair.ready()?.relationship.as_bytes())?;
    w.bytes(sender.device.as_bytes())?;
    w.bytes(recipient.device.as_bytes())?;
    w.bytes(card.device.as_bytes())?;
    w.uint(issued)?;
    w.uint(if event.is_empty() { 1 } else { 2 })?;
    w.bytes(
        if event.is_empty() {
            *card.bundle()?.as_bytes()
        } else {
            digest(&card.authority()?.revocation_input()?)
        }
        .as_slice(),
    )?;
    w.bytes(event)?;
    Ok(w.finish())
}

fn inspect(
    e: &TrialExchange,
    j: &Journal,
    peer: &[u8],
    packet: &[u8],
) -> Result<(TrialTrustUpdate, Vec<u8>)> {
    if packet.len() > 24_576 {
        return Err(Rejected);
    }
    let mut pair = j.circle_route(e, peer)?;
    let route = pair.ready()?.route(Direction::Request, false);
    let (body, _) = pair.open(&route, packet)?;
    let envelope = capsule::parse(&body)?;
    if envelope.evidence.is_some() {
        return Err(Rejected);
    }
    pair.cards()?.1.authority()?.keys.verify(
        envelope.message,
        envelope.classic,
        envelope.quantum,
    )?;
    let mut r = Reader::new(envelope.message);
    r.array(9)?;
    r.text(32)?;
    for _ in 0..3 {
        r.fixed::<32>()?;
    }
    let device: Id = r.fixed()?;
    let issued = r.uint()?;
    if issued > 253_402_300_799_999 {
        return Err(Rejected);
    }
    r.uint()?;
    r.fixed::<64>()?;
    let event = r.bytes(8192)?;
    r.finish()?;
    let pin = j
        .pins
        .iter()
        .find(|p| p.device.as_bytes() == &device)
        .ok_or(Rejected)?;
    let subject = j.subject(peer, &pin.id)?;
    let expected = statement(&pair, false, &Card::read(&subject.peer)?, issued, event)?;
    if envelope.message != expected {
        return Err(Rejected);
    }
    Ok((
        TrialTrustUpdate {
            subject: j.member(subject)?,
            issued_millis: issued,
            revocation: !event.is_empty(),
        },
        event.to_vec(),
    ))
}

#[uniffi::export]
impl TrialExchange {
    /// Lists local membership and signed evidence, independently of retained history.
    ///
    /// # Errors
    /// Rejects invalid cards or unavailable storage.
    pub fn circle_members(&self) -> Result<Vec<TrialCircleMember>> {
        self.run(move |s| {
            s.journal
                .pins
                .iter()
                .filter(|p| p.remote.is_none())
                .map(|p| s.journal.member(p))
                .collect()
        })
    }

    /// Include only an active pin after explicit confirmation. Previously
    /// admitted members can still be removed after a revocation.
    ///
    /// # Errors
    /// Rejects an unknown pin or an attempt to add a blocked peer.
    pub fn set_circle_member(&self, id: Vec<u8>, enabled: bool) -> Result<()> {
        self.run(move |s| {
            let pin = s.journal.pins.iter().find(|p| id == p.id).ok_or(Stale)?;
            if enabled {
                if pin.revoked || pin.remote.is_some() {
                    return Err(Rejected);
                }
                s.journal.circle.insert(pin.id);
            } else {
                s.journal.circle.remove(&pin.id);
            }
            Ok(())
        })
    }

    /// Ask a member for a missing event, or forward the exact signed event.
    /// Local distrust alone is never transmitted as a revocation.
    ///
    /// # Errors
    /// Requires two distinct members, current keys and local authorization.
    pub fn trust_update(
        &self,
        peer: Vec<u8>,
        subject: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<Vec<u8>> {
        self.run(move |s| {
            let j = &s.journal;
            let pair = j.circle_route(self, &peer)?;
            let pin = j.subject(&peer, &subject)?;
            let text = statement(
                &pair,
                true,
                &Card::read(&pin.peer)?,
                reading(local_time(self)?)?.utc,
                &pin.evidence,
            )?;
            let envelope =
                Authorization::new(self, signer.as_ref(), &j.original)?.sign(&text, true)?;
            let proof = capsule::parse(&envelope)?;
            pair.cards()?
                .0
                .authority()?
                .keys
                .verify(&text, proof.classic, proof.quantum)?;
            pair.seal(&pair.ready()?.route(Direction::Request, true), &envelope)
        })
    }

    /// Preview a signed report without changing trust.
    ///
    /// # Errors
    /// Rejects invalid signatures, foreign recipients and non-members.
    pub fn inspect_trust_update(&self, peer: Vec<u8>, packet: Vec<u8>) -> Result<TrialTrustUpdate> {
        self.run(move |s| inspect(self, &s.journal, &peer, &packet).map(|(view, _)| view))
    }

    /// Recheck the approved file and apply the enclosed self-revocation atomically.
    ///
    /// # Errors
    /// Rejects a request for information, a different subject or a changed pin.
    pub fn apply_trust_update(
        &self,
        peer: Vec<u8>,
        subject: Vec<u8>,
        packet: Vec<u8>,
    ) -> Result<()> {
        self.run(move |s| {
            let (view, event) = inspect(self, &s.journal, &peer, &packet)?;
            if view.subject.id != subject || event.is_empty() {
                return Err(Rejected);
            }
            if view.subject.status == TrialCircleStatus::Paired {
                s.journal
                    .revoke(&subject, &event, reading(local_time(self)?)?)?;
            } else {
                let pin = s
                    .journal
                    .pins
                    .iter_mut()
                    .find(|p| subject == p.id)
                    .ok_or(Stale)?;
                if pin.evidence.is_empty() {
                    pin.evidence = event;
                }
            }
            s.deselect();
            Ok(())
        })
    }
}
