// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::{api::Signatures, pairing::management};
use pact_protocol::response::Payload;
use wire::{checked, id, pack, unpack};

const MAX_PROOF: usize = 12_288;
const MAX_EVIDENCE: usize = 24_576;
const MAX_NOTICE: usize = 32_768;

fn possession_body(
    broker: &Card,
    device: &Card,
    head: &[u8; 64],
    generation: u64,
) -> Result<Zeroizing<Vec<u8>>> {
    pack(&[
        head,
        broker.device.as_bytes(),
        broker.bundle(None)?.0.as_bytes(),
        device.device.as_bytes(),
        device.bundle(None)?.0.as_bytes(),
        &generation.to_be_bytes(),
    ])
}

fn approval_statement(
    broker: &Card,
    device: &Card,
    head: &[u8; 64],
    body: &[u8],
) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(11)?;
    w.text("Pact/Trial/SignedObject/1")?;
    for n in [1, 1, 14, 3] {
        w.uint(n)?;
    }
    w.bytes(device.approval_bundle_hash()?.as_bytes())?;
    w.bytes(device.device.as_bytes())?;
    w.bytes(&broker.nonce)?;
    w.bytes(&head[..32])?;
    w.array(2)?;
    w.uint(1)?;
    w.bytes(head)?;
    w.array(3)?;
    w.uint(0)?;
    w.bytes(body)?;
    w.null()?;
    Ok(w.finish())
}

fn check_proof(
    broker: &Card,
    device: &Card,
    head: &[u8; 64],
    generation: u64,
    proof: &[u8],
) -> Result<()> {
    if proof.len() > MAX_PROOF {
        return Err(Rejected);
    }
    let body = checked(device, broker, 13, head, proof)?;
    let [statement, nested] = unpack(body, [512, 6144])?;
    if statement != possession_body(broker, device, head, generation)?.as_slice() {
        return Err(Rejected);
    }
    let sig = capsule::parse(nested)?;
    if sig.evidence.is_some() || sig.message != approval_statement(broker, device, head, statement)?
    {
        return Err(Rejected);
    }
    device
        .approval_verifier()
        .verify(sig.message, sig.classic, sig.quantum)?;
    Ok(())
}

struct Prior {
    head: [u8; 64],
    policy: [u8; 64],
}

impl Prior {
    fn from_broker(broker: &Card) -> Result<Self> {
        let bundle = broker.bundle(None)?.0;
        let mut policy = Writer::default();
        policy.array(3)?;
        policy.uint(1)?;
        policy.bytes(broker.device.as_bytes())?;
        policy.bytes(bundle.as_bytes())?;
        let policy = digest(&policy.finish());
        let mut w = Writer::default();
        w.array(2)?;
        w.text("Pact/Trial/TrustState/1")?;
        w.array(4)?;
        w.uint(1)?;
        w.bytes(&policy)?;
        w.bytes(&[0; 32])?;
        w.array(1)?;
        w.array(4)?;
        w.bytes(broker.device.as_bytes())?;
        w.bytes(bundle.as_bytes())?;
        w.uint(1)?;
        w.uint(1)?;
        Ok(Self {
            head: digest(&w.finish()),
            policy,
        })
    }

    fn body(&self, device: &Card, event_id: &[u8; 32], evidence: &[u8]) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(2)?;
        w.array(8)?;
        w.uint(2)?;
        w.uint(0)?;
        w.bytes(&self.head)?;
        w.uint(2)?;
        w.bytes(event_id)?;
        w.bytes(device.bundle(None)?.0.as_bytes())?;
        w.array(2)?;
        w.uint(0)?;
        w.uint(1)?;
        w.bytes(&self.policy)?;
        w.bytes(&digest(evidence))?;
        Ok(w.finish())
    }

    fn endorsement(&self, broker: &Card, event: &[u8; 64]) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(11)?;
        w.text("Pact/Trial/SignedObject/1")?;
        for n in [1, 1, 4, 1] {
            w.uint(n)?;
        }
        w.bytes(broker.bundle(None)?.1.as_bytes())?;
        w.bytes(broker.device.as_bytes())?;
        w.bytes(&[0; 32])?;
        w.bytes(&[0; 32])?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(&self.head)?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(event)?;
        Ok(w.finish())
    }
}

fn hash_body(body: &[u8]) -> Result<[u8; 64]> {
    let mut w = Writer::default();
    w.array(2)?;
    w.text("Pact/Trial/TrustEvent/1")?;
    let mut item = w.finish();
    item.extend_from_slice(body);
    Ok(digest(&item))
}

struct Notice<'a> {
    body: &'a [u8],
    vote: Payload<'a>,
    evidence: &'a [u8],
}

impl<'a> Notice<'a> {
    fn read(packet: &'a [u8]) -> Result<Self> {
        if packet.len() > MAX_NOTICE {
            return Err(Rejected);
        }
        let mut r = Reader::new(packet);
        r.array(2)?;
        r.require(1)?;
        r.map(3)?;
        r.require(0)?;
        let body = r.bytes(512)?;
        r.require(1)?;
        r.array(1)?;
        let vote = capsule::read_fields(&mut r, false)?;
        r.require(2)?;
        let evidence = r.bytes(MAX_EVIDENCE)?;
        r.finish()?;
        Ok(Self {
            body,
            vote,
            evidence,
        })
    }

