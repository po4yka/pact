// SPDX-License-Identifier: MPL-2.0

//! Exact response verification for a request with fixed peer and policy pins.

use pact_codec::{Reader, Writer};
use pact_crypto::{signature::P256PublicKey, vault::digest};
use pact_types::{ErrorCategory, KeyPurpose, MemberReference, PolicyVersion};

use super::{PinnedSigningBundle, TrustHead};
use crate::binding::{
    AddressedRequest, CONFIRMATION_DOMAIN, CapsuleBinding, ConfirmationBinding, LocalTime,
    ResponseBinding, Route,
};
use crate::outcome::{Check, ResponseResult, ResultContext};
use crate::{Decision, confirmation::Prompt};

type Result<T> = core::result::Result<T, ErrorCategory>;

/// The signing bundle of an answer (ADR-054).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ApprovalKey {
    /// The approval keys in the device bundle.
    Ordinary,
    /// The biometric keys that the relationship stores. They sign only an
    /// approval.
    Biometric,
}

/// Local pins for a single response. They must not come from the reply.
pub struct ReplyPins<'a> {
    /// Initiating member who owns the request device.
    pub recipient: MemberReference,
    /// Pinned signing bundle of the responder.
    pub signer: &'a PinnedSigningBundle,
    /// Pinned biometric bundle of the responder for this relationship, or none.
    pub biometric: Option<&'a PinnedSigningBundle>,
    /// Current responder trust head.
    pub head: TrustHead,
    /// Current responder policy version.
    pub policy: PolicyVersion,
    /// Registered and independently attested confirmation key for this device epoch.
    pub confirmation: Option<&'a P256PublicKey>,
}

/// The signed payload after authenticated capsule open.
pub struct Payload<'a> {
    /// Exact signing input.
    pub message: &'a [u8],
    /// Raw low-S P-256 signature.
    pub classic: &'a [u8],
    /// ML-DSA-87 signature.
    pub quantum: &'a [u8],
    /// Canonical encoded proof, if present.
    pub evidence: Option<&'a [u8]>,
}

/// A response as it arrived: the authenticated capsule header, the route
/// of the header, and the signed payload.
pub struct Received<'a> {
    /// The authenticated capsule header.
    pub header: CapsuleBinding,
    /// The route that the header selected.
    pub route: &'a Route,
    /// The signed payload of the capsule.
    pub payload: &'a Payload<'a>,
}

/// Encodes the proof without changing the signed system bytes.
///
/// # Errors
///
/// Rejects oversized fields.
pub fn evidence(system: &[u8], signature: &[u8]) -> Result<Vec<u8>> {
    if system.len() > 4096 || signature.len() > 72 {
        return Err(ErrorCategory::MalformedInput);
    }
    let mut w = Writer::default();
    w.array(2)?;
    w.bytes(system)?;
    w.bytes(signature)?;
    Ok(w.finish())
}

fn confirmation(
    key: Option<&P256PublicKey>,
    request: &AddressedRequest,
    decision: Decision,
    proof: Option<&[u8]>,
) -> Result<Option<ConfirmationBinding<'static>>> {
    let Some(bytes) = proof else { return Ok(None) };
    let key = key.ok_or(ErrorCategory::InvalidEvidence)?;
    let mut r = Reader::new(bytes);
    r.array(2)?;
    let system = r.bytes(4096)?;
    let signature = r.bytes(72)?;
    r.finish()?;
    Prompt::contact_check(request, decision)?.verify(key, system, signature)?;
    Ok(Some(ConfirmationBinding {
        domain: CONFIRMATION_DOMAIN,
        request_hash: request.hash(),
        challenge: request.get().request.challenge,
        decision,
    }))
}

