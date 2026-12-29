// SPDX-License-Identifier: MPL-2.0

//! The signed response to a decision of the user
//! (`docs/ARCHITECTURE.md` §7.6, §15.1, §15.4, §15.5).
//!
//! [`PreparedApproval::sign_response`] takes the operation ID and the
//! decision that the UI passes back. It checks them against the prepared
//! model, puts the decision into the response, and only then asks the
//! native signer for the two signatures. After each native callback it
//! checks the operation token and the deadline again: the session
//! generation, the device epoch, the policy version, and the cancellation
//! generation must be the values of the token.
//! It verifies both signatures of the finished response with the pinned
//! bundle of this device before it returns the response.
//!
//! The function does not commit the response. The caller commits it durably
//! before the UI shows it or the transport sends it
//! (`docs/ARCHITECTURE.md` §9.4).

use pact_crypto::vault::digest;
use pact_types::{
    CancellationGeneration, DeviceEpoch, ErrorCategory, OperationId, OperationToken, PayloadHash,
    PolicyVersion, SessionGeneration,
};

use crate::binding::{AddressedRequest, LocalTime, Route};
use crate::confirmation::Prompt;
use crate::response::{ApprovalKey, Payload, ReplyPins, evidence};
use crate::{Decision, PreparedApproval};

/// The key of one half of the hybrid signature
/// (`docs/CRYPTOGRAPHY.md` §7).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum SignatureKey {
    /// The ECDSA P-256 key of the approval bundle.
    Classic,
    /// The ML-DSA-87 key of the approval bundle.
    Quantum,
}

/// The position of a system authorization prompt in the operation of a
/// decision (`docs/DESIGN.md` §5.2.3). The total is the prompt count of the
/// review model. With one prompt, both signatures have the step 1 of 1.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct AuthorizationStep {
    /// The position, from 1.
    pub position: u8,
    /// The number of authorizations of the operation.
    pub total: u8,
}

/// The state of the unlocked session at a native return. Each value must
/// be the value of the operation token (`docs/ARCHITECTURE.md` §15.4).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct SessionState {
    /// The generation of the unlocked session.
    pub session_generation: SessionGeneration,
    /// The current epoch of this device.
    pub device_epoch: DeviceEpoch,
    /// The current version of the request policy that the relationship
    /// pins. It is not the `responder_policy_version` of the response.
    pub policy_version: PolicyVersion,
    /// The cancellation generation of the operation.
    pub cancellation_generation: CancellationGeneration,
}

/// The native side of a decision: the clock, the session, Protected
/// Confirmation, and the two keys of the approval bundle
/// (`docs/ARCHITECTURE.md` §15.2).
///
/// [`ResponseSigner::confirm`], [`ResponseSigner::sign_confirmation`], and
/// [`ResponseSigner::sign`] can wait for a system prompt. They return an
/// error when the user cancels, when the prompt fails, or when the platform
/// cannot complete it.
pub trait ResponseSigner {
    /// Returns the current local time.
    ///
    /// # Errors
    ///
    /// Returns an error when the clock is not available.
    fn now(&mut self) -> Result<LocalTime, ErrorCategory>;

    /// Returns the current state of the unlocked session.
    ///
    /// # Errors
    ///
    /// Returns an error when the session is locked.
    fn session(&mut self) -> Result<SessionState, ErrorCategory>;

    /// Shows the text of Protected Confirmation and returns the exact
    /// confirmation bytes that the system signed. The text is the complete
    /// prompt text, so it has no step number (`docs/DESIGN.md` §5.2.2).
    ///
    /// # Errors
    ///
    /// Returns an error when the user cancels or the system fails.
    fn confirm(&mut self, text: &str, extra: &[u8]) -> Result<Vec<u8>, ErrorCategory>;

    /// Returns the signature of the Protected Confirmation key over the last
    /// confirmation bytes.
    ///
    /// # Errors
    ///
    /// Returns an error when the key operation fails.
    fn sign_confirmation(&mut self) -> Result<Vec<u8>, ErrorCategory>;

    /// Signs the exact `ToBeSigned` bytes of the response with one key of
    /// `bundle`. An error of the biometric key MUST NOT lead to a signature of
    /// the ordinary key: the user selects that key in a separate action. The token binds the callback to the operation:
    /// its `immutable_payload_hash` is the hash of `message`.
    ///
    /// # Errors
    ///
    /// Returns an error when the user cancels or the key operation fails.
    fn sign(
        &mut self,
        bundle: ApprovalKey,
        key: SignatureKey,
        token: &OperationToken,
        message: &[u8],
        step: AuthorizationStep,
    ) -> Result<Vec<u8>, ErrorCategory>;
}

