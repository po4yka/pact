// SPDX-License-Identifier: MPL-2.0

use super::{
    Authorization, Direction, Journal, Key, Pairing, Phase, Reader, Rejected, Result, Retired,
    RoutingReference, Secret, Stale, SystemEntropy, Writer, Zeroizing, capsule, digest,
    message::{body, message, predecessor, proof},
    pin_mut,
};
use crate::identity::{Card, Enrollment};
use hpke::Serializable;
use p256::elliptic_curve::ctutils::CtEq;
use pact_trust::Reading;

/// Reserves unique per-contact references even if local offers share a device public key.
fn reserve(journal: &Journal, key: &Key, shared_local: bool) -> Result<()> {
    let all = key.hashes()?;
    let hashes = if shared_local { &all[1..] } else { &all[..] };
    if key.request == key.response
        || [key.request, key.response]
            .iter()
            .any(|v| v.as_bytes() == &[0; 32])
    {
        return Err(Rejected);
    }
    let local = Card::read(&journal.profile.as_ref().ok_or(Stale)?.card)?;
    if all.contains(&digest(&local.encryption.to_bytes())) {
        return Err(Rejected);
    }
    for raw in journal.introductions.pending_routes() {
        check_references(raw, hashes)?;
    }
    for pin in &journal.pins {
        let card = Card::read(&pin.peer)?;
        if all.contains(&digest(&card.encryption.to_bytes()))
            || hashes.iter().any(|h| pin.rotation.used.contains(h))
        {
            return Err(Rejected);
        }
        if let Phase::Offer(pending, _) | Phase::Challenge(pending, _) = &pin.rotation.phase
            && pending.hashes()?.iter().any(|h| hashes.contains(h))
        {
            return Err(Rejected);
        }
        for data in [&pin.sent, &pin.received] {
            check_references(data, hashes)?;
        }
        let ended = pin.met.iter().flat_map(|met| &met.former);
        let mut routes = ended.flat_map(|old| &old.routes);
        if routes.any(|route| hashes.contains(&digest(route.as_bytes()))) {
            return Err(Rejected);
        }
    }
    Ok(())
}

fn check_references(raw: &[u8], hashes: &[[u8; 64]]) -> Result<()> {
    let entry = Enrollment::read(raw)?;
    for reference in [entry.route, entry.response] {
        if hashes.contains(&digest(reference.as_bytes())) {
            return Err(Rejected);
        }
    }
    Ok(())
}

fn verify<'a>(sender: &Card, signed: &'a [u8]) -> Result<&'a [u8]> {
    let payload = capsule::parse(signed)?;
    if payload.evidence.is_some() {
        return Err(Rejected);
    }
    sender
        .authority()?
        .keys
        .verify(payload.message, payload.classic, payload.quantum)?;
    Ok(payload.message)
}

fn endorse(p: &Pairing, auth: &mut Authorization<'_>, tbs: &[u8]) -> Result<Secret> {
    let signed = Zeroizing::new(auth.sign(tbs, true)?);
    if verify(p.cards()?.0, &signed)? != tbs {
        return Err(Rejected);
    }
    Ok(signed)
}

pub(super) fn offer(
    p: &Pairing,
    journal: &Journal,
    auth: &mut Authorization<'_>,
) -> Result<(Phase, Vec<u8>)> {
    let pair = p.ready()?;
    let shared = !journal.device_keys.is_empty();
    let (generation, material) = if shared {
        (
            journal.device_keys.generation,
            journal.device_keys.seed.clone(),
        )
    } else {
        (
            pair.local.generation.checked_add(1).ok_or(Stale)?,
            Zeroizing::new(capsule::generate()?.to_vec()),
        )
    };
    if generation <= pair.local.generation {
        return Err(Stale);
    }
    let next = Key {
        generation,
        material,
        request: RoutingReference::from_bytes(SystemEntropy::public_bytes()?),
        response: RoutingReference::from_bytes(SystemEntropy::public_bytes()?),
    };
    reserve(journal, &next, shared)?;
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(6)?;
    w.uint(1)?;
    w.bytes(&predecessor(pair, true)?)?;
    w.uint(next.generation)?;
    w.bytes(&next.public()?.to_bytes())?;
    w.bytes(next.request.as_bytes())?;
    w.bytes(next.response.as_bytes())?;
    let tbs = message(p, true, &Zeroizing::new(w.finish()))?;
    let signed = endorse(p, auth, &tbs)?;
    let packet = p.seal(&pair.route(Direction::Request, true), &signed)?;
    Ok((Phase::Offer(next, digest(&tbs)), packet))
}

