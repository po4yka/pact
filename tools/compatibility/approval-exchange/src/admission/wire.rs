// SPDX-License-Identifier: MPL-2.0

use super::*;
use hpke::Deserializable;
use pact_types::{
    CapsuleBinding, DeviceEpoch, Direction, Endpoint, RelationshipId, Route, RoutingReference,
};
use pact_vault::Side;

pub(super) fn pack(fields: &[&[u8]]) -> Result<Zeroizing<Vec<u8>>> {
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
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

struct Address {
    member: [u8; 32],
    relationship: [u8; 32],
    version: u64,
    trust: [u8; 64],
}

fn object(sender: &Card, address: &Address, kind: u64, body: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(11)?;
    w.text("Pact/SignedObject/1")?;
    for n in [1, 1, kind, 1] {
        w.uint(n)?;
    }
    w.bytes(sender.bundle(None)?.1.as_bytes())?;
    w.bytes(sender.device.as_bytes())?;
    w.bytes(&address.member)?;
    w.bytes(&address.relationship)?;
    w.array(2)?;
    w.uint(address.version)?;
    w.bytes(&address.trust)?;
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
    let address = setup_address(to, head)?;
    read_object(from, &address, kind, packet)
}

fn setup_address(to: &Card, head: &[u8; 64]) -> Result<Address> {
    Ok(Address {
        member: to.nonce,
        relationship: head[..32].try_into().map_err(|_| Rejected)?,
        version: 1,
        trust: *head,
    })
}

fn read_object<'a>(
    from: &Card,
    address: &Address,
    kind: u64,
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
    if object(from, address, kind, body)?.as_slice() != exact {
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
    fn address(&self, from: Role, to: Role, kind: u64, context: &[u8; 64]) -> Result<Address> {
        if kind == 13 {
            return setup_address(&self.card(to)?, context);
        }
        let member = if to == Role::Device {
            self.card(Role::Broker)?.nonce
        } else {
            self.card(to)?.nonce
        };
        let head = self.accepted_head(from)?;
        let link = if matches!(kind, 6 | 8) {
            context.as_slice()
        } else {
            &self.contact_head
        };
        let relationship = id::<64>(link)?[..32].try_into().map_err(|_| Rejected)?;
        Ok(Address {
            member,
            relationship,
            version: head.version.get(),
            trust: *head.state_hash.as_bytes(),
        })
    }
    pub(super) fn checked<'a>(
        &self,
        from: Role,
        to: Role,
        kind: u64,
        context: &[u8; 64],
        packet: &'a [u8],
    ) -> Result<&'a [u8]> {
        let body = read_object(
            &self.card(from)?,
            &self.address(from, to, kind, context)?,
            kind,
            packet,
        )?;
        let [bound, data] = unpack(body, [64, 58_000])?;
        if bound != context {
            return Err(Rejected);
        }
        Ok(data)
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
        let address = self.address(self.role, to, kind, head)?;
        let wrapped = if kind == 13 {
            Zeroizing::new(body.to_vec())
        } else {
            pack(&[head, body])?
        };
        // The direct offer and its broker envelope share one command. The
        // possession envelope follows a pair of approval signatures.
        let (first, total) = match kind {
            7 => (1, 4),
            8 | 13 => (3, 4),
            _ => (1, 2),
        };
        crate::pairing::management::endorse_pair(
            e,
            &local,
            &object(&local, &address, kind, &wrapped)?,
            first,
            total,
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
        let head: [u8; 64] = if direct {
            id(&self.contact_head)?
        } else {
            id(&link.head)?
        };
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
    pub(super) fn make_binding(&self) -> Result<Zeroizing<Vec<u8>>> {
        let nonce = Zeroizing::new(fresh()?);
        pack(&[&self.generation.to_be_bytes(), &fresh()?, nonce.as_ref()])
    }
}
