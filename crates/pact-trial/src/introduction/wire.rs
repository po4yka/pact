// SPDX-License-Identifier: MPL-2.0

//! Candidate trial envelopes bind the full ordered roles, the original route,
//! the admission, deadline and pairing nonce. Only the management pair signs.

use super::{Card, Id, Journal, MAX_PACKET, Rejected, Result, Secret, Stale, TrialExchange};
use crate::{
    capsule,
    devices::Authorization,
    identity::Enrollment,
    pairing::{GENERATION, Pairing},
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_protocol::binding::{CapsuleBinding, Direction, Route};
use pact_types::RelationshipId;
use zeroize::{Zeroize, Zeroizing};

pub(super) type Hash = [u8; 64];

#[derive(Clone, PartialEq, Eq)]
pub(super) struct Context {
    pub nonce: Id,
    pub expires: u64,
    pub primary: Hash,
    pub secondary: Hash,
    pub contact: Hash,
    pub event: Hash,
    pub head: Hash,
}

impl Context {
    pub(super) fn encode(&self) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(7)?;
        w.bytes(&self.nonce)?;
        w.uint(self.expires)?;
        for hash in [
            self.primary,
            self.secondary,
            self.contact,
            self.event,
            self.head,
        ] {
            w.bytes(&hash)?;
        }
        Ok(w.finish())
    }
    pub(super) fn read(bytes: &[u8]) -> Result<Self> {
        let mut r = Reader::new(bytes);
        r.array(7)?;
        let value = Self {
            nonce: r.fixed()?,
            expires: r.uint()?,
            primary: r.fixed()?,
            secondary: r.fixed()?,
            contact: r.fixed()?,
            event: r.fixed()?,
            head: r.fixed()?,
        };
        r.finish()?;
        if value.nonce == [0; 32]
            || value.primary == value.secondary
            || value.primary == value.contact
            || value.secondary == value.contact
        {
            return Err(Rejected);
        }
        Ok(value)
    }
}

pub(super) fn fields(items: &[&[u8]]) -> Result<Secret> {
    let mut w = Writer::with_cleanup(Zeroize::zeroize);
    w.array(u64::try_from(items.len()).map_err(|_| Rejected)?)?;
    for item in items {
        w.bytes(item)?;
    }
    Ok(Zeroizing::new(w.finish()))
}

pub(super) fn split(bytes: &[u8]) -> Result<(&[u8], &[u8])> {
    let mut r = Reader::new(bytes);
    r.array(2)?;
    let pair = (r.bytes(MAX_PACKET)?, r.bytes(MAX_PACKET)?);
    r.finish()?;
    Ok(pair)
}

pub(super) struct Message {
    pub step: u32,
    pub context: Context,
    pub body: Secret,
    signature: Vec<u8>,
}

impl Message {
    fn object(&self, from: &Card, to: &Card) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(6)?;
        w.text("Pact/Trial/Introduction/1")?;
        w.uint(self.step.into())?;
        w.bytes(&self.context.encode()?)?;
        w.bytes(&from.hash)?;
        w.bytes(&to.hash)?;
        w.bytes(&digest(&self.body))?;
        Ok(w.finish())
    }
    pub(super) fn sign(
        auth: &mut Authorization<'_>,
        context: &Context,
        step: u32,
        from: &Card,
        to: &Card,
        body: Secret,
    ) -> Result<Secret> {
        let mut msg = Self {
            step,
            context: context.clone(),
            body,
            signature: vec![],
        };
        msg.signature = auth.sign(&msg.object(from, to)?, true)?;
        msg.verify(from, to)?;
        let mut w = Writer::with_cleanup(Zeroize::zeroize);
        w.array(4)?;
        w.uint(step.into())?;
        w.bytes(&context.encode()?)?;
        w.bytes(&msg.body)?;
        w.bytes(&msg.signature)?;
        Ok(Zeroizing::new(w.finish()))
    }
    pub(super) fn read(bytes: &[u8]) -> Result<Self> {
        let mut r = Reader::new(bytes);
        r.array(4)?;
        let step = u32::try_from(r.uint()?).map_err(|_| Rejected)?;
        let context = Context::read(r.bytes(512)?)?;
        let body = Zeroizing::new(r.bytes(MAX_PACKET)?.to_vec());
        let signature = r.bytes(6144)?.to_vec();
        r.finish()?;
        Ok(Self {
            step,
            context,
            body,
            signature,
        })
    }
    pub(super) fn verify(&self, from: &Card, to: &Card) -> Result<()> {
        let sig = capsule::parse(&self.signature)?;
        if sig.evidence.is_some() || sig.message != self.object(from, to)? {
            return Err(Rejected);
        }
        from.authority()?
            .keys
            .verify(sig.message, sig.classic, sig.quantum)?;
        Ok(())
    }
}

pub(super) fn attach(ex: &TrialExchange, j: &Journal) -> Result<Pairing> {
    let mut pair = Pairing::default();
    pair.attach(
        j.profile.as_ref().ok_or(Stale)?,
        &ex.callback(|n| n.keys())?,
        &ex.callback(|n| n.management_keys())?,
    )?;
    Ok(pair)
}

pub(super) fn paired(ex: &TrialExchange, j: &Journal, id: &[u8]) -> Result<Pairing> {
    let mut pair = attach(ex, j)?;
    pair.restore(j.active(id)?)?;
    Ok(pair)
}

pub(super) fn direct(from: &Card, to: &Card, receiver: &[u8], ctx: &Context) -> Result<Route> {
    let enrol = Enrollment::read(receiver)?;
    if enrol.generation != GENERATION {
        return Err(Rejected);
    }
    Ok(Route {
        capsule: CapsuleBinding {
            reference: enrol.route,
            profile: 2,
        },
        direction: Direction::Request,
        sender: from.pin(&enrol, ctx.head)?.endpoint,
        recipient: to.pin(&enrol, ctx.head)?.endpoint,
        generation: GENERATION,
        relationship: RelationshipId::from_bytes(ctx.nonce),
        bundle: to.bundle()?,
    })
}

pub(super) fn new_enrollment(j: &Journal) -> Result<Secret> {
    let enrollment = Enrollment::make(GENERATION)?;
    unique(j, &enrollment)?;
    Ok(enrollment)
}

pub(super) fn unique(j: &Journal, bytes: &[u8]) -> Result<()> {
    let e = Enrollment::read(bytes)?;
    if e.generation != GENERATION {
        return Err(Rejected);
    }
    for pin in &j.pins {
        if pin.rotation.conflicts(&e)? {
            return Err(Rejected);
        }
    }
    for raw in j
        .pins
        .iter()
        .flat_map(|pin| [&pin.sent, &pin.received])
        .chain(j.introductions.reserved.values())
    {
        let other = Enrollment::read(raw)?;
        if [other.route, other.response]
            .iter()
            .any(|r| *r == e.route || *r == e.response)
        {
            return Err(Rejected);
        }
    }
    Ok(())
}
