// SPDX-License-Identifier: MPL-2.0

use super::{Card, Id, Journal, Rejected, Result, Secret, Stale};
use crate::{capsule, devices::proof::Authorization, identity::read_side, pairing::fingerprint};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use zeroize::Zeroizing;

/// An offer or an answer: a card, a biometric key (ADR-054) and the file header.
const MAX_SIDE_FILE: usize = 12_288;

pub(super) const DAY: u64 = 86_400_000;
pub(super) const OFFER: u64 = 1;
pub(super) const ANSWER: u64 = 2;
pub(super) const INTRO: u64 = 3;
pub(super) const RECEIPT: u64 = 4;
pub(super) const REFERENCE: u64 = 5;
pub(super) const ENDORSED: u64 = 6;

pub(super) struct File<'a> {
    pub kind: u64,
    pub id: Id,
    pub expires: u64,
    pub parent: &'a [u8],
    pub content: &'a [u8],
}

impl File<'_> {
    pub(super) fn encode(&self) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(6)?;
        w.text("Pact/Trial/Invite/1")?;
        w.uint(self.kind)?;
        w.bytes(&self.id)?;
        w.uint(self.expires)?;
        w.bytes(self.parent)?;
        w.bytes(self.content)?;
        Ok(w.finish())
    }
}

pub(super) fn read(bytes: &[u8], now: u64) -> Result<File<'_>> {
    if bytes.len() > 32768 {
        return Err(Rejected);
    }
    let mut r = Reader::new(bytes);
    r.array(6)?;
    if r.text(32)? != "Pact/Trial/Invite/1" {
        return Err(Rejected);
    }
    let f = File {
        kind: r.uint()?,
        id: r.fixed()?,
        expires: r.uint()?,
        parent: r.bytes(128)?,
        content: r.bytes(16384)?,
    };
    r.finish()?;
    if now >= f.expires || f.expires.saturating_sub(now) > DAY || f.encode()? != bytes {
        return Err(Rejected);
    }
    Ok(f)
}

#[derive(Default)]
pub(super) struct Pending {
    pub offer: Vec<u8>,
    pub answer: Vec<u8>,
    pub initiator: bool,
    pub sent: Secret,
    pub intro: Vec<u8>,
    pub received: Vec<u8>,
    pub method: String,
    pub receipt: Vec<u8>,
    pub finished: bool,
    pub last: u64,
    pub witness: Vec<u8>,
    pub delivery: String,
    pub verification: String,
    pub reply_sent: bool,
}

impl Pending {
    pub(super) fn store(&self) -> Result<Secret> {
        let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
        let planned = !self.delivery.is_empty();
        w.array(if planned { 14 } else { 11 })?;
        w.bytes(&self.offer)?;
        w.bytes(&self.answer)?;
        w.uint(u64::from(self.initiator))?;
        w.bytes(&self.sent)?;
        w.bytes(&self.intro)?;
        w.bytes(&self.received)?;
        w.text(&self.method)?;
        w.bytes(&self.receipt)?;
        w.uint(u64::from(self.finished))?;
        w.uint(self.last)?;
        w.bytes(&self.witness)?;
        if planned {
            w.text(&self.delivery)?;
            w.text(&self.verification)?;
            w.uint(u64::from(self.reply_sent))?;
        }
        let bytes = Zeroizing::new(w.finish());
        if bytes.len() > 65536 {
            return Err(Rejected);
        }
        Ok(bytes)
    }
    pub(super) fn load(data: &[u8]) -> Result<Self> {
        let mut r = Reader::new(data);
        let planned = r.array_in(11..=14)? == 14;
        let value = Self {
            offer: r.bytes(MAX_SIDE_FILE)?.to_vec(),
            answer: r.bytes(MAX_SIDE_FILE)?.to_vec(),
            initiator: r.uint()? == 1,
            sent: Zeroizing::new(r.bytes(256)?.to_vec()),
            intro: r.bytes(2048)?.to_vec(),
            received: r.bytes(2048)?.to_vec(),
            method: r.text(256)?.to_owned(),
            receipt: r.bytes(16384)?.to_vec(),
            finished: r.uint()? == 1,
            last: r.uint()?,
            witness: r.bytes(32)?.to_vec(),
            delivery: if planned {
                r.text(16)?.to_owned()
            } else {
                String::new()
            },
            verification: if planned {
                r.text(16)?.to_owned()
            } else {
                String::new()
            },
            reply_sent: planned && r.uint()? == 1,
        };
        r.finish()?;
        if value.store()?.as_slice() != data {
            return Err(Rejected);
        }
        Ok(value)
    }