impl ReplyPins<'_> {
    /// Builds the exact signing input after route, proof and freshness checks.
    ///
    /// # Errors
    ///
    /// Rejects a stale request, a mismatched route, key or invalid proof, and
    /// the biometric key for a decline or without a pin.
    pub fn prepare(
        &self,
        request: &mut AddressedRequest,
        now: LocalTime,
        route: &Route,
        (decision, key): (Decision, ApprovalKey),
        proof: Option<&[u8]>,
    ) -> Result<Vec<u8>> {
        let signer = self.pinned(key, decision)?;
        let binding = self.binding(signer, request, route, decision, proof)?;
        request.check_response(now, &binding, route.capsule, route)?;
        self.encode(signer, &binding, proof)
    }

    /// Accepts only the exact locally reconstructed signing input and both signatures.
    /// A different head or policy requires a new exchange.
    ///
    /// # Errors
    ///
    /// Rejects invalid signatures, evidence, addressing, profile pins or freshness.
    pub fn verify(
        &self,
        request: &mut AddressedRequest,
        now: LocalTime,
        header: CapsuleBinding,
        route: &Route,
        payload: &Payload<'_>,
    ) -> Result<ResponseBinding<'static>> {
        self.checks(request, now, header, route, payload)
            .map(|(binding, _)| binding)
            .map_err(|(_, error)| error)
    }

    /// Runs the checks of [`ReplyPins::verify`] in the same order and gives
    /// the result as separate facts (`docs/ARCHITECTURE.md` §16.5). The
    /// result accepts a decision only when [`ReplyPins::verify`] accepts the
    /// same input.
    ///
    /// # Errors
    ///
    /// A response that is too large or that does not have two valid
    /// signatures of one pinned bundle gives
    /// [`ErrorCategory::InvalidEvidence`] and no facts: nothing authenticated
    /// it (`docs/ARCHITECTURE.md` §8.1).
    pub fn verify_result(
        &self,
        request: &mut AddressedRequest,
        now: LocalTime,
        received: &Received<'_>,
        context: ResultContext,
    ) -> Result<ResponseResult> {
        let outcome = self.checks(
            request,
            now,
            received.header,
            received.route,
            received.payload,
        );
        match outcome {
            Err((Check::Signatures, _)) => Err(ErrorCategory::InvalidEvidence),
            Err((check, _)) => Ok(ResponseResult::new(request, now, context, Err(check))),
            Ok((binding, key)) => {
                let key = self.biometric.map(|_| key);
                Ok(ResponseResult::new(
                    request,
                    now,
                    context,
                    Ok((&binding, key)),
                ))
            }
        }
    }

    fn checks(
        &self,
        request: &mut AddressedRequest,
        now: LocalTime,
        header: CapsuleBinding,
        route: &Route,
        payload: &Payload<'_>,
    ) -> core::result::Result<(ResponseBinding<'static>, ApprovalKey), (Check, ErrorCategory)> {
        if payload.message.len() > super::SignedRequest::MAX_LEN
            || payload.evidence.is_some_and(|proof| proof.len() > 4174)
        {
            return Err((Check::Signatures, ErrorCategory::MalformedInput));
        }
        let key = self
            .signing_key(payload)
            .map_err(|error| (Check::Signatures, error))?;
        request
            .check_deadline(now)
            .map_err(|error| (Check::Deadline, error))?;
        let binding = |error| (Check::Binding, error);
        for decision in [Decision::Approve, Decision::Decline] {
            let Ok(signer) = self.pinned(key, decision) else {
                continue;
            };
            let Ok(candidate) = self.binding(signer, request, route, decision, payload.evidence)
            else {
                continue;
            };
            let expected = self.encode(signer, &candidate, payload.evidence);
            if expected.map_err(binding)? == payload.message {
                request
                    .check_response(now, &candidate, header, route)
                    .map_err(|error| match error {
                        ErrorCategory::StaleState => (Check::Deadline, error),
                        other => binding(other),
                    })?;
                return Ok((candidate, key));
            }
        }
        Err(binding(ErrorCategory::InvalidEvidence))
    }

    /// Finds the pinned key that made both signatures.
    fn signing_key(&self, payload: &Payload<'_>) -> Result<ApprovalKey> {
        let verify = |signer: &PinnedSigningBundle| {
            signer
                .key
                .verify(payload.message, payload.classic, payload.quantum)
        };
        match verify(self.signer) {
            Ok(()) => Ok(ApprovalKey::Ordinary),
            Err(_) if self.biometric.is_some_and(|keys| verify(keys).is_ok()) => {
                Ok(ApprovalKey::Biometric)
            }
            Err(error) => Err(error),
        }
    }

    /// The pinned bundle of `key`. The biometric key signs no decline.
    pub(crate) fn pinned(
        &self,
        key: ApprovalKey,
        decision: Decision,
    ) -> Result<&PinnedSigningBundle> {
        let (signer, purpose) = match key {
            ApprovalKey::Ordinary => (Some(self.signer), KeyPurpose::ApprovalSigning),
            ApprovalKey::Biometric => (
                self.biometric.filter(|_| decision == Decision::Approve),
                KeyPurpose::BiometricApprovalSigning,
            ),
        };
        signer
            .filter(|signer| signer.purpose == purpose)
            .ok_or(ErrorCategory::InvalidEvidence)
    }

    fn binding(
        &self,
        signer: &PinnedSigningBundle,
        request: &AddressedRequest,
        route: &Route,
        decision: Decision,
        proof: Option<&[u8]>,
    ) -> Result<ResponseBinding<'static>> {
        if signer.device != route.sender.device {
            return Err(ErrorCategory::InvalidEvidence);
        }
        let original = &request.get().request;
        Ok(ResponseBinding {
            signature_profile: super::SIGNATURE_PROFILE,
            request_id: original.request_id,
            request_hash: request.hash(),
            challenge: original.challenge,
            relationship: original.relationship_id,
            initiator: route.recipient,
            responder: route.sender,
            policy: original.request_policy_hash,
            decision,
            confirmation: confirmation(self.confirmation, request, decision, proof)?,
        })
    }

    fn encode(
        &self,
        signer: &PinnedSigningBundle,
        reply: &ResponseBinding<'_>,
        proof: Option<&[u8]>,
    ) -> Result<Vec<u8>> {
        let hash = proof.map(digest);
        let body = body(reply, self.policy, hash.as_ref())?;
        let mut w = Writer::default();
        w.array(super::FIELDS)?;
        w.text(signer.label)?;
        w.uint(super::PROTOCOL_VERSION)?;
        w.uint(reply.signature_profile)?;
        w.uint(2)?;
        w.uint(match signer.purpose {
            KeyPurpose::BiometricApprovalSigning => super::KEY_USAGE_BIOMETRIC,
            _ => super::KEY_USAGE_APPROVAL,
        })?;
        w.bytes(signer.hash.as_bytes())?;
        w.bytes(reply.responder.device.as_bytes())?;
        w.bytes(self.recipient.as_bytes())?;
        w.bytes(reply.relationship.as_bytes())?;
        w.array(2)?;
        w.uint(self.head.version.get())?;
        w.bytes(self.head.state_hash.as_bytes())?;
        w.array(3)?;
        w.uint(super::PAYLOAD_MESSAGE)?;
        w.bytes(&body)?;
        commitment(&mut w, hash.as_ref())?;
        Ok(w.finish())
    }
}

