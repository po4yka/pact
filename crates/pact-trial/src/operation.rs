// SPDX-License-Identifier: MPL-2.0

//! The request, the review, the
//! decision, and the result. This is a candidate of ADR-038.

use crate::{
    TrialContactLink, TrialFactSubject, TrialReviewTerms,
    capsule::{self, raw_signature},
    error::{
        Result,
        TrialError::{Rejected, Stale, Unavailable},
    },
    exchange::TrialExchange,
    journal::{Pin, reading},
    model::{TrialBiometricKey, TrialDecision, TrialResult, TrialReview},
    native::TrialStep,
    pairing::fingerprint,
    session::{Decided, Operation, Reviewing, Session, operation_id},
    signer::{NativeSigner, local_time},
};
use pact_crypto::vault::SystemEntropy;
use pact_protocol::{
    ContactLink, CriticalText, Decision, FreshnessProfile, KeyDataStatus, LocalReview,
    PinnedSigningBundle, PreparedApproval, ResultContext, SessionBinding, TrustState,
    binding::{Deadline, Direction},
    response::{ApprovalKey, Received},
};
use pact_types::{CancellationGeneration, OperationId, SessionGeneration};
use std::sync::atomic::Ordering;

const fn step(position: u8, total: u8) -> TrialStep {
    TrialStep { position, total }
}

impl Session {
    /// Signs one typed request and keeps it as pending.
    pub(crate) fn request(
        &mut self,
        e: &TrialExchange,
        terms: &TrialReviewTerms,
    ) -> Result<Vec<u8>> {
        self.request_with_profile(e, terms, FreshnessProfile::Interactive)
    }

    pub(crate) fn request_with_profile(
        &mut self,
        e: &TrialExchange,
        terms: &TrialReviewTerms,
        freshness: FreshnessProfile,
    ) -> Result<Vec<u8>> {
        if !self.operation.is_idle() {
            return Err(Stale);
        }
        let start = local_time(e)?;
        let pair = self.pairing.ready()?;
        let intent = terms.intent(pair.local.member, &self.journal)?;
        self.journal.check_remote(
            pair.relationship.as_bytes(),
            intent.type_value(),
            reading(start)?,
        )?;
        self.journal.check_operation(
            pair.local.endpoint.device,
            pair.peer.endpoint.device,
            matches!(terms, TrialReviewTerms::ContactCheck),
        )?;
        let request = pair.request(start, intent, freshness)?;
        let mut deadline = Deadline::start(&request.request, start)?;
        let message = request.trial_to_be_signed()?;
        let total = e.prompts.get();
        let classic = e.callback(|n| n.sign_classic(message.clone(), step(1, total)))?;
        e.check_snapshot(&self.journal.original)?;
        deadline.check(local_time(e)?)?;
        let quantum = e.callback(|n| n.sign_quantum(message.clone(), step(total, total)))?;
        e.check_snapshot(&self.journal.original)?;
        deadline.check(local_time(e)?)?;
        let content = capsule::signed(&message, &raw_signature(&classic)?, &quantum, None)?;
        let mut bound = pair.bind(&content, true, start)?;
        let route = pair.route(Direction::Request, true);
        bound.finish_signing(deadline, local_time(e)?)?;
        let packet = self.pairing.seal(&route, &content)?;
        bound.check_deadline(local_time(e)?)?;
        self.journal
            .track(&self.pairing, &bound, start, &content, Some(&packet))?;
        self.operation = Operation::Pending(Box::new(bound));
        Ok(packet)
    }

    /// Opens a request of the peer and prepares the review.
    pub(crate) fn review(&mut self, e: &TrialExchange, packet: &[u8]) -> Result<TrialReview> {
        if !self.operation.is_idle() {
            return Err(Stale);
        }
        let now = local_time(e)?;
        let mut route = self.pairing.ready()?.route(Direction::Request, false);
        let (content, _) = self.receive(e, &mut route, packet)?;
        let request = self.bind_incoming(e, &content, now)?;
        if e.store.is_none() && request.get().request.freshness == FreshnessProfile::Deferred {
            return Err(Rejected);
        }
        self.journal
            .track(&self.pairing, &request, now, &content, None)?;
        self.prepare(e, request, now)
    }

