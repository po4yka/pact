// SPDX-License-Identifier: MPL-2.0

//! The pinned identities of a paired contact, and the request and the reply
//! pins of the pair. This is a candidate of ADR-038.

use crate::{
    capsule,
    error::{Result, TrialError::Rejected},
    identity::Card,
    meeting::{DOMAIN, core},
};
use pact_crypto::vault::SystemEntropy;
use pact_protocol::{
    ApprovalRequest, Decision, FreshnessProfile, Intent, PermittedDecisions, PinnedSigningBundle,
    RequiredProfiles, SignedRequest, TrustHead,
    binding::{
        AddressedRequest, ApprovalPolicy, CapsuleBinding, Direction, Endpoint, LocalTime,
        Responder, Route,
    },
    response::ReplyPins,
};
use pact_trust::{RelationshipPolicy, SigningKeys};
use pact_types::{
    Challenge, KeyBundleHash, KeyPurpose, MemberReference, PolicyHash, PolicyVersion,
    RelationshipId, RequestId, ResponderSetHash, RoutingReference, UtcTime,
};
use std::time::Duration;

/// The version of the request policy that a pair pins.
pub(crate) const POLICY_VERSION: PolicyVersion = PolicyVersion::new(1);

/// The pinned data of one device of a pair.
pub(crate) struct Identity {
    pub(crate) member: MemberReference,
    pub(crate) endpoint: Endpoint,
    pub(crate) bundle: KeyBundleHash,
    pub(crate) signer_hash: KeyBundleHash,
    pub(crate) signer: PinnedSigningBundle,
    pub(crate) reference: RoutingReference,
    pub(crate) response: RoutingReference,
    pub(crate) generation: u64,
    pub(crate) head: TrustHead,
}

/// The local device and its peer, after the pairing.
pub(crate) struct Pair {
    pub(crate) local: Identity,
    pub(crate) peer: Identity,
    pub(crate) relationship: RelationshipId,
    pub(crate) policy: PolicyHash,
    /// The permitted requests of a pairing in person. The other contacts have
    /// the limits of their own check.
    pub(crate) permissions: Option<RelationshipPolicy>,
}

impl Pair {
    /// Refuses a type that the trial does not offer, and a request that the
    /// policy of the pair does not permit.
    fn check_permission(&self, intent: &Intent, freshness: FreshnessProfile) -> Result<()> {
        let deferred = freshness == FreshnessProfile::Deferred;
        match (intent, &self.permissions) {
            (Intent::CallCheck(_), _) => Err(Rejected),
            (_, Some(policy)) if !policy.permits(intent.type_value(), deferred) => Err(Rejected),
            _ => Ok(()),
        }
    }

    /// Returns the route of a capsule. An outbound capsule goes from the
    /// local device to the peer.
    pub(crate) fn route(&self, direction: Direction, outbound: bool) -> Route {
        let (sender, receiver) = if outbound {
            (&self.local, &self.peer)
        } else {
            (&self.peer, &self.local)
        };
        Route {
            capsule: CapsuleBinding {
                reference: if direction == Direction::Request {
                    receiver.reference
                } else {
                    receiver.response
                },
                profile: 2,
            },
            direction,
            relationship: self.relationship,
            sender: sender.endpoint,
            recipient: receiver.endpoint,
            bundle: receiver.bundle,
            generation: receiver.generation,
        }
    }

