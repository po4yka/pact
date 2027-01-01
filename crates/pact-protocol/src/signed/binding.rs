// SPDX-License-Identifier: MPL-2.0

//! Binding checks for addressed messages (ARCHITECTURE §7).
//! Route and permission inputs come from local authenticated state.
//! Capsule and response inputs must come from authenticated bytes.

use pact_trust::{Domain, responder_set_hash};
use pact_types::{
    Challenge, ErrorCategory, KeyBundleHash, MemberReference, PolicyHash, PolicyVersion,
    RelationshipId, RequestHash, RequestId, ResponderSetHash,
};

pub use pact_types::{CapsuleBinding, Direction, Endpoint, Route};

pub use super::freshness::Deadline;
pub use super::freshness::LocalTime;
use super::{SignedRequest, VerifiedRequest};
use crate::Decision;

/// Exact domain bytes of the Android Protected Confirmation v1 proof.
pub const CONFIRMATION_DOMAIN: &[u8] = b"Pact/ProtectedConfirmation/1";

/// The device that gets the request, as its own store knows it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Responder {
    /// Member that owns the device.
    pub member: MemberReference,
    /// Permitted device and epoch.
    pub endpoint: Endpoint,
    /// Hash of the set that contains only this device.
    set: ResponderSetHash,
}

impl Responder {
    /// Computes the responder set hash from the own bundle of the device that gets the request.
    ///
    /// # Errors
    ///
    /// The errors of [`responder_set_hash`].
    pub fn new(
        member: MemberReference,
        endpoint: Endpoint,
        bundle: KeyBundleHash,
    ) -> Result<Self, ErrorCategory> {
        Ok(Self {
            member,
            endpoint,
            set: responder_set_hash(Domain::PRODUCTION, bundle)?,
        })
    }

    /// A responder with a given value, because the trial puts the bundle hash in the field.
    #[cfg(any(test, feature = "trial"))]
    #[must_use]
    pub const fn with_set(
        member: MemberReference,
        endpoint: Endpoint,
        set: ResponderSetHash,
    ) -> Self {
        Self {
            member,
            endpoint,
            set,
        }
    }
}

/// Requirements resolved from the pinned policy and local restrictions.
#[derive(Clone, Copy, Debug)]
pub struct ApprovalPolicy {
    /// Version in the authenticated request.
    pub version: PolicyVersion,
    /// Hash of the pinned request policy.
    pub hash: PolicyHash,
    /// Whether acceptance requires a trusted display proof.
    pub confirmation_required: bool,
}

/// Fields decoded from the signed Android system CBOR `extraData`.
/// Matching these fields does not authenticate the key or the display text.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ConfirmationBinding<'a> {
    /// Domain separator from the proof.
    pub domain: &'a [u8],
    /// SHA-512 of the request signing input.
    pub request_hash: RequestHash,
    /// Challenge from the proof.
    pub challenge: Challenge,
    /// Decision from the proof.
    pub decision: Decision,
}

/// Signed response fields needed to match a pending request.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ResponseBinding<'a> {
    /// Signature profile from the signed response object.
    pub signature_profile: u64,
    /// Identifier of the original request.
    pub request_id: RequestId,
    /// Hash of the original signing input.
    pub request_hash: RequestHash,
    /// Challenge from the original request.
    pub challenge: Challenge,
    /// Original relationship.
    pub relationship: RelationshipId,
    /// Device that sent the request.
    pub initiator: Endpoint,
    /// Device that signed the response.
    pub responder: Endpoint,
    /// Policy hash from the original request.
    pub policy: PolicyHash,
    /// Signed decision.
    pub decision: Decision,
    /// Decoded bindings of the proof committed by the signed response, if present.
    pub confirmation: Option<ConfirmationBinding<'a>>,
}

impl ResponseBinding<'_> {
    /// Matches the signed response to the authenticated route before operation lookup.
    ///
    /// # Errors
    ///
    /// Returns `InvalidEvidence` if the route, endpoints or roles differ.
    pub fn check_route(&self, header: CapsuleBinding, route: &Route) -> Result<(), ErrorCategory> {
        if route.capsule != header
            || route.direction != Direction::Response
            || route.relationship != self.relationship
            || route.sender != self.responder
            || route.recipient != self.initiator
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }
}

/// A signed request bound to one permitted device pair.
/// The binding alone grants no authority to approve or send.
#[derive(Debug)]
pub struct AddressedRequest {
    deadline: Deadline,
    verified: VerifiedRequest,
    policy: ApprovalPolicy,
    initiator: Endpoint,
    responder: Endpoint,
}