    pub(crate) fn prepare(
        &mut self,
        e: &TrialExchange,
        mut request: pact_protocol::binding::AddressedRequest,
        now: pact_protocol::binding::LocalTime,
    ) -> Result<TrialReview> {
        let pair = self.pairing.ready()?;
        let id = pair.relationship.as_bytes();
        let intent = request.get().request.intent.type_value();
        self.journal.check_remote(id, intent, reading(now)?)?;
        let remote = self.journal.active(id)?.remote.is_some();
        let check = matches!(
            request.get().request.intent,
            pact_protocol::Intent::ContactCheck
        );
        let route = pair.route(Direction::Request, false);
        self.journal.check_operation(
            pair.local.endpoint.device,
            pair.peer.endpoint.device,
            check,
        )?;
        let device = CriticalText::new(fingerprint(route.sender.device.as_bytes()))?;
        let local = LocalReview {
            requester: device,
            requester_device: self.pairing.peer_name()?.clone(),
            requester_trust: TrustState::Verified,
            requester_member: pair.peer.member,
            key_data: KeyDataStatus::Current,
            authorization_prompts: e.prompts,
            first_approval_committed: self.first_approval,
        };
        let binding = SessionBinding {
            operation_id: OperationId::from_bytes(SystemEntropy::public_bytes()?),
            session_generation: SessionGeneration::new(e.generation.load(Ordering::Acquire)),
            cancellation_generation: CancellationGeneration::new(
                e.cancellation.load(Ordering::Acquire),
            ),
        };
        let approval = PreparedApproval::for_request(&mut request, now, local, binding)?;
        let mut review = TrialReview::try_from(&approval)?;
        review.biometric_key = self.own_biometric_key(e, pair.relationship.as_bytes())?;
        self.describe_requester(&mut review, pair.relationship.as_bytes(), remote);
        self.operation = Operation::Reviewing(Box::new(Reviewing { request, approval }));
        Ok(review)
    }

    /// Whether an approval to this contact signs with the biometric key.
    /// A key that the phone cannot read now must not stop the review: the
    /// person can still decline, or approve with the ordinary key.
    fn own_biometric_key(
        &self,
        e: &TrialExchange,
        relationship: &[u8; 32],
    ) -> Result<TrialBiometricKey> {
        let Some(stored) = &self.journal.active(relationship)?.biometric.own else {
            return Ok(TrialBiometricKey::NotUsed);
        };
        match e.own_biometric() {
            Ok(Some(keys)) if keys == *stored => Ok(TrialBiometricKey::Ready),
            Ok(Some(_)) => Ok(TrialBiometricKey::Replaced),
            Ok(None) => Ok(TrialBiometricKey::Missing),
            Err(Unavailable) => Ok(TrialBiometricKey::Unreadable),
            Err(error) => Err(error),
        }
    }

    fn describe_requester(&self, review: &mut TrialReview, relationship: &[u8; 32], remote: bool) {
        review.history_ref = self
            .journal
            .rows
            .iter()
            .rev()
            .find(|row| {
                row.relationship_id == relationship
                    && row.incoming
                    && row.status == crate::TrialStatus::Reviewing
            })
            .and_then(|row| row.history_ref.clone());
        if remote {
            review.requester_trust = crate::TrialTrustState::Remote;
        } else if self.journal.introductions.was_introduced(relationship) {
            review.requester_trust = crate::TrialTrustState::Introduced;
        }
    }

    /// Signs the decision and commits the reply before it returns the bytes.
    /// An approval uses the biometric key that the contact stored.
    pub(crate) fn decide(
        &mut self,
        e: &TrialExchange,
        id: &[u8],
        decision: TrialDecision,
    ) -> Result<Vec<u8>> {
        self.sign_decision(e, id, decision, false)
    }

    /// Approves with the ordinary key although the contact stored a biometric
    /// key. The contact sees which key signed.
    pub(crate) fn approve_ordinary(&mut self, e: &TrialExchange, id: &[u8]) -> Result<Vec<u8>> {
        self.sign_decision(e, id, TrialDecision::Approve, true)
    }

    fn sign_decision(
        &mut self,
        e: &TrialExchange,
        id: &[u8],
        decision: TrialDecision,
        ordinary: bool,
    ) -> Result<Vec<u8>> {
        let id = operation_id(id)?;
        let decision = Decision::from(decision);
        match &self.operation {
            Operation::Decided(done) => return done.replay(id, decision),
            Operation::Reviewing(_) => {}
            _ => return Err(Stale),
        }
        let pair = self.pairing.ready()?;
        let route = pair.route(Direction::Response, true);
        let (key, biometric) = self.approval_key(e, decision, ordinary)?;
        let pins = pair.reply_pins(true, biometric.as_ref());
        let now = reading(local_time(e)?)?;
        let Operation::Reviewing(reviewing) = &mut self.operation else {
            return Err(Stale);
        };
        let intent = reviewing.request.get().request.intent.type_value();
        self.journal
            .check_remote(pair.relationship.as_bytes(), intent, now)?;
        let Reviewing { request, approval } = &mut **reviewing;
        let previous = previous_route(self.journal.active(pair.relationship.as_bytes())?);
        let retired = previous.is_some();
        let mut signer = NativeSigner::new(
            e,
            pair.local.endpoint.epoch,
            &self.journal.original,
            previous,
        );
        let selected = (id, decision, key);
        let response = approval.sign_response(request, &pins, &route, selected, &mut signer)?;
        let content = capsule::signed(
            &response.message,
            &response.classic,
            &response.quantum,
            response.evidence.as_deref(),
        )?;
        let reply = self.pairing.seal(&route, &content)?;
        request.check_deadline(local_time(e)?)?;
        self.journal.finish(
            pair.relationship.as_bytes(),
            TrialDecision::from(decision).into(),
            Some(&reply),
        )?;
        self.pairing.used_previous = retired;
        self.operation = Operation::Decided(Box::new(Decided::new(id, decision, reply.clone())));
        self.first_approval |= decision == Decision::Approve;
        Ok(reply)
    }

