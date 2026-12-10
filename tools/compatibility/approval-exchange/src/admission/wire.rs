// SPDX-License-Identifier: MPL-2.0

use super::*;
use hpke::Deserializable;
use pact_types::{
    CapsuleBinding, DeviceEpoch, Direction, Endpoint, RelationshipId, Route, RoutingReference,
};
use pact_vault::Side;

pub(super) fn pack(fields: &[&[u8]]) -> Result<Zeroizing<Vec<u8>>> {
    let mut w = Writer::default();
    w.array(fields.len() as u64)?;
    for field in fields {
        w.bytes(field)?;
    }
    Ok(Zeroizing::new(w.finish()))
}

pub(super) fn unpack<const N: usize>(input: &[u8], limits: [usize; N]) -> Result<[&[u8]; N]> {
    let mut r = Reader::new(input);
    r.array(N as u64)?;
    let mut fields = [&[][..]; N];
    for (out, limit) in fields.iter_mut().zip(limits) {
        *out = r.bytes(limit)?;
    }
    r.finish()?;
    Ok(fields)
}

pub(super) fn id<const N: usize>(bytes: &[u8]) -> Result<[u8; N]> {
    let b: [u8; N] = bytes.try_into().map_err(|_| Rejected)?;
    if b == [0; N] {
        return Err(Rejected);
    }
    Ok(b)
}

pub(super) fn object(
    sender: &Card,
    recipient: &Card,
    kind: u64,
    head: &[u8; 64],
    body: &[u8],
) -> Result<Zeroizing<Vec<u8>>> {
    let mut w = Writer::default();
    w.array(11)?;
    w.text("Pact/SignedObject/1")?;
    for n in [1, 1, kind, 1] {
        w.uint(n)?;
    }
    w.bytes(sender.bundle(None)?.1.as_bytes())?;
    w.bytes(sender.device.as_bytes())?;
    w.bytes(&recipient.nonce)?;
    w.bytes(&head[..32])?;
    w.array(2)?;
    w.uint(1)?;
    w.bytes(head)?;
    w.array(3)?;
    w.uint(0)?;
    w.bytes(body)?;
    w.null()?;
    Ok(Zeroizing::new(w.finish()))
}

pub(super) fn checked<'a>(
    from: &Card,
    to: &Card,
    kind: u64,
    head: &[u8; 64],
    packet: &'a [u8],
) -> Result<&'a [u8]> {
    let exact = crate::pairing::management::verify(from, packet)?;
    let mut r = Reader::new(exact);
    r.array(11)?;
    r.text(32)?;
    for _ in 0..4 {
        r.uint()?;
    }
    for n in [64, 32, 32, 32] {
        r.bytes(n)?;
    }
    r.array(2)?;
    r.uint()?;
    r.fixed::<64>()?;
    r.array(3)?;
    r.require(0)?;
    let body = r.bytes(58_000)?;
    r.null()?;
    r.finish()?;
    if object(from, to, kind, head, body)?.as_slice() != exact {
        return Err(Rejected);
    }
    Ok(body)
}

pub(super) struct Pin {
    pub route: Route,
    pub side: Side,
    pub key: Vec<u8>,
}
impl State {
    pub(super) fn card(&self, role: Role) -> Result<Card> {
        Card::read(&self.cards[role as usize])
    }
    pub(super) fn local(&self) -> Result<Card> {
        self.card(self.role)
    }
    pub(super) fn signed(
        &self,
        e: &Exchange,
        to: Role,
        kind: u64,
        head: &[u8; 64],
        body: &[u8],
    ) -> Result<Zeroizing<Vec<u8>>> {
        let local = self.local()?;
        crate::pairing::management::endorse(
            e,
            &local,
            &object(&local, &self.card(to)?, kind, head, body)?,
        )
    }
    pub(super) fn pin(&self, other: Role, out: bool, direct: bool) -> Result<Pin> {
        let (sender, recipient) = if out {
            (self.role, other)
        } else {
            (other, self.role)
        };
        let link = &self.links[other as usize];
        let binding = if out { &link.theirs } else { &link.mine };
        let [generation_bytes, reference, _] = unpack(binding, [8, 32, 32])?;
        let generation = u64::from_be_bytes(id(generation_bytes)?);
        if generation != self.pinned_generation(recipient)? {
            return Err(Rejected);
        }
        let head: [u8; 64] = id(&link.head)?;
        let a = self.card(sender)?;
        let b = self.card(recipient)?;
        let endpoint = |c: &Card| Endpoint {
            device: c.device,
            epoch: DeviceEpoch::new(1),
        };
        let route = Route {
            capsule: CapsuleBinding {
                reference: RoutingReference::from_bytes(id(reference)?),
                profile: 2,
            },
            generation,
            bundle: b.bundle(None)?.0,
            relationship: RelationshipId::from_bytes(head[..32].try_into().map_err(|_| Rejected)?),
            sender: endpoint(&a),
            recipient: endpoint(&b),
            direction: if (direct && sender == Role::Device) || (!direct && sender == Role::Broker)
            {
                Direction::Request
            } else {
                Direction::Response
            },
        };
        Ok(Pin {
            route,
            side: if out { Side::Outgoing } else { Side::Incoming },
            key: b.encryption.to_bytes().to_vec(),
        })
    }
    pub(super) fn pins(&self, other: Role, direct: bool) -> Result<Vec<Pin>> {
        Ok(vec![
            self.pin(other, false, direct)?,
            self.pin(other, true, direct)?,
        ])
    }
    pub(super) fn seal(&self, other: Role, direct: bool, body: &[u8]) -> Result<Vec<u8>> {
        capsule::seal(
            &self.card(other)?.encryption,
            &self.pin(other, true, direct)?.route,
            body,
        )
    }
    pub(super) fn open(
        &self,
        e: &Exchange,
        other: Role,
        direct: bool,
        confirmed: bool,
        packet: &[u8],
    ) -> Result<Zeroizing<Vec<u8>>> {
        let pin = self.pin(other, false, direct)?.route;
        if pact_codec::Capsule::read(packet)?.binding != pin.capsule {
            return Err(Rejected);
        }
        let open = |seed: &pact_crypto::secret::SecretBytes| {
            let private = capsule::Private::from_bytes(seed.expose_secret())
                .map_err(|_| ErrorCategory::InvalidEvidence)?;
            capsule::open(&private, &pin, packet).map_err(|_| ErrorCategory::InvalidEvidence)
        };
        if confirmed {
            return Ok(e
                .vault
                .receive(packet, |seed, route, _| {
                    if route != &pin {
                        return Err(ErrorCategory::InvalidEvidence);
                    }
                    open(seed)
                })?
                .1);
        }
        Ok(e.vault
            .open_trial_challenge(self.generation, packet, open)?)
    }
    pub(super) fn make_binding(&self) -> Result<Vec<u8>> {
        Ok(pack(&[&self.generation.to_be_bytes(), &fresh()?, &fresh()?])?.to_vec())
    }
}