pub(super) fn proposal(
    mut p: Pairing,
    packet: &[u8],
    journal: &Journal,
) -> Result<(Key, [u8; 64])> {
    let route = p.ready()?.route(Direction::Request, false);
    let (signed, _) = p.open(&route, packet)?;
    let tbs = verify(p.cards()?.1, &signed)?;
    let mut r = Reader::new(body(&p, tbs)?);
    r.array(6)?;
    r.require(1)?;
    if r.fixed::<64>()? != predecessor(p.ready()?, false)? {
        return Err(Stale);
    }
    let next = Key {
        generation: r.uint()?,
        material: Zeroizing::new(r.bytes(1216)?.to_vec()),
        request: RoutingReference::from_bytes(r.fixed()?),
        response: RoutingReference::from_bytes(r.fixed()?),
    };
    r.finish()?;
    if next.material.len() != 1216 || next.generation <= p.ready()?.peer.generation {
        return Err(Rejected);
    }
    reserve(journal, &next, false)?;
    Ok((next, digest(tbs)))
}

pub(super) fn challenge(
    p: &Pairing,
    key: Key,
    hash: &[u8; 64],
    auth: &mut Authorization<'_>,
) -> Result<(Phase, Vec<u8>)> {
    let public = key.public()?;
    let card = p.cards()?.1.successor(&public)?;
    let secret = capsule::generate()?;
    let (enc, ct) = capsule::encrypt(&public, hash, &card.hash, secret.as_slice())?;
    let mut w = Writer::default();
    w.array(4)?;
    w.uint(2)?;
    w.bytes(hash)?;
    w.bytes(&enc)?;
    w.bytes(&ct)?;
    let tbs = message(p, true, &w.finish())?;
    let expected = message(p, false, &proof(digest(&tbs), secret.as_slice())?)?;
    drop(secret);
    let signed = endorse(p, auth, &tbs)?;
    let mut route = p.ready()?.route(Direction::Request, true);
    route.generation = key.generation;
    route.bundle = card.bundle()?;
    route.capsule.reference = key.request;
    Ok((
        Phase::Challenge(key, expected),
        capsule::seal(&public, &route, &signed)?,
    ))
}

pub(super) fn prove(
    p: &Pairing,
    key: &Key,
    hash: &[u8; 64],
    packet: &[u8],
    auth: &mut Authorization<'_>,
) -> Result<Vec<u8>> {
    let card = p.cards()?.0.successor(&key.public()?)?;
    let mut route = p.ready()?.route(Direction::Request, false);
    route.generation = key.generation;
    route.bundle = card.bundle()?;
    route.capsule.reference = key.request;
    let private = key.private()?;
    let (signed, _) = capsule::open(&private, &route, packet)?;
    let challenge = verify(p.cards()?.1, &signed)?;
    let mut r = Reader::new(body(p, challenge)?);
    r.array(4)?;
    r.require(2)?;
    if r.fixed::<64>()? != *hash {
        return Err(Stale);
    }
    let enc = r.bytes(1120)?;
    let ct = r.bytes(48)?;
    r.finish()?;
    let secret = capsule::decrypt(&private, hash, &card.hash, enc, ct)?;
    let tbs = message(p, true, &proof(digest(challenge), &secret)?)?;
    drop(secret);
    let signature = endorse(p, auth, &tbs)?;
    p.seal(&p.ready()?.route(Direction::Request, true), &signature)
}

pub(super) fn activate_local(journal: &mut Journal, id: &[u8], now: Reading) -> Result<()> {
    journal.tick_rotation(now)?;
    let started = journal.device_keys.overlap.as_ref().map(|cut| cut.start);
    let pin = pin_mut(journal, id)?;
    let state = &mut pin.rotation;
    let Phase::Offer(next, _) = std::mem::take(&mut state.phase) else {
        return Err(Stale);
    };
    state.used.extend(next.hashes()?);
    let live_hash = pin
        .live
        .as_ref()
        .filter(|l| l.status.open())
        .map_or_else(Vec::new, |l| digest(&l.content).to_vec());
    let previous = state
        .retired
        .take()
        .is_some_and(|r| !live_hash.is_empty() && r.live_hash == live_hash);
    let predecessor = state.local.replace(next);
    if !state.pending || state.retain {
        state.retired = Some(Retired {
            key: predecessor,
            boot: now.boot,
            start: if state.pending {
                started.ok_or(Stale)?
            } else {
                now.elapsed
            },
            last: now.elapsed,
            live_hash,
        });
    }
    state.pending = false;
    state.retain = false;
    if previous {
        journal.finish(id, crate::TrialStatus::Expired, None)?;
    }
    Ok(())
}

pub(super) fn accept(mut p: Pairing, packet: &[u8], expected: &[u8]) -> Result<()> {
    let route = p.ready()?.route(Direction::Request, false);
    let (signed, _) = p.open(&route, packet)?;
    let tbs = verify(p.cards()?.1, &signed)?;
    if !bool::from(expected.ct_eq(tbs)) {
        return Err(Rejected);
    }
    Ok(())
}