/// A response that both signatures of this device sign. It is not committed.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SignedResponse {
    /// The exact `ToBeSigned` bytes of the response.
    pub message: Vec<u8>,
    /// The ECDSA P-256 signature.
    pub classic: Vec<u8>,
    /// The ML-DSA-87 signature.
    pub quantum: Vec<u8>,
    /// The Protected Confirmation evidence, when the policy has a key for it.
    pub evidence: Option<Vec<u8>>,
    /// The decision in the response.
    pub decision: Decision,
}

impl PreparedApproval {
    /// Makes the signed response to the decision of the user.
    ///
    /// `pins` are the pins of this device as the responder: its own pinned
    /// approval bundle, its biometric bundle for this relationship, and its
    /// Protected Confirmation key when the policy has one. The user selects the
    /// decision and the key. `route` is the response route of the request.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::StaleState`] for a different operation, a
    /// request that is not the request of the model, a value of the token
    /// that changed, or a passed deadline. Returns
    /// [`ErrorCategory::UnsupportedCapability`] before any native call when
    /// the policy requires Protected Confirmation and this device has no
    /// confirmation key. When this device has an enrolled confirmation key,
    /// the response always has the proof (`docs/ARCHITECTURE.md` §14.4).
    /// Returns
    /// [`ErrorCategory::MalformedInput`] for a decision that the request does
    /// not permit. Returns the error of a native callback, and
    /// [`ErrorCategory::InvalidEvidence`] when a signature or the evidence
    /// does not verify, or when `pins` do not permit the key for the decision. On each error, Rust drops each signature that it
    /// already has.
    pub fn sign_response(
        &self,
        request: &mut AddressedRequest,
        pins: &ReplyPins<'_>,
        route: &Route,
        selection: (OperationId, Decision, ApprovalKey),
        signer: &mut dyn ResponseSigner,
    ) -> Result<SignedResponse, ErrorCategory> {
        let (operation, decision, key) = selection;
        let decision = self.select(operation, decision)?;
        let token = self.token();
        if token.immutable_payload_hash != PayloadHash::from_bytes(*request.hash().as_bytes()) {
            return Err(ErrorCategory::StaleState);
        }
        let (evidence, now) = self.confirmation(request, pins, (decision, key), signer)?;
        let total = self.review().authorization_prompts.get();
        let message = pins.prepare(request, now, route, (decision, key), evidence.as_deref())?;
        let signing = OperationToken {
            immutable_payload_hash: PayloadHash::from_bytes(digest(&message)),
            ..*token
        };
        let classic = signer.sign(
            key,
            SignatureKey::Classic,
            &signing,
            &message,
            step(1, total),
        )?;
        self.recheck(signer, request)?;
        let quantum = signer.sign(
            key,
            SignatureKey::Quantum,
            &signing,
            &message,
            step(total, total),
        )?;
        let now = self.recheck(signer, request)?;
        let payload = Payload {
            message: &message,
            classic: &classic,
            quantum: &quantum,
            evidence: evidence.as_deref(),
        };
        let binding = pins.verify(request, now, route.capsule, route, &payload)?;
        if binding.decision != decision {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(SignedResponse {
            message,
            classic,
            quantum,
            evidence,
            decision,
        })
    }

    fn confirmation(
        &self,
        request: &mut AddressedRequest,
        pins: &ReplyPins<'_>,
        (decision, key): (Decision, ApprovalKey),
        signer: &mut dyn ResponseSigner,
    ) -> Result<(Option<Vec<u8>>, LocalTime), ErrorCategory> {
        let enrolled = pins.confirmation.is_some();
        if request.policy().confirmation_required && !enrolled {
            return Err(ErrorCategory::UnsupportedCapability);
        }
        pins.pinned(key, decision)?;
        let now = self.recheck(signer, request)?;
        if !enrolled {
            return Ok((None, now));
        }
        let prompt = Prompt::contact_check(request, decision)?;
        let system = signer.confirm(&prompt.text, &prompt.extra)?;
        self.recheck(signer, request)?;
        prompt.match_system(&system)?;
        let signature = signer.sign_confirmation()?;
        let now = self.recheck(signer, request)?;
        Ok((Some(evidence(&system, &signature)?), now))
    }

    fn recheck(
        &self,
        signer: &mut dyn ResponseSigner,
        request: &mut AddressedRequest,
    ) -> Result<LocalTime, ErrorCategory> {
        let now = signer.now()?;
        request.check_deadline(now)?;
        let session = signer.session()?;
        let token = self.token();
        if session.session_generation != token.session_generation
            || session.device_epoch != token.device_epoch
            || session.policy_version != token.policy_version
            || session.cancellation_generation != token.cancellation_generation
        {
            return Err(ErrorCategory::StaleState);
        }
        Ok(now)
    }
}

const fn step(position: u8, total: u8) -> AuthorizationStep {
    AuthorizationStep { position, total }
}
