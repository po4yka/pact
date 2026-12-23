// SPDX-License-Identifier: MPL-2.0

//! The Stage B possession statements. The transcript binds both encrypted
//! introductions. The signatures bind both signing purposes to that setup.

use super::{MAX_PROOF, Setup};
use crate::{
    TrialError::{Rejected, Stale, Unavailable},
    TrialExchange, TrialManagement, TrialStep, TrialStore, capsule,
    error::Result,
    journal::{Secret, reading},
    pairing::GENERATION,
    signer::local_time,
};
use pact_codec::{Reader, Writer};
use pact_trust::Reading;
use zeroize::Zeroizing;

pub(crate) struct Authorization<'a> {
    exchange: &'a TrialExchange,
    management: &'a dyn TrialManagement,
    store: &'a dyn TrialStore,
    original: &'a Secret,
    start: Reading,
    last: Reading,
    expires: u64,
}

impl<'a> Authorization<'a> {
    pub(crate) fn new(
        exchange: &'a TrialExchange,
        management: &'a dyn TrialManagement,
        original: &'a Secret,
    ) -> Result<Self> {
        let store = exchange.store.as_deref().ok_or(Unavailable)?;
        let start = reading(local_time(exchange)?)?;
        let expires = start.utc.checked_add(300_000).ok_or(Stale)?;
        Ok(Self {
            exchange,
            management,
            store,
            original,
            start,
            last: start,
            expires,
        })
    }

    fn after_prompt(&mut self) -> Result<()> {
        self.exchange.check()?;
        if &Zeroizing::new(self.store.load()?) != self.original {
            return Err(Stale);
        }
        self.check()
    }

    fn check(&mut self) -> Result<()> {
        let now = reading(local_time(self.exchange)?)?;
        if !self.start.permits(now, self.expires) || !self.last.permits(now, self.expires) {
            return Err(Stale);
        }
        self.last = now;
        self.exchange.check()
    }

    pub(crate) fn sign(&mut self, message: &[u8], management: bool) -> Result<Vec<u8>> {
        let total = self.exchange.prompts.get();
        let first = TrialStep { position: 1, total };
        let last = TrialStep {
            position: total,
            total,
        };
        self.check()?;
        let der = if management {
            self.management
                .sign_management_classic(message.to_vec(), first)?
        } else {
            self.exchange
                .callback(|n| n.sign_classic(message.to_vec(), first))?
        };
        let classic = capsule::raw_signature(&der)?;
        self.after_prompt()?;
        let quantum = if management {
            self.management
                .sign_management_quantum(message.to_vec(), last)?
        } else {
            self.exchange
                .callback(|n| n.sign_quantum(message.to_vec(), last))?
        };
        self.after_prompt()?;
        capsule::signed(message, &classic, &quantum, None)
    }
}

impl Setup {
    fn statement(&self) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(6)?;
        w.bytes(&self.head)?;
        w.bytes(self.primary.device.as_bytes())?;
        w.bytes(self.primary.bundle()?.as_bytes())?;
        w.bytes(self.secondary.device.as_bytes())?;
        w.bytes(self.secondary.bundle()?.as_bytes())?;
        w.bytes(&GENERATION.to_be_bytes())?;
        Ok(w.finish())
    }

    fn object(&self, statement: &[u8], nested: Option<&[u8]>) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(11)?;
        w.text("Pact/Trial/SignedObject/1")?;
        w.uint(1)?;
        w.uint(1)?;
        if nested.is_some() {
            w.uint(13)?;
            w.uint(1)?;
            w.bytes(self.secondary.authority()?.signing.as_bytes())?;
        } else {
            w.uint(14)?;
            w.uint(3)?;
            w.bytes(self.secondary.approval_bundle_hash()?.as_bytes())?;
        }
        w.bytes(self.secondary.device.as_bytes())?;
        w.bytes(&self.primary.nonce)?;
        w.bytes(self.head.first_chunk::<32>().ok_or(Rejected)?)?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(&self.head)?;
        w.array(3)?;
        w.uint(0)?;
        if let Some(approval) = nested {
            let mut body = Writer::default();
            body.array(2)?;
            body.bytes(statement)?;
            body.bytes(approval)?;
            w.bytes(&body.finish())?;
        } else {
            w.bytes(statement)?;
        }
        w.null()?;
        Ok(w.finish())
    }

    pub(super) fn prove(&self, auth: &mut Authorization<'_>) -> Result<Vec<u8>> {
        let statement = self.statement()?;
        let nested = auth.sign(&self.object(&statement, None)?, false)?;
        let proof = auth.sign(&self.object(&statement, Some(&nested))?, true)?;
        self.check_proof(&proof)?;
        Ok(proof)
    }

    pub(super) fn check_proof(&self, proof: &[u8]) -> Result<()> {
        if proof.len() > MAX_PROOF {
            return Err(Rejected);
        }
        let sig = capsule::parse(proof)?;
        let nested = nested_signature(sig.message)?;
        let statement = self.statement()?;
        if sig.evidence.is_some() || sig.message != self.object(&statement, Some(nested))? {
            return Err(Rejected);
        }
        self.secondary
            .authority()?
            .keys
            .verify(sig.message, sig.classic, sig.quantum)?;
        let approval = capsule::parse(nested)?;
        if approval.evidence.is_some() || approval.message != self.object(&statement, None)? {
            return Err(Rejected);
        }
        self.secondary.approval_verifier().verify(
            approval.message,
            approval.classic,
            approval.quantum,
        )?;
        Ok(())
    }
}

/// Extract the nested signatures only. The caller reconstructs both entire
/// messages from local cards and checks exact equality before verification.
fn nested_signature(message: &[u8]) -> Result<&[u8]> {
    let mut r = Reader::new(message);
    r.array(11)?;
    r.text(32)?;
    for _ in 0..4 {
        r.uint()?;
    }
    r.fixed::<64>()?;
    for _ in 0..3 {
        r.fixed::<32>()?;
    }
    r.array(2)?;
    r.require(1)?;
    r.fixed::<64>()?;
    r.array(3)?;
    r.require(0)?;
    let body = r.bytes(6656)?;
    r.null()?;
    r.finish()?;
    let mut r = Reader::new(body);
    r.array(2)?;
    r.bytes(512)?;
    let nested = r.bytes(6144)?;
    r.finish()?;
    Ok(nested)
}
