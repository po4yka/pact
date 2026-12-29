// SPDX-License-Identifier: MPL-2.0

use core::time::Duration;

use pact_crypto::signature::P256PublicKey;
use pact_types::{
    ErrorCategory, KeyPurpose, MemberReference, MonotonicTime, PolicyVersion, UtcTime,
};

use super::super::{bundle, object, signatures};
use super::response::proof;
use super::{now, policy, routes, signed_fields};
use crate::binding::{AddressedRequest, ApprovalPolicy, LocalTime, Route};
use crate::request::tests::{claim_intent, opinion, phone, request};
use crate::request::{CallChannel, Intent};
use crate::response::{ApprovalKey, Payload, Received, ReplyPins};
use crate::{
    ContactLink, Decision, Fact, FactStatus, FreshnessProfile, IntentKind, KeyDataStatus,
    PinnedSigningBundle, ResponseResult, ResultContext, SignedRequest,
};

const TRUSTED: ResultContext = ResultContext {
    contact: ContactLink::VerifiedInPerson,
    key_data: KeyDataStatus::Current,
    expects_biometric_key: true,
};

struct Exchange {
    object: SignedRequest,
    confirmation: bool,
    send_evidence: bool,
    request: AddressedRequest,
    route: Route,
    signer: PinnedSigningBundle,
    key: P256PublicKey,
    evidence: Option<Vec<u8>>,
    message: Vec<u8>,
    classic: Vec<u8>,
    quantum: Vec<u8>,
}

impl Exchange {
    fn new(object: SignedRequest, decision: Decision) -> Self {
        Self::bound(object, decision, false)
    }

    fn bound(object: SignedRequest, decision: Decision, confirmation: bool) -> Self {
        let (_, _, route) = routes();
        let mut request = bind(object.clone(), confirmation);
        let signer = bundle(
            *route.sender.device.as_bytes(),
            KeyPurpose::ApprovalSigning,
            [7; 64],
        );
        let (key, evidence) = if confirmation {
            let (key, evidence) = proof(&request);
            (key, Some(evidence))
        } else {
            (signer_key(), None)
        };
        let mut pins = pins(&signer, &request);
        pins.confirmation = confirmation.then_some(&key);
        let message = pins
            .prepare(
                &mut request,
                now(),
                &route,
                (decision, ApprovalKey::Ordinary),
                evidence.as_deref(),
            )
            .unwrap();
        let (classic, quantum) = signatures(&message);
        Self {
            object,
            confirmation,
            send_evidence: true,
            request,
            route,
            signer,
            key,
            evidence,
            message,
            classic,
            quantum,
        }
    }

    fn result(
        &mut self,
        at: LocalTime,
        policy: u64,
        context: ResultContext,
    ) -> Result<ResponseResult, ErrorCategory> {
        let payload = Payload {
            message: &self.message,
            classic: &self.classic,
            quantum: &self.quantum,
            evidence: self.evidence.as_deref().filter(|_| self.send_evidence),
        };
        let received = Received {
            header: self.route.capsule,
            route: &self.route,
            payload: &payload,
        };
        let mut pins = pins(&self.signer, &self.request);
        pins.policy = PolicyVersion::new(policy);
        pins.confirmation = self.confirmation.then_some(&self.key);
        let mut twin = bind(self.object.clone(), self.confirmation);
        let verified = pins
            .verify(&mut twin, at, received.header, &self.route, &payload)
            .map(|binding| binding.decision);
        let result = pins.verify_result(&mut self.request, at, &received, context);
        assert_eq!(
            result.as_ref().ok().and_then(ResponseResult::accepted),
            verified.ok()
        );
        result
    }
}

fn bind(object: SignedRequest, confirmation: bool) -> AddressedRequest {
    let (route, permitted, _) = routes();
    let pinned = ApprovalPolicy {
        confirmation_required: confirmation,
        ..policy()
    };
    signed_fields(object)
        .bind(route.capsule, &route, &permitted, pinned, now())
        .unwrap()
}