    pub(super) fn context(&self) -> Result<[u8; 64]> {
        let mut w = Writer::default();
        w.array(3)?;
        w.text("Pact/Trial/Remote/Requests/1")?;
        w.bytes(&self.offer)?;
        w.bytes(&self.answer)?;
        Ok(digest(&w.finish()))
    }
    pub(super) fn statement(&self, head: &[u8; 64], sender: bool, kind: &str) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(4)?;
        w.text(kind)?;
        w.bytes(&self.context()?)?;
        w.bytes(head)?;
        w.uint(u64::from(sender))?;
        Ok(w.finish())
    }
    pub(super) fn code(&self, head: &[u8; 64], sender: bool) -> Result<String> {
        let stage = if self.received.is_empty() { 1 } else { 2 };
        let hash = digest(&self.statement(head, sender, "Pact/Trial/Compare/1")?);
        Ok(format!("pact-check{stage}:{}", fingerprint(&hash)))
    }
    /// A witness knows each person by the card. The context below still binds the
    /// whole offer and answer, and with them a biometric key.
    pub(super) fn reference(&self, now: u64) -> Result<Vec<u8>> {
        let a = read(&self.offer, now)?;
        let b = read(&self.answer, now)?;
        let mut hashes = digest(read_side(a.content)?.0).to_vec();
        hashes.extend_from_slice(&digest(read_side(b.content)?.0));
        File {
            kind: REFERENCE,
            id: a.id,
            expires: a.expires,
            parent: &hashes,
            content: &self.context()?,
        }
        .encode()
    }
}

pub(super) fn check_signature(
    card: &Card,
    bytes: &[u8],
    message: &[u8],
    management: bool,
) -> Result<()> {
    let sig = capsule::parse(bytes)?;
    if sig.evidence.is_some() || sig.message != message {
        return Err(Rejected);
    }
    if management {
        card.authority()?
            .keys
            .verify(message, sig.classic, sig.quantum)?;
    } else {
        card.approval_verifier()
            .verify(message, sig.classic, sig.quantum)?;
    }
    Ok(())
}

pub(super) fn sign_pair(
    auth: &mut Authorization<'_>,
    card: &Card,
    message: &[u8],
) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.array(2)?;
    for purpose in [false, true] {
        let sig = auth.sign(message, purpose)?;
        check_signature(card, &sig, message, purpose)?;
        w.bytes(&sig)?;
    }
    Ok(w.finish())
}

pub(super) fn verify_pair(card: &Card, bytes: &[u8], message: &[u8]) -> Result<()> {
    let mut r = Reader::new(bytes);
    r.array(2)?;
    for purpose in [false, true] {
        check_signature(card, r.bytes(6144)?, message, purpose)?;
    }
    r.finish()?;
    Ok(())
}

pub(super) fn witnesses(j: &Journal, packet: &[u8], now: u64) -> Result<String> {
    let f = read(packet, now)?;
    if f.kind != REFERENCE || f.content.len() != 64 || f.parent.len() != 128 {
        return Err(Rejected);
    }
    let mut labels = Vec::new();
    for hash in f.parent.as_chunks::<64>().0 {
        let pin = j
            .pins
            .iter()
            .find(|p| {
                !p.revoked
                    && !j.introductions.was_introduced(&p.id)
                    && p.remote.is_none()
                    && digest(&p.peer) == *hash
            })
            .ok_or(Stale)?;
        j.check_operation(j.local_card()?.device, pin.device, false)?;
        let card = Card::read(&pin.peer)?;
        if labels.is_empty() && f.parent.ends_with(hash) {
            return Err(Rejected);
        }
        labels.push(format!(
            "{}\n{}",
            card.name.as_str(),
            fingerprint(card.device.as_bytes())
        ));
    }
    Ok(labels.join("\n↔\n"))
}
