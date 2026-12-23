// SPDX-License-Identifier: MPL-2.0

//! A paper copy is public evidence. It has no archive key or private material.

use crate::{
    TrialError::Rejected, TrialExchange, capsule, error::Result, exchange::guard, identity::Card,
    pairing::fingerprint,
};
use pact_codec::{Reader, Writer};

const DOMAIN: &str = "Pact/Trial/Emergency/1";
const LIMIT: usize = 16_384;

/// The verified contents of one paper set. The holder still needs to
/// compare the device identifier with a known value.
#[derive(uniffi::Record)]
pub struct TrialEmergency {
    /// The identifier of the enclosed device card.
    pub device_id: String,
    /// The original signed self-revocation, for export as a public file.
    pub event: Vec<u8>,
}

fn verify(card: &Card, event: &[u8]) -> Result<()> {
    if event.len() > 8192 {
        return Err(Rejected);
    }
    let signed = capsule::parse(event)?;
    if signed.evidence.is_some() {
        return Err(Rejected);
    }
    card.authority()?
        .check_revocation(signed.message, signed.classic, signed.quantum)?;
    Ok(())
}

#[uniffi::export]
impl TrialExchange {
    /// Package an existing self-revocation of this phone. Print the first
    /// complete sequence from an Emergency encoder. Keep no local copy.
    ///
    /// # Errors
    /// Requires a local identity and a matching signature pair.
    pub fn emergency_copy(&self, event: Vec<u8>) -> Result<Vec<u8>> {
        self.run(move |s| {
            let card = s.journal.local_card()?;
            verify(&card, &event)?;
            let mut w = Writer::default();
            w.array(3)?;
            w.text(DOMAIN)?;
            w.bytes(&card.bytes)?;
            w.bytes(&event)?;
            if w.byte_count() > LIMIT {
                return Err(Rejected);
            }
            Ok(w.finish())
        })
    }
}

/// Verify an emergency copy without a journal, even after loss of the device.
/// This verifies consistency only. Each contact must check its own pin.
///
/// # Errors
/// Rejects incomplete, oversized, mixed, modified or unrelated records.
#[uniffi::export]
pub fn trial_read_emergency(bytes: Vec<u8>) -> Result<TrialEmergency> {
    guard(move || {
        if bytes.len() > LIMIT {
            return Err(Rejected);
        }
        let mut r = Reader::new(&bytes);
        r.array(3)?;
        if r.text(32)? != DOMAIN {
            return Err(Rejected);
        }
        let card = Card::read(r.bytes(8192)?)?;
        let event = r.bytes(8192)?;
        r.finish()?;
        verify(&card, event)?;
        Ok(TrialEmergency {
            device_id: fingerprint(card.device.as_bytes()),
            event: event.to_vec(),
        })
    })
}