    fn encode(&self) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(2)?;
        w.uint(1)?;
        w.map(3)?;
        w.uint(0)?;
        w.bytes(self.body)?;
        w.uint(1)?;
        w.array(1)?;
        w.map(3)?;
        w.uint(0)?;
        w.bytes(self.vote.message)?;
        w.uint(1)?;
        w.bytes(self.vote.classic)?;
        w.uint(2)?;
        w.bytes(self.vote.quantum)?;
        w.uint(2)?;
        w.bytes(self.evidence)?;
        Ok(w.finish())
    }

    fn id(&self) -> Result<[u8; 32]> {
        let mut r = Reader::new(self.body);
        r.array(2)?;
        r.array(8)?;
        r.require(2)?;
        r.require(0)?;
        r.fixed::<64>()?;
        r.require(2)?;
        id(r.bytes(32)?)
    }
}

impl State {
    pub(super) fn possession(&self, e: &Exchange) -> Result<Zeroizing<Vec<u8>>> {
        let head = id(&self.links[Role::Broker as usize].head)?;
        let device = self.card(Role::Device)?;
        let broker = self.card(Role::Broker)?;
        let generation = self.pinned_generation(Role::Device)?;
        let statement = possession_body(&broker, &device, &head, generation)?;
        let tbs = approval_statement(&broker, &device, &head, &statement)?;
        let sig = Signatures {
            classic: e
                .callback(|n| n.sign_classic(tbs.clone(), crate::Authorization::new(1, 4)))?,
            quantum: e
                .callback(|n| n.sign_quantum(tbs.clone(), crate::Authorization::new(2, 4)))?,
        };
        let nested = capsule::signed(&tbs, &sig, None)?;
        let proof = self.signed(e, Role::Broker, 13, &head, &pack(&[&statement, &nested])?)?;
        check_proof(&broker, &device, &head, generation, &proof)?;
        Ok(proof)
    }

    pub(super) fn verify_possession(&self, bytes: &[u8], head: &[u8; 64]) -> Result<()> {
        check_proof(
            &self.card(Role::Broker)?,
            &self.card(Role::Device)?,
            head,
            self.pinned_generation(Role::Device)?,
            bytes,
        )
    }

    pub(super) fn issue_event(&self, e: &Exchange) -> Result<Vec<u8>> {
        let broker = self.card(Role::Broker)?;
        let device = self.card(Role::Device)?;
        let head = id(&self.links[Role::Device as usize].head)?;
        let generation = self.pinned_generation(Role::Device)?;
        check_proof(&broker, &device, &head, generation, &self.proof)?;
        let evidence = pack(&[
            &self.cards[Role::Device as usize],
            &generation.to_be_bytes(),
            &head,
            &self.proof,
        ])?;
        let prior = Prior::from_broker(&broker)?;
        let body = prior.body(&device, &fresh()?, &evidence)?;
        let tbs = prior.endorsement(&broker, &hash_body(&body)?)?;
        let signed = management::endorse(e, &broker, &tbs)?;
        Notice {
            body: &body,
            evidence: &evidence,
            vote: capsule::parse(&signed)?,
        }
        .encode()
    }

    pub(super) fn accept_event(&mut self, packet: &[u8]) -> Result<()> {
        let broker = self.card(Role::Broker)?;
        let prior = Prior::from_broker(&broker)?;
        let notice = Notice::read(packet)?;
        let expected = prior.endorsement(&broker, &hash_body(notice.body)?)?;
        if notice.vote.message != expected {
            return Err(Rejected);
        }
        management::verify_fields(&broker, &notice.vote)?;
        let [raw, generation, head, proof] = unpack(notice.evidence, [8192, 8, 64, MAX_PROOF])?;
        let generation = u64::from_be_bytes(id(generation)?);
        let device = Card::read(raw)?;
        let head = id(head)?;
        if notice.body != prior.body(&device, &notice.id()?, notice.evidence)?
            || (self.role == Role::Device && self.links[Role::Broker as usize].head != head)
        {
            return Err(Rejected);
        }
        check_proof(&broker, &device, &head, generation, proof)?;
        self.pin_generation(Role::Device, generation)?;
        self.accept_card(Role::Device, raw)?;
        self.event = packet.to_vec();
        Ok(())
    }

    pub(super) fn event_hash(&self) -> Result<[u8; 64]> {
        hash_body(Notice::read(&self.event)?.body)
    }
}

impl State {
    pub(super) fn accepted_head(&self, role: Role) -> Result<pact_protocol::TrustHead> {
        use pact_types::{TrustStateHash, TrustStateVersion};
        let owner = if role == Role::Contact {
            Role::Contact
        } else {
            Role::Broker
        };
        let primary = self.card(owner)?;
        let prior = Prior::from_broker(&primary)?;
        let (version, hash) = if owner == Role::Contact {
            (1, prior.head)
        } else {
            let mut w = Writer::default();
            w.array(2)?;
            w.text("Pact/Trial/TrustState/1")?;
            w.array(4)?;
            w.uint(2)?;
            w.bytes(&prior.policy)?;
            w.bytes(&[0; 32])?;
            w.array(2)?;
            for (card, management) in [(primary, 1), (self.card(Role::Device)?, 0)] {
                w.array(4)?;
                w.bytes(card.device.as_bytes())?;
                w.bytes(card.bundle(None)?.0.as_bytes())?;
                w.uint(management)?;
                w.uint(1)?;
            }
            (2, digest(&w.finish()))
        };
        Ok(pact_protocol::TrustHead {
            version: TrustStateVersion::new(version).ok_or(Rejected)?,
            state_hash: TrustStateHash::from_bytes(hash),
        })
    }
}

#[cfg(test)]
mod tests;
