// SPDX-License-Identifier: MPL-2.0

//! Local distrust and the portable identity-scope self-revocation of ADR-039.

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, TrialStep, capsule,
    error::Result,
    identity::Card,
    journal::reading,
    signer::local_time,
};

/// Per-use authorization with the management key pair, separate from approval keys.
#[uniffi::export(callback_interface)]
pub trait TrialManagement: Send + Sync {
    /// Signs the identity endorsement with the management P-256 key.
    ///
    /// # Errors
    ///
    /// Fails if the user cancels or the key is unavailable.
    fn sign_management_classic(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>>;
    /// Signs the same bytes with the management ML-DSA key.
    ///
    /// # Errors
    ///
    /// Fails if the user cancels or the key is unavailable.
    fn sign_management_quantum(&self, message: Vec<u8>, step: TrialStep) -> Result<Vec<u8>>;
}

#[uniffi::export]
impl TrialExchange {
    /// Stops local trust in the selected device. It cannot be paired again with the same keys.
    ///
    /// # Errors
    ///
    /// Rejects an unknown device or failed commit.
    pub fn revoke(&self, relationship_id: Vec<u8>) -> Result<()> {
        self.run(move |s| {
            s.journal
                .revoke(&relationship_id, &[], reading(local_time(self)?)?)?;
            s.deselect();
            Ok(())
        })
    }

    /// Makes a portable self-revocation for offline custody. No copy stays here.
    ///
    /// # Errors
    ///
    /// Fails before setup, on cancellation, or if either management signature is invalid.
    pub fn self_revocation(&self, signer: Box<dyn TrialManagement>) -> Result<Vec<u8>> {
        self.run(move |s| {
            let card = Card::read(&s.journal.profile.as_ref().ok_or(Stale)?.card)?;
            let authority = card.authority()?;
            let input = authority.revocation_input()?;
            let total = self.prompts.get();
            self.check()?;
            let der =
                signer.sign_management_classic(input.clone(), TrialStep { position: 1, total })?;
            self.check()?;
            let classic = capsule::raw_signature(&der)?;
            let quantum = signer.sign_management_quantum(
                input.clone(),
                TrialStep {
                    position: total,
                    total,
                },
            )?;
            self.check()?;
            authority.check_revocation(&input, &classic, &quantum)?;
            capsule::signed(&input, &classic, &quantum, None)
        })
    }

    /// Applies a portable revocation to the matching verified device.
    ///
    /// # Errors
    ///
    /// Rejects unknown authorities, evidence, malformed inputs or either invalid signature.
    pub fn apply_revocation(&self, event: Vec<u8>) -> Result<()> {
        self.run(move |s| {
            if event.len() > 8192 {
                return Err(Rejected);
            }
            let payload = capsule::parse(&event)?;
            if payload.evidence.is_some() {
                return Err(Rejected);
            }
            let mut found = None;
            for pin in &s.journal.pins {
                let authority = Card::read(&pin.peer)?.authority()?;
                if authority.revocation_input()? == payload.message {
                    authority.check_revocation(
                        payload.message,
                        payload.classic,
                        payload.quantum,
                    )?;
                    if !pin.evidence.is_empty() {
                        return Ok(());
                    }
                    found = Some(pin.id);
                    break;
                }
            }
            let id = found.ok_or(Rejected)?;
            if let Some(pin) = s.journal.pins.iter_mut().find(|p| p.id == id && p.revoked) {
                pin.evidence = event;
            } else {
                s.journal.revoke(&id, &event, reading(local_time(self)?)?)?;
            }
            s.deselect();
            Ok(())
        })
    }
}
