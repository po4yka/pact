// SPDX-License-Identifier: MPL-2.0

//! The outbox, pending direct bindings and replay ledger stay in the journal.

use super::{
    Card, Id, Journal, MAX_PACKET, MAX_STATE, Rejected, Result, Secret, Stale, TrialIntroduction,
    wire::{Context, Hash},
};
use crate::{deferred::reading_moved, pairing::fingerprint};
use pact_codec::{Reader, Writer};
use pact_trust::Reading;
use std::collections::{BTreeMap, BTreeSet};
use zeroize::{Zeroize, Zeroizing};

const LIMIT: usize = 2048;

#[derive(Default)]
pub(crate) struct Introductions {
    pub(super) pending: Option<Pending>,
    pub(super) provenance: BTreeSet<Id>,
    retired: BTreeSet<Id>,
    /// Inactive local routes after step 7, indexed by the exact contact card.
    pub(super) reserved: BTreeMap<Hash, Secret>,
}

#[derive(Clone)]
pub(super) struct Pending {
    pub context: Context,
    pub primary: Id,
    /// The broker's contact, or the new direct relationship after activation.
    pub contact: Id,
    pub peer: Vec<u8>,
    pub event: Vec<u8>,
    pub start: Reading,
    pub last: Reading,
    pub step: u32,
    pub sent: Secret,
    pub received: Secret,
    pub challenge: Hash,
    pub previous: Hash,
    pub output: Vec<u8>,
}

impl Pending {
    pub(super) fn begin(
        context: Context,
        primary: Id,
        peer: Card,
        event: Vec<u8>,
        now: Reading,
    ) -> Self {
        Self {
            context,
            primary,
            contact: [0; 32],
            peer: peer.bytes,
            event,
            start: now,
            last: now,
            step: 0,
            sent: Secret::default(),
            received: Secret::default(),
            challenge: [0; 64],
            previous: [0; 64],
            output: vec![],
        }
    }
    pub(super) fn check(&self, now: Reading) -> Result<()> {
        if self.start.permits(now, self.context.expires)
            && self.last.permits(now, self.context.expires)
        {
            Ok(())
        } else {
            Err(Stale)
        }
    }
    pub(super) fn display(&self, c: &Card, preview: Option<u32>) -> TrialIntroduction {
        TrialIntroduction {
            peer_id: fingerprint(c.device.as_bytes()),
            peer_name: c.name.as_str().to_owned(),
            step: preview.unwrap_or(self.step),
            packet: if preview.is_none() {
                self.output.clone()
            } else {
                vec![]
            },
        }
    }
    pub(super) fn available(&self, j: &Journal) -> Result<()> {
        super::in_person(j, &self.primary)?;
        if self.broker() {
            super::in_person(j, &self.contact)?;
        }
        if matches!(self.step, 8 | 9) {
            let peer = Card::read(&self.peer)?;
            if !j.pins.iter().any(|p| p.device == peer.device && !p.revoked) {
                return Err(Stale);
            }
        }
        Ok(())
    }
    pub(super) fn broker(&self) -> bool {
        matches!(self.step, 1 | 3 | 5)
    }
    fn encode(&self, w: &mut Writer) -> Result<()> {
        w.array(13)?;
        w.bytes(&self.context.encode()?)?;
        w.bytes(&self.primary)?;
        w.bytes(&self.contact)?;
        w.bytes(&self.peer)?;
        w.bytes(&self.event)?;
        for reading in [self.start, self.last] {
            w.array(3)?;
            w.uint(reading.utc)?;
            w.uint(reading.elapsed)?;
            w.bytes(&reading.boot)?;
        }
        w.uint(self.step.into())?;
        w.bytes(&self.sent)?;
        w.bytes(&self.received)?;
        w.bytes(&self.challenge)?;
        w.bytes(&self.previous)?;
        w.bytes(&self.output)?;
        Ok(())
    }
    fn decode(r: &mut Reader<'_>) -> Result<Self> {
        r.array(13)?;
        let value = Self {
            context: Context::read(r.bytes(512)?)?,
            primary: r.fixed()?,
            contact: r.fixed()?,
            peer: r.bytes(8192)?.to_vec(),
            event: r.bytes(32768)?.to_vec(),
            start: clock(r)?,
            last: clock(r)?,
            step: u32::try_from(r.uint()?).map_err(|_| Rejected)?,
            sent: Zeroizing::new(r.bytes(128)?.to_vec()),
            received: Zeroizing::new(r.bytes(128)?.to_vec()),
            challenge: r.fixed()?,
            previous: r.fixed()?,
            output: r.bytes(MAX_PACKET)?.to_vec(),
        };
        if !(1..=9).contains(&value.step) || (value.step == 9) != value.output.is_empty() {
            return Err(Rejected);
        }
        value.check(value.last)?;
        Card::read(&value.peer)?;
        Ok(value)
    }
}

