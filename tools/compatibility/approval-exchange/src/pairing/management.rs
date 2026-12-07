// SPDX-License-Identifier: MPL-2.0

use super::{Card, Exchange, Rejected, Result, Zeroizing, capsule};
use crate::api::Signatures;
use pact_crypto::signature::{CompositeVerifyingKey, MlDsa87PublicKey, P256PublicKey};

/// Only management keys from the compared offer can endorse an update.
pub(super) fn verify<'a>(sender: &Card, signed: &'a [u8]) -> Result<&'a [u8]> {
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
    let classic = e.callback(|n| n.sign_management_classic(tbs.to_vec()))?;
    if classic.is_empty() || classic.len() > 72 {
        return Err(Rejected);
    }
    let quantum = e.callback(|n| n.sign_management_quantum(tbs.to_vec()))?;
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
