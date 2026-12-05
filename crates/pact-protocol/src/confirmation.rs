// SPDX-License-Identifier: MPL-2.0

//! Checks the original bytes returned by Android Protected Confirmation.

use pact_codec::Reader;
use pact_crypto::signature::P256PublicKey;
use pact_types::ErrorCategory;

/// Values the verifier must derive independently from the pending operation.
pub struct Prompt {
    /// Complete visible text including the decision.
    pub text: String,
    /// Request-specific binding. Android does not display it.
    pub extra: Vec<u8>,
}

impl Prompt {
    /// Verifies both fields and the P-256 signature of the system CBOR.
    /// The caller must establish the key's registration and hardware attestation.
    ///
    /// # Errors
    ///
    /// Returns `MalformedInput` for a malformed or oversized blob and
    /// `InvalidEvidence` if the contents or signature differ.
    pub fn verify(
        &self,
        key: &P256PublicKey,
        system: &[u8],
        signature: &[u8],
    ) -> Result<(), ErrorCategory> {
        if system.len() > 4096 || signature.len() > 72 {
            return Err(ErrorCategory::MalformedInput);
        }
        self.match_system(system)?;
        key.verify_confirmation(system, signature)
    }

    fn match_system(&self, system: &[u8]) -> Result<(), ErrorCategory> {
        let mut r = Reader::new(system);
        r.map(2)?;
        let mut prompt = None;
        let mut extra = None;
        for _ in 0..2 {
            match r.text(6)? {
                "prompt" if prompt.is_none() => prompt = Some(r.text(4096)?),
                "extra" if extra.is_none() => extra = Some(r.bytes(256)?),
                _ => return Err(ErrorCategory::MalformedInput),
            }
        }
        r.finish()?;
        if prompt != Some(self.text.as_str()) || extra != Some(self.extra.as_slice()) {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }
}

/// Checks system field decoding independently of signature verification.
#[cfg(fuzzing)]
#[doc(hidden)]
#[must_use]
pub fn matches_test_prompt(system: &[u8]) -> bool {
    Prompt {
        text: String::from("OK"),
        extra: vec![1],
    }
    .match_system(system)
    .is_ok()
}

#[cfg(test)]
mod tests;