impl VerifiedRequest {
    /// Checks the signed references before exposing the request or trust head.
    ///
    /// # Errors
    ///
    /// Returns `InvalidEvidence` for a route, duration or permission mismatch.
    /// An expired request or uncertain local time returns `StaleState`.
    pub fn bind(
        self,
        header: CapsuleBinding,
        route: &Route,
        permitted: &Responder,
        policy: ApprovalPolicy,
        now: LocalTime,
    ) -> Result<AddressedRequest, ErrorCategory> {
        let request = &self.object.request;
        let initiator = Endpoint {
            device: request.initiator_device_id,
            epoch: request.initiator_device_epoch,
        };
        if route.capsule != header
            || header.profile != request.required_profiles.encryption
            || route.direction != Direction::Request
            || route.relationship != request.relationship_id
            || route.sender != initiator
            || route.recipient != permitted.endpoint
            || permitted.member != request.intended_responder
            || permitted.set != request.permitted_responder_set_hash
            || policy.version != request.request_policy_version
            || policy.hash != request.request_policy_hash
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(AddressedRequest {
            deadline: Deadline::start(request, now)?,
            verified: self,
            policy,
            initiator,
            responder: permitted.endpoint,
        })
    }
}

impl AddressedRequest {
    /// Checks the deadline again after a prompt or before a state transition.
    ///
    /// # Errors
    ///
    /// Returns `StaleState` on expiry or uncertain time. Failure is permanent.
    pub fn check_deadline(&mut self, now: LocalTime) -> Result<(), ErrorCategory> {
        self.deadline.check(now)
    }

    /// Carries forward the time spent authorizing a locally issued request.
    ///
    /// # Errors
    ///
    /// Rejects stale clocks or inconsistent deadlines. Failure is permanent.
    pub fn finish_signing(
        &mut self,
        signing: Deadline,
        now: LocalTime,
    ) -> Result<(), ErrorCategory> {
        self.deadline.tighten(signing, now)
    }

    /// Returns the signed content for policy and freshness checks.
    #[must_use]
    pub const fn get(&self) -> &SignedRequest {
        &self.verified.object
    }

    /// Returns SHA-512 of the exact verified request signing input.
    #[must_use]
    pub const fn hash(&self) -> RequestHash {
        self.verified.hash
    }

    /// Returns the policy that Rust pinned for the request. Its version
    /// equals the policy version of the request.
    #[must_use]
    pub const fn policy(&self) -> ApprovalPolicy {
        self.policy
    }

    /// Returns the responder device of the checked route: this device.
    #[must_use]
    pub const fn responder(&self) -> Endpoint {
        self.responder
    }

    /// Checks response bindings before trust updates or duplicate handling.
    ///
    /// # Errors
    ///
    /// Returns `InvalidEvidence` on mismatch or `StaleState` on expiry.
    pub fn check_response(
        &mut self,
        now: LocalTime,
        response: &ResponseBinding<'_>,
        header: CapsuleBinding,
        route: &Route,
    ) -> Result<(), ErrorCategory> {
        self.check_deadline(now)?;
        response.check_route(header, route)?;
        let request = &self.get().request;
        if header.profile != request.required_profiles.encryption
            || response.signature_profile != request.required_profiles.signature
            || response.responder != self.responder
            || response.initiator != self.initiator
            || response.relationship != request.relationship_id
            || response.policy != request.request_policy_hash
            || response.request_id != request.request_id
            || response.challenge != request.challenge
            || response.request_hash != self.hash()
            || !request.allowed_decisions.contains(response.decision)
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        match response.confirmation {
            None if !self.policy.confirmation_required => Ok(()),
            Some(proof)
                if proof.domain == CONFIRMATION_DOMAIN
                    && proof.request_hash == self.hash()
                    && proof.challenge == request.challenge
                    && proof.decision == response.decision =>
            {
                Ok(())
            }
            _ => Err(ErrorCategory::InvalidEvidence),
        }
    }

    /// Checks the committed route against the current outbound route.
    /// Run at each handoff under the same serialization as route cutover.
    /// A closed, withdrawn or receive-only route has no outbound entry.
    ///
    /// # Errors
    ///
    /// Returns `StaleState` for a missing or changed route and
    /// `InvalidEvidence` for a response binding mismatch.
    pub fn check_release(
        &mut self,
        now: LocalTime,
        response: &ResponseBinding<'_>,
        sealed: &Route,
        current: Option<&Route>,
    ) -> Result<(), ErrorCategory> {
        if Some(sealed) != current {
            return Err(ErrorCategory::StaleState);
        }
        self.check_response(now, response, sealed.capsule, sealed)
    }
}
