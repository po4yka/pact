// SPDX-License-Identifier: MPL-2.0

use crate::{
    api::{ExchangeError::Rejected, Result},
    capsule,
};
use pact_crypto::{signature::P256PublicKey, vault::SystemEntropy};
use pact_protocol::{
    ApprovalRequest, Decision, FreshnessProfile, Intent, PermittedDecisions, PinnedSigningBundle,
    RequiredProfiles, SignedRequest, TrustHead,
    binding::{
        AddressedRequest, ApprovalPolicy, CapsuleBinding, Direction, Endpoint, LocalTime,
        Responder, Route,
    },
    response::ReplyPins,
};
use pact_types::{
    Challenge, KeyBundleHash, MemberReference, PolicyHash, PolicyVersion, RelationshipId,
    RequestId, ResponderSetHash, RoutingReference, UtcTime,
};
use std::time::Duration;

pub(crate) struct Identity {
    pub member: MemberReference,
    pub endpoint: Endpoint,
    pub bundle: KeyBundleHash,
    pub signer_hash: KeyBundleHash,
    pub signer: PinnedSigningBundle,
    pub reference: RoutingReference,
    pub response: RoutingReference,
    pub generation: u64,
    pub management_hash: KeyBundleHash,
    pub head: TrustHead,
    pub confirmation: Option<P256PublicKey>,
}

pub(crate) struct Pair {
    pub local: Identity,
    pub peer: Identity,
    pub relationship: RelationshipId,
    pub policy: PolicyHash,
}

impl Pair {
    pub fn route(&self, direction: Direction, outbound: bool) -> Route {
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

    pub fn request(&self, now: LocalTime) -> Result<SignedRequest> {
        let start = Duration::from_secs(now.utc.since_unix_epoch().as_secs());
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
            intent: Intent::ContactCheck,
            allowed_decisions: PermittedDecisions::new(&[Decision::Approve, Decision::Decline])?,
            issued_at: UtcTime::from_unix_epoch(start),
            expires_at: UtcTime::from_unix_epoch(
                start.checked_add(Duration::from_mins(5)).ok_or(Rejected)?,
            ),
            freshness: FreshnessProfile::Interactive,
            request_policy_version: PolicyVersion::new(1),
            request_policy_hash: self.policy,
            required_profiles: RequiredProfiles::V1,
        };
        Ok(SignedRequest {
            request,
            signing_bundle_hash: self.local.signer_hash,
            sender_trust_head: self.local.head,
        })
    }

    pub fn bind(&self, content: &[u8], outbound: bool, now: LocalTime) -> Result<AddressedRequest> {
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
        let bound = verified.bind(
            route.capsule,
            &route,
            &Responder {
                member: receiver.member,
                endpoint: receiver.endpoint,
                set: ResponderSetHash::from_bytes(*receiver.bundle.as_bytes()),
            },
            ApprovalPolicy {
                version: PolicyVersion::new(1),
                hash: self.policy,
                confirmation_required: receiver.confirmation.is_some(),
            },
            now,
        )?;
        let req = &bound.get().request;
        if bound.get().sender_trust_head != sender.head
            || req.intent != Intent::ContactCheck
            || req.freshness != FreshnessProfile::Interactive
            || !req.allowed_decisions.contains(Decision::Approve)
            || !req.allowed_decisions.contains(Decision::Decline)
        {
            return Err(Rejected);
        }
        Ok(bound)
    }

    pub fn reply_pins(&self, outbound: bool) -> ReplyPins<'_> {
        let (sender, receiver) = if outbound {
            (&self.local, &self.peer)
        } else {
            (&self.peer, &self.local)
        };
        ReplyPins {
            recipient: receiver.member,
            signer: &sender.signer,
            biometric: None,
            head: sender.head,
            policy: PolicyVersion::new(1),
            confirmation: sender.confirmation.as_ref(),
        }
    }
}
