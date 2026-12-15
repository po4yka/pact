// SPDX-License-Identifier: MPL-2.0

use super::{Card, Exchange, Rejected, Result, Zeroizing, capsule};
use crate::api::Signatures;
use p256::elliptic_curve::ctutils::CtEq;
use pact_crypto::signature::{CompositeVerifyingKey, MlDsa87PublicKey, P256PublicKey};

/// Only management keys from the compared offer can endorse an update.
pub(crate) fn verify<'a>(sender: &Card, signed: &'a [u8]) -> Result<&'a [u8]> {
    let payload = capsule::parse(signed)?;
    verify_fields(sender, &payload)?;
    Ok(payload.message)
}

pub(crate) fn verify_fields(
    sender: &Card,
    payload: &pact_protocol::response::Payload<'_>,
) -> Result<()> {
    if payload.evidence.is_some() {
        return Err(Rejected);
    }
    let verifier = CompositeVerifyingKey::new(
        P256PublicKey::from_bytes(&sender.management.classic)?,
        MlDsa87PublicKey::from_bytes(&sender.management.quantum)?,
    );
    verifier.verify(payload.message, payload.classic, payload.quantum)?;
    Ok(())
}

pub(crate) fn endorse(e: &Exchange, local: &Card, tbs: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    endorse_pair(e, local, tbs, 1, 2)
}

pub(crate) fn endorse_pair(
    e: &Exchange,
    local: &Card,
    tbs: &[u8],
    first: u8,
    total: u8,
) -> Result<Zeroizing<Vec<u8>>> {
    let classic = e.callback(|n| {
        n.sign_management_classic(tbs.to_vec(), crate::Authorization::new(first, total))
    })?;
    if classic.is_empty() || classic.len() > 72 {
        return Err(Rejected);
    }
    let quantum = e.callback(|n| {
        n.sign_management_quantum(tbs.to_vec(), crate::Authorization::new(first + 1, total))
    })?;
    if quantum.len() != 4627 {
        return Err(Rejected);
    }
    let signed = Zeroizing::new(capsule::signed(
        tbs,
        &Signatures { classic, quantum },
        None,
    )?);
    if verify(local, &signed)? != tbs {
        return Err(Rejected);
    }
    Ok(signed)
}

pub(crate) fn matches_proof(expected: &[u8], received: &[u8]) -> bool {
    bool::from(expected.ct_eq(received))
}

#[test]
fn challenge_proofs_require_every_byte_and_the_exact_length() {
    let expected = [23; 64];
    assert!(matches_proof(&expected, &expected));
    assert!(!matches_proof(&expected, &expected[..63]));
    assert!(!matches_proof(&expected, &[23; 65]));
    for i in 0..expected.len() {
        let mut changed = expected;
        changed[i] ^= 1;
        assert!(!matches_proof(&expected, &changed));
    }
}