fn commitment(w: &mut Writer, hash: Option<&[u8; 64]>) -> Result<()> {
    match hash {
        Some(bytes) => w.bytes(bytes),
        None => w.null(),
    }
}

fn body(
    reply: &ResponseBinding<'_>,
    version: PolicyVersion,
    hash: Option<&[u8; 64]>,
) -> Result<Vec<u8>> {
    let mut w = Writer::default();
    w.map(13)?;
    w.uint(1)?;
    w.uint(super::PROTOCOL_VERSION)?;
    w.uint(2)?;
    w.bytes(reply.request_id.as_bytes())?;
    w.uint(3)?;
    w.bytes(reply.challenge.as_bytes())?;
    w.uint(4)?;
    w.bytes(reply.request_hash.as_bytes())?;
    w.uint(5)?;
    w.bytes(reply.initiator.device.as_bytes())?;
    w.uint(6)?;
    w.uint(reply.initiator.epoch.get())?;
    w.uint(7)?;
    w.bytes(reply.responder.device.as_bytes())?;
    w.uint(8)?;
    w.uint(reply.responder.epoch.get())?;
    w.uint(9)?;
    w.bytes(reply.relationship.as_bytes())?;
    w.uint(10)?;
    w.uint(match reply.decision {
        Decision::Approve => 1,
        Decision::Decline => 2,
    })?;
    w.uint(11)?;
    w.bytes(reply.policy.as_bytes())?;
    w.uint(12)?;
    w.uint(version.get())?;
    w.uint(13)?;
    commitment(&mut w, hash)?;
    Ok(w.finish())
}