    /// The key of a decision, and for the biometric key its pinned bundle. An
    /// approval uses the biometric key that the contact stored, unless the user
    /// chose the ordinary key. A key that the phone replaced since the pairing
    /// is not the key that the contact stored, so nothing is signed with it.
    fn approval_key(
        &self,
        e: &TrialExchange,
        decision: Decision,
        ordinary: bool,
    ) -> Result<(ApprovalKey, Option<PinnedSigningBundle>)> {
        let pair = self.pairing.ready()?;
        let saved = self.journal.active(pair.relationship.as_bytes())?;
        let Some(stored) = &saved.biometric.own else {
            return Ok((ApprovalKey::Ordinary, None));
        };
        if decision != Decision::Approve || ordinary {
            return Ok((ApprovalKey::Ordinary, None));
        }
        if e.own_biometric()?.as_ref() != Some(stored) {
            return Err(Unavailable);
        }
        let pin = pair.biometric_pin(true, self.pairing.cards()?.0, Some(stored))?;
        Ok((ApprovalKey::Biometric, pin))
    }

    /// The facts of this device for a reply, and the biometric pin of the peer.
    fn reply_context(&self, id: &[u8; 32]) -> Result<(ResultContext, Option<PinnedSigningBundle>)> {
        let contact = self.journal.active(id)?;
        let met = !self.journal.introductions.was_introduced(id) && contact.remote.is_none();
        let keys = contact.biometric.peer.as_ref();
        let facts = ResultContext {
            contact: if met {
                ContactLink::VerifiedInPerson
            } else {
                ContactLink::NotVerified
            },
            key_data: KeyDataStatus::Current,
            expects_biometric_key: keys.is_some() && !contact.biometric.ignored,
        };
        let pair = self.pairing.ready()?;
        let pin = pair.biometric_pin(false, self.pairing.cards()?.1, keys)?;
        Ok((facts, pin))
    }

    /// Opens the reply of the peer and makes the result.
    pub(crate) fn accept(&mut self, e: &TrialExchange, packet: &[u8]) -> Result<TrialResult> {
        match self.operation {
            Operation::Pending(_) => {}
            Operation::Done => return Err(Rejected),
            _ => return Err(Stale),
        }
        let now = local_time(e)?;
        let mut route = self.pairing.ready()?.route(Direction::Response, false);
        let (content, header) = self.receive(e, &mut route, packet)?;
        let payload = capsule::parse(&content)?;
        let received = Received {
            header,
            route: &route,
            payload: &payload,
        };
        let id = route.relationship.as_bytes();
        let introduced = self.journal.introductions.was_introduced(id);
        let (facts, biometric) = self.reply_context(id)?;
        let pins = self.pairing.ready()?.reply_pins(false, biometric.as_ref());
        let Operation::Pending(request) = &mut self.operation else {
            return Err(Stale);
        };
        let result = pins.verify_result(request, now, &received, facts)?;
        let mut outcome = TrialResult::try_from(&result)?;
        if introduced {
            for fact in &mut outcome.facts {
                if let TrialFactSubject::ContactLink { link } = &mut fact.subject {
                    *link = TrialContactLink::Introduced;
                }
            }
        }
        let Some(decision) = result.accepted() else {
            return Ok(outcome);
        };
        request.check_deadline(local_time(e)?)?;
        let status = TrialDecision::from(decision).into();
        self.journal
            .finish(self.pairing.ready()?.relationship.as_bytes(), status, None)?;
        self.operation = Operation::Done;
        Ok(outcome)
    }
}

/// The earlier route of a contact, while its open operation still uses it.
fn previous_route(pin: &Pin) -> Option<&crate::rotation::State> {
    pin.live
        .as_ref()
        .filter(|live| pin.rotation.retired_operation(&live.content))
        .map(|_| &pin.rotation)
}
