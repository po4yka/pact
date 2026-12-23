// SPDX-License-Identifier: MPL-2.0

use super::{Pair, Pairing, Reader, Rejected, Result, Writer, Zeroizing, digest};

const UPDATE: u64 = 3;
const MANAGEMENT: u64 = 1;
const LABEL: &str = "Pact/Trial/SignedObject/1";

pub(super) fn message(p: &Pairing, local: bool, body: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    let pair = p.ready()?;
    let card = if local { p.cards()?.0 } else { p.cards()?.1 };
    let (a, b) = if local {
        (&pair.local, &pair.peer)
    } else {
        (&pair.peer, &pair.local)
    };
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(11)?;
    w.text(LABEL)?;
    for n in [1, 1, UPDATE, MANAGEMENT] {
        w.uint(n)?;
    }
    w.bytes(card.authority()?.signing.as_bytes())?;
    w.bytes(a.endpoint.device.as_bytes())?;
    w.bytes(b.member.as_bytes())?;
    w.bytes(pair.relationship.as_bytes())?;
    w.array(2)?;
    w.uint(a.head.version.get())?;
    w.bytes(a.head.state_hash.as_bytes())?;
    w.array(3)?;
    w.uint(0)?;
    w.bytes(body)?;
    w.null()?;
    Ok(Zeroizing::new(w.finish()))
}

pub(super) fn body<'a>(pair: &Pairing, incoming: &'a [u8]) -> Result<&'a [u8]> {
    let mut r = Reader::new(incoming);
    r.array(11)?;
    if r.text(LABEL.len())? != LABEL {
        return Err(Rejected);
    }
    for n in [1, 1, UPDATE, MANAGEMENT] {
        r.require(n)?;
    }
    for len in [64, 32, 32, 32] {
        r.bytes(len)?;
    }
    r.array(2)?;
    r.uint()?;
    r.bytes(64)?;
    r.array(3)?;
    r.require(0)?;
    let bytes = r.bytes(2048)?;
    r.null()?;
    r.finish()?;
    if message(pair, false, bytes)?.as_slice() != incoming {
        return Err(Rejected);
    }
    Ok(bytes)
}

pub(super) fn predecessor(pair: &Pair, local: bool) -> Result<[u8; 64]> {
    let endpoints = if local {
        [&pair.local, &pair.peer]
    } else {
        [&pair.peer, &pair.local]
    };
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(4)?;
    w.uint(2)?;
    w.bytes(pair.policy.as_bytes())?;
    for p in endpoints {
        w.array(6)?;
        w.bytes(p.endpoint.device.as_bytes())?;
        w.uint(p.endpoint.epoch.get())?;
        w.bytes(p.bundle.as_bytes())?;
        w.uint(p.generation)?;
        w.bytes(p.reference.as_bytes())?;
        w.bytes(p.response.as_bytes())?;
    }
    Ok(digest(&Zeroizing::new(w.finish())))
}

pub(super) fn proof(challenge_hash: [u8; 64], secret: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    if secret.len() != 32 {
        return Err(Rejected);
    }
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(3)?;
    w.uint(3)?;
    w.bytes(&challenge_hash)?;
    w.bytes(&digest(secret))?;
    Ok(Zeroizing::new(w.finish()))
}