fn clock(r: &mut Reader<'_>) -> Result<Reading> {
    r.array(3)?;
    Ok(Reading {
        utc: r.uint()?,
        elapsed: r.uint()?,
        boot: r.fixed()?,
    })
}

impl Introductions {
    pub(crate) fn pending_clock(&self) -> Option<(Reading, Reading)> {
        self.pending.as_ref().map(|p| (p.start, p.last))
    }

    pub(crate) fn pending_routes(&self) -> impl Iterator<Item = &[u8]> {
        self.pending
            .iter()
            .flat_map(|p| [p.sent.as_slice(), p.received.as_slice()])
            .filter(|bytes| !bytes.is_empty())
            .chain(self.reserved.values().map(|route| route.as_slice()))
    }
    pub(crate) fn was_introduced(&self, id: &Id) -> bool {
        self.provenance.contains(id)
    }
    pub(crate) fn expire(&mut self, now: Reading) {
        if let Some(p) = &mut self.pending {
            if p.check(now).is_err() {
                self.pending = None;
            } else if reading_moved(p.last, now) {
                p.last = now;
            }
        }
    }
    pub(crate) fn invalidate(&mut self, id: &[u8]) {
        if self
            .pending
            .as_ref()
            .is_some_and(|p| p.primary == id || p.contact == id)
        {
            self.pending = None;
        }
    }
    /// Drops the origin of a removed contact. Used nonces stay retired.
    pub(crate) fn forget(&mut self, id: &Id) {
        self.invalidate(id);
        self.provenance.remove(id);
    }
    pub(crate) fn is_empty(&self) -> bool {
        self.pending.is_none()
            && self.provenance.is_empty()
            && self.retired.is_empty()
            && self.reserved.is_empty()
    }
    pub(super) fn check_new(&self, ctx: &Context) -> Result<()> {
        if self.retired.contains(&ctx.nonce) || self.retired.len() >= LIMIT {
            return Err(Rejected);
        }
        Ok(())
    }
    pub(super) fn save(&mut self, p: Pending) {
        self.retired.insert(p.context.nonce);
        self.pending = Some(p);
    }
    pub(crate) fn encode(&self) -> Result<Secret> {
        let mut w = Writer::with_cleanup(Zeroize::zeroize);
        w.array(if self.reserved.is_empty() { 3 } else { 4 })?;
        for ids in [&self.provenance, &self.retired] {
            w.array(u64::try_from(ids.len()).map_err(|_| Rejected)?)?;
            for id in ids {
                w.bytes(id)?;
            }
        }
        w.array(u64::from(self.pending.is_some()))?;
        if let Some(p) = &self.pending {
            p.encode(&mut w)?;
        }
        if !self.reserved.is_empty() {
            if self.reserved.len() > 64 {
                return Err(super::Unavailable);
            }
            w.array(u64::try_from(self.reserved.len()).map_err(|_| Rejected)?)?;
            for (card, route) in &self.reserved {
                w.array(2)?;
                w.bytes(card)?;
                w.bytes(route)?;
            }
        }
        let bytes = Zeroizing::new(w.finish());
        if bytes.len() > MAX_STATE {
            return Err(Rejected);
        }
        Ok(bytes)
    }
    pub(crate) fn decode(bytes: &[u8]) -> Result<Self> {
        if bytes.is_empty() {
            return Ok(Self::default());
        }
        if bytes.len() > MAX_STATE {
            return Err(Rejected);
        }
        let mut s = Self::default();
        let mut r = Reader::new(bytes);
        let reserved = r.array_in(3..=4)? == 4;
        for (set, max) in [
            (&mut s.provenance, 64),
            (&mut s.retired, u64::try_from(LIMIT).map_err(|_| Rejected)?),
        ] {
            for _ in 0..r.array_in(0..=max)? {
                if !set.insert(r.fixed()?) {
                    return Err(Rejected);
                }
            }
        }
        if r.array_in(0..=1)? == 1 {
            let p = Pending::decode(&mut r)?;
            if !s.retired.contains(&p.context.nonce) {
                return Err(Rejected);
            }
            s.pending = Some(p);
        }
        if reserved {
            for _ in 0..r.array_in(1..=64)? {
                r.array(2)?;
                let card = r.fixed()?;
                let route = crate::identity::Enrollment::read(r.bytes(128)?)?;
                if route.generation != crate::pairing::GENERATION
                    || s.reserved.insert(card, route.bytes).is_some()
                {
                    return Err(Rejected);
                }
            }
        }
        r.finish()?;
        Ok(s)
    }
}