fn pins<'a>(signer: &'a PinnedSigningBundle, request: &AddressedRequest) -> ReplyPins<'a> {
    ReplyPins {
        recipient: MemberReference::from_bytes([3; 32]),
        signer,
        biometric: None,
        head: request.get().sender_trust_head,
        policy: PolicyVersion::new(1),
        confirmation: None,
    }
}

fn later(seconds: u64) -> LocalTime {
    let start = now();
    let step = Duration::from_secs(seconds);
    LocalTime {
        utc: UtcTime::from_unix_epoch(start.utc.since_unix_epoch().checked_add(step).unwrap()),
        elapsed: MonotonicTime::from_origin(
            start.elapsed.since_origin().checked_add(step).unwrap(),
        ),
        boot: start.boot,
    }
}

fn statuses(result: &ResponseResult) -> Vec<FactStatus> {
    result.facts().iter().map(|fact| fact.status).collect()
}

fn deferred() -> SignedRequest {
    let mut object = object();
    object.request.freshness = FreshnessProfile::Deferred;
    object
}

use FactStatus::{Confirmed, Failed, NeedsAttention, NotChecked};

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn an_accepted_response_confirms_each_fact_in_order() {
    let mut exchange = Exchange::new(object(), Decision::Approve);
    let result = exchange.result(now(), 1, TRUSTED).unwrap();
    let facts: Vec<Fact> = result.facts().iter().map(|fact| fact.fact).collect();
    assert_eq!(
        facts,
        [
            Fact::ContactLink(ContactLink::VerifiedInPerson),
            Fact::ResponseOwner,
            Fact::Meaning {
                intent: IntentKind::ContactCheck,
                decision: Some(Decision::Approve),
            },
            Fact::Freshness {
                profile: FreshnessProfile::Interactive,
                delay: None,
            },
            Fact::KeyData(KeyDataStatus::Current),
        ]
    );
    assert_eq!(statuses(&result), [Confirmed; 5]);
    assert_eq!(result.headline(), None);
    assert_eq!(result.accepted(), Some(Decision::Approve));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_decline_is_a_confirmed_meaning_and_never_an_approval() {
    let claim = SignedRequest {
        request: request(Intent::ClaimConfirmation(claim_intent())),
        ..object()
    };
    let mut exchange = Exchange::new(claim, Decision::Decline);
    let result = exchange.result(now(), 1, TRUSTED).unwrap();
    assert_eq!(
        result.facts()[2].fact,
        Fact::Meaning {
            intent: IntentKind::ClaimConfirmation,
            decision: Some(Decision::Decline),
        }
    );
    assert_eq!(result.accepted(), Some(Decision::Decline));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_meaning_names_each_type_of_adr_0053() {
    for (intent, kind) in [
        (Intent::CallCheck(CallChannel::Voice), IntentKind::CallCheck),
        (
            Intent::PaymentOpinion(opinion()),
            IntentKind::PaymentOpinion,
        ),
        (
            Intent::DetailsConfirmation(phone()),
            IntentKind::DetailsConfirmation,
        ),
    ] {
        let object = SignedRequest {
            request: request(intent),
            ..object()
        };
        let mut exchange = Exchange::new(object, Decision::Approve);
        let result = exchange.result(now(), 1, TRUSTED).unwrap();
        assert_eq!(
            result.facts()[2].fact,
            Fact::Meaning {
                intent: kind,
                decision: Some(Decision::Approve),
            }
        );
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_response_without_two_valid_signatures_gives_no_facts() {
    for half in [0, 1] {
        let mut exchange = Exchange::new(object(), Decision::Approve);
        let signature = if half == 0 {
            &mut exchange.classic
        } else {
            &mut exchange.quantum
        };
        signature[10] ^= 1;
        assert!(exchange.result(now(), 1, TRUSTED).is_err());
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_verified_proof_adds_the_trusted_display_fact() {
    let mut exchange = Exchange::bound(object(), Decision::Approve, true);
    let result = exchange.result(now(), 1, TRUSTED).unwrap();
    assert_eq!(result.facts().len(), 6);
    assert_eq!(
        result.facts()[5],
        crate::ResultFact {
            fact: Fact::TrustedDisplay,
            status: Confirmed,
        }
    );
    assert_eq!(result.headline(), None);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_wrong_binding_fails_the_meaning() {
    let mut exchange = Exchange::new(object(), Decision::Approve);
    let result = exchange.result(now(), 2, TRUSTED).unwrap();
    assert_eq!(
        statuses(&result),
        [Confirmed, Confirmed, Failed, Confirmed, Confirmed]
    );
    assert_eq!(result.headline(), Some(2));
    assert_eq!(result.accepted(), None);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn an_expired_request_fails_the_freshness_and_skips_the_meaning() {
    let mut exchange = Exchange::new(object(), Decision::Approve);
    let result = exchange.result(later(301), 1, TRUSTED).unwrap();
    assert_eq!(
        statuses(&result),
        [Confirmed, Confirmed, NotChecked, Failed, Confirmed]
    );
    assert_eq!(result.headline(), Some(3));
    assert_eq!(result.accepted(), None);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_deferred_response_shows_its_delay_and_needs_attention() {
    let mut exchange = Exchange::new(deferred(), Decision::Approve);
    let result = exchange.result(later(120), 1, TRUSTED).unwrap();
    assert_eq!(
        result.facts()[3],
        crate::ResultFact {
            fact: Fact::Freshness {
                profile: FreshnessProfile::Deferred,
                delay: Some(Duration::from_secs(120)),
            },
            status: NeedsAttention,
        }
    );
    assert_eq!(result.headline(), Some(3));
    assert_eq!(result.accepted(), Some(Decision::Approve));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_failed_check_comes_before_each_fact_that_needs_attention() {
    let context = ResultContext {
        contact: ContactLink::NotVerified,
        key_data: KeyDataStatus::NotCurrent,
        expects_biometric_key: true,
    };
    let mut accepted = Exchange::new(object(), Decision::Approve);
    let result = accepted.result(now(), 1, context).unwrap();
    assert_eq!(
        statuses(&result),
        [
            NeedsAttention,
            Confirmed,
            Confirmed,
            Confirmed,
            NeedsAttention
        ]
    );
    assert_eq!(result.headline(), Some(0));
    let mut rejected = Exchange::new(object(), Decision::Approve);
    assert_eq!(
        rejected.result(now(), 2, context).unwrap().headline(),
        Some(2)
    );
}

fn signer_key() -> P256PublicKey {
    let signer = p256::ecdsa::SigningKey::from_slice(&[0x48; 32]).unwrap();
    P256PublicKey::from_bytes(signer.verifying_key().to_sec1_point(false).as_bytes()).unwrap()
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn an_oversized_response_gives_no_facts() {
    let mut exchange = Exchange::new(object(), Decision::Approve);
    exchange
        .message
        .resize(SignedRequest::MAX_LEN.checked_add(1).unwrap(), 0);
    assert_eq!(
        exchange.result(now(), 1, TRUSTED),
        Err(ErrorCategory::InvalidEvidence)
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_missing_required_proof_fails_the_meaning() {
    let mut exchange = Exchange::bound(object(), Decision::Approve, true);
    exchange.send_evidence = false;
    let result = exchange.result(now(), 1, TRUSTED).unwrap();
    assert_eq!(
        statuses(&result),
        [Confirmed, Confirmed, Failed, Confirmed, Confirmed]
    );
    assert_eq!(result.accepted(), None);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_late_deferred_response_keeps_its_delay_and_fails() {
    let mut exchange = Exchange::new(deferred(), Decision::Approve);
    let result = exchange.result(later(301), 1, TRUSTED).unwrap();
    assert_eq!(
        result.facts()[3],
        crate::ResultFact {
            fact: Fact::Freshness {
                profile: FreshnessProfile::Deferred,
                delay: Some(Duration::from_secs(301)),
            },
            status: Failed,
        }
    );
    assert_eq!(result.headline(), Some(3));
}
