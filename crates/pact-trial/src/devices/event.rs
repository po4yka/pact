// SPDX-License-Identifier: MPL-2.0

//! One managing primary endorses one secondary. See the Stage B admission
//! event. The event is public and creates no routes or signing authority.

use super::{MAX_NOTICE, MAX_PROOF, Setup, proof::Authorization};
use crate::{
    TrialError::Rejected, capsule, error::Result, identity::Card, journal::Journal,
    pairing::GENERATION,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::{SystemEntropy, digest};
use pact_protocol::response::Payload;
use pact_types::DeviceId;

const MAX_EVIDENCE: usize = 24_576;

struct Prior {
    head: [u8; 64],
    policy: [u8; 64],
}

impl Prior {
    fn from_broker(broker: &Card) -> Result<Self> {
        let bundle = broker.bundle()?;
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
        w.bytes(device.bundle()?.as_bytes())?;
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
        w.bytes(broker.authority()?.signing.as_bytes())?;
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
        r.map(3)?;
        r.require(0)?;
        let message = r.bytes(512)?;
        r.require(1)?;
        let classic = r.bytes(64)?;
        r.require(2)?;
        let quantum = r.bytes(4627)?;
        let vote = Payload {
            message,
            classic,
            quantum,
            evidence: None,
        };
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
        Ok(r.fixed()?)
    }
}

impl Setup {
    pub(super) fn endorse(&self, auth: &mut Authorization<'_>, proof: &[u8]) -> Result<Vec<u8>> {
        self.check_proof(proof)?;
        let mut w = Writer::default();
        w.array(4)?;
        w.bytes(&self.secondary.bytes)?;
        w.bytes(&GENERATION.to_be_bytes())?;
        w.bytes(&self.head)?;
        w.bytes(proof)?;
        let evidence = w.finish();
        let prior = Prior::from_broker(&self.primary)?;
        let body = prior.body(&self.secondary, &SystemEntropy::public_bytes()?, &evidence)?;
        let message = prior.endorsement(&self.primary, &hash_body(&body)?)?;
        let signed = auth.sign(&message, true)?;
        Notice {
            body: &body,
            evidence: &evidence,
            vote: capsule::parse(&signed)?,
        }
        .encode()
    }

    pub(super) fn verify(journal: &Journal, event: &[u8]) -> Result<Self> {
        let setup = Self::candidate(journal, event)?;
        if journal.device(&setup.secondary.device)?.bytes != setup.secondary.bytes {
            return Err(Rejected);
        }
        Ok(setup)
    }

    /// Check the endorsement and both possession proofs before admitting a new pin.
    pub(crate) fn candidate(journal: &Journal, event: &[u8]) -> Result<Self> {
        let notice = Notice::read(event)?;
        let primary = journal.device(&sender(notice.vote.message)?)?;
        let prior = Prior::from_broker(&primary)?;
        let message = prior.endorsement(&primary, &hash_body(notice.body)?)?;
        if notice.vote.message != message || notice.encode()? != event {
            return Err(Rejected);
        }
        primary
            .authority()?
            .keys
            .verify(&message, notice.vote.classic, notice.vote.quantum)?;
        let mut r = Reader::new(notice.evidence);
        r.array(4)?;
        let card = Card::read(r.bytes(8192)?)?;
        let generation = u64::from_be_bytes(r.fixed()?);
        let head = r.fixed()?;
        let proof = r.bytes(MAX_PROOF)?;
        r.finish()?;
        let secondary = card;
        let id = notice.id()?;
        if secondary.device == primary.device
            || secondary.shares_signing_key(&primary)
            || secondary.encryption == primary.encryption
            || generation != GENERATION
            || id == [0; 32]
            || notice.body != prior.body(&secondary, &id, notice.evidence)?
        {
            return Err(Rejected);
        }
        let setup = Self {
            primary,
            secondary,
            head,
        };
        setup.check_head(journal)?;
        setup.check_proof(proof)?;
        Ok(setup)
    }
}

/// Select a local pin by device reference. The reference is untrusted
/// until the verifier compares the entire endorsement with its reconstruction.
fn sender(message: &[u8]) -> Result<DeviceId> {
    let mut r = Reader::new(message);
    r.array(11)?;
    r.text(32)?;
    for _ in 0..4 {
        r.uint()?;
    }
    r.fixed::<64>()?;
    Ok(DeviceId::from_bytes(r.fixed()?))
}