    /// Binds a typed request to the selected pair.
    pub(crate) fn request(
        &self,
        now: LocalTime,
        intent: Intent,
        freshness: FreshnessProfile,
    ) -> Result<SignedRequest> {
        self.check_permission(&intent, freshness)?;
        let start = Duration::from_secs(now.utc.since_unix_epoch().as_secs());
        let duration = match freshness {
            FreshnessProfile::Interactive => Duration::from_mins(5),
            FreshnessProfile::Deferred => crate::deferred::MAX_DELAY,
        };
        let request = ApprovalRequest {
            request_id: RequestId::from_bytes(SystemEntropy::public_bytes()?),
            challenge: Challenge::from_bytes(SystemEntropy::public_bytes()?),
            initiator_device_id: self.local.endpoint.device,
            initiator_device_epoch: self.local.endpoint.epoch,
            intended_responder: self.peer.member,
            permitted_responder_set_hash: ResponderSetHash::from_bytes(
                *self.peer.bundle.as_bytes(),
            ),
            relationship_id: self.relationship,
            intent,
            allowed_decisions: PermittedDecisions::new(&[Decision::Approve, Decision::Decline])?,
            issued_at: UtcTime::from_unix_epoch(start),
            expires_at: UtcTime::from_unix_epoch(start.checked_add(duration).ok_or(Rejected)?),
            freshness,
            request_policy_version: POLICY_VERSION,
            request_policy_hash: self.policy,
            required_profiles: RequiredProfiles::V1,
        };
        Ok(SignedRequest {
            request,
            signing_bundle_hash: self.local.signer_hash,
            sender_trust_head: self.local.head,
        })
    }

    /// Checks the signed content of a request and binds it to this pair.
    pub(crate) fn bind(
        &self,
        content: &[u8],
        outbound: bool,
        now: LocalTime,
    ) -> Result<AddressedRequest> {
        let (sender, receiver) = if outbound {
            (&self.local, &self.peer)
        } else {
            (&self.peer, &self.local)
        };
        let route = self.route(Direction::Request, outbound);
        let payload = capsule::parse(content)?;
        if payload.evidence.is_some() {
            return Err(Rejected);
        }
        let verified = SignedRequest::verify(
            payload.message,
            payload.classic,
            payload.quantum,
            &sender.signer,
        )?;
        let responder = Responder {
            member: receiver.member,
            endpoint: receiver.endpoint,
            set: ResponderSetHash::from_bytes(*receiver.bundle.as_bytes()),
        };
        let policy = ApprovalPolicy {
            version: POLICY_VERSION,
            hash: self.policy,
            confirmation_required: false,
        };
        let bound = verified.bind(route.capsule, &route, &responder, policy, now)?;
        let req = &bound.get().request;
        self.check_permission(&req.intent, req.freshness)?;
        let sender_matches = match &req.intent {
            Intent::ContactCheck
            | Intent::ActionApproval(_)
            | Intent::DeviceAdmission(_)
            | Intent::DeviceRevocation(_)
            | Intent::DetailsConfirmation(_)
            | Intent::PaymentOpinion(_) => true,
            Intent::ClaimConfirmation(claim) => claim.payer == sender.member,
            Intent::CallCheck(_) => return Err(Rejected),
        };
        if bound.get().sender_trust_head != sender.head
            || !sender_matches
            || !req.allowed_decisions.contains(Decision::Approve)
            || !req.allowed_decisions.contains(Decision::Decline)
        {
            return Err(Rejected);
        }
        Ok(bound)
    }

    /// The pinned biometric bundle of one side (ADR-054). `keys` is what the
    /// relationship stores for that side.
    pub(crate) fn biometric_pin(
        &self,
        local: bool,
        card: &Card,
        keys: Option<&SigningKeys>,
    ) -> Result<Option<PinnedSigningBundle>> {
        let Some(keys) = keys else {
            return Ok(None);
        };
        let device = if local { &self.local } else { &self.peer }.endpoint.device;
        Ok(Some(PinnedSigningBundle::trial(
            device,
            core(card)?.biometric_hash(DOMAIN, keys)?,
            KeyPurpose::BiometricApprovalSigning,
            keys.verifying_key()?,
        )))
    }

    /// Returns the pins of a reply. The trial path has no confirmation key.
    pub(crate) fn reply_pins<'a>(
        &'a self,
        outbound: bool,
        biometric: Option<&'a PinnedSigningBundle>,
    ) -> ReplyPins<'a> {
        let (sender, receiver) = if outbound {
            (&self.local, &self.peer)
        } else {
            (&self.peer, &self.local)
        };
        ReplyPins {
            recipient: receiver.member,
            signer: &sender.signer,
            biometric,
            head: sender.head,
            policy: POLICY_VERSION,
            confirmation: None,
        }
    }
}
