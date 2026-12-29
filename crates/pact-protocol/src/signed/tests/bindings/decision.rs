// SPDX-License-Identifier: MPL-2.0

use core::time::Duration;

use p256::ecdsa::{Signature, SigningKey, signature::Signer};
use pact_codec::Writer;
use pact_crypto::signature::P256PublicKey;
use pact_crypto::vault::digest;
use pact_types::{
    CancellationGeneration, DeviceEpoch, ErrorCategory, KeyPurpose, MemberReference, MonotonicTime,
    OperationId, OperationToken, PayloadHash, PolicyVersion, SessionGeneration, UtcTime,
};

use super::super::{biometric_bundle, biometric_signatures, bundle, object, signatures};
use super::{now, policy, routes, signed_fields};
use crate::binding::{AddressedRequest, ApprovalPolicy, LocalTime};
use crate::decision::{AuthorizationStep, ResponseSigner, SessionState, SignatureKey};
use crate::request::tests::claim_intent;
use crate::response::{ApprovalKey, Payload, ReplyPins};
use crate::text::CriticalText;
use crate::{
    AuthorizationPrompts, Decision, KeyDataStatus, LocalReview, PinnedSigningBundle,
    PreparedApproval, SessionBinding, TrustState,
};

const OPERATION: [u8; 32] = [0x5a; 32];

#[derive(Clone, Copy, PartialEq, Eq)]
enum Fault {
    None,
    LockAfterClassic,
    CancelAfterClassic,
    DeadlineAfterClassic,
    EpochAfterClassic,
    PolicyAfterClassic,
    LockAfterQuantum,
    LockAfterConfirm,
    CancelAfterConfirmationSignature,
    BadSystemBytes,
    BadQuantum,
    CancelPrompt,
    NoBiometry,
    OtherBundle,
}

struct Native {
    now: LocalTime,
    session: SessionState,
    fault: Fault,
    system: Vec<u8>,
    calls: Vec<(ApprovalKey, SignatureKey, OperationToken, AuthorizationStep)>,
    confirmations: Vec<String>,
}

impl Native {
    fn new(fault: Fault, token: &OperationToken) -> Self {
        Self {
            now: now(),
            session: SessionState {
                session_generation: token.session_generation,
                device_epoch: token.device_epoch,
                policy_version: token.policy_version,
                cancellation_generation: token.cancellation_generation,
            },
            fault,
            system: Vec::new(),
            calls: Vec::new(),
            confirmations: Vec::new(),
        }
    }
}

fn confirmation_key() -> SigningKey {
    SigningKey::from_slice(&[0x47; 32]).unwrap()
}

impl ResponseSigner for Native {
    fn now(&mut self) -> Result<LocalTime, ErrorCategory> {
        Ok(self.now)
    }

    fn session(&mut self) -> Result<SessionState, ErrorCategory> {
        Ok(self.session)
    }

    fn confirm(&mut self, text: &str, extra: &[u8]) -> Result<Vec<u8>, ErrorCategory> {
        self.confirmations.push(text.to_owned());
        match self.fault {
            Fault::CancelPrompt => return Err(ErrorCategory::Cancelled),
            Fault::LockAfterConfirm => self.session.session_generation = SessionGeneration::new(8),
            _ => {}
        }
        let shown = if self.fault == Fault::BadSystemBytes {
            "Other text"
        } else {
            text
        };
        let mut w = Writer::default();
        w.map(2).unwrap();
        w.text("prompt").unwrap();
        w.text(shown).unwrap();
        w.text("extra").unwrap();
        w.bytes(extra).unwrap();
        self.system = w.finish();
        Ok(self.system.clone())
    }

    fn sign_confirmation(&mut self) -> Result<Vec<u8>, ErrorCategory> {
        if self.fault == Fault::CancelAfterConfirmationSignature {
            self.session.cancellation_generation = CancellationGeneration::new(1);
        }
        let signature: Signature = confirmation_key().sign(&self.system);
        Ok(signature.to_der().as_bytes().to_vec())
    }

    fn sign(
        &mut self,
        bundle: ApprovalKey,
        key: SignatureKey,
        token: &OperationToken,
        message: &[u8],
        step: AuthorizationStep,
    ) -> Result<Vec<u8>, ErrorCategory> {
        self.calls.push((bundle, key, *token, step));
        if self.fault == Fault::NoBiometry {
            return Err(ErrorCategory::Cancelled);
        }
        let signed = match (self.fault, bundle) {
            (Fault::OtherBundle, ApprovalKey::Biometric) => ApprovalKey::Ordinary,
            _ => bundle,
        };
        let (classic, mut quantum) = match signed {
            ApprovalKey::Ordinary => signatures(message),
            ApprovalKey::Biometric => biometric_signatures(message),
        };
        match key {
            SignatureKey::Classic => {
                match self.fault {
                    Fault::LockAfterClassic => {
                        self.session.session_generation = SessionGeneration::new(8);
                    }
                    Fault::CancelAfterClassic => {
                        self.session.cancellation_generation = CancellationGeneration::new(1);
                    }
                    Fault::DeadlineAfterClassic => self.now = later(301),
                    Fault::EpochAfterClassic => {
                        self.session.device_epoch =
                            DeviceEpoch::new(self.session.device_epoch.get().wrapping_add(1));
                    }
                    Fault::PolicyAfterClassic => {
                        self.session.policy_version = PolicyVersion::new(4);
                    }
                    _ => {}
                }
                Ok(classic)
            }
            SignatureKey::Quantum => {
                match self.fault {
                    Fault::BadQuantum => quantum[5] ^= 1,
                    Fault::LockAfterQuantum => {
                        self.session.session_generation = SessionGeneration::new(8);
                    }
                    _ => {}
                }
                Ok(quantum)
            }
        }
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

struct Case {
    request: AddressedRequest,
    prepared: PreparedApproval,
    signer: PinnedSigningBundle,
    biometric: PinnedSigningBundle,
    confirmation: Option<P256PublicKey>,
}

impl Case {
    fn new(confirmation: bool) -> Self {
        Self::with(confirmation, confirmation, 2)
    }

    fn with(required: bool, enrolled: bool, prompts: u8) -> Self {
        let (route, permitted, reply) = routes();
        let pinned = ApprovalPolicy {
            confirmation_required: required,
            ..policy()
        };
        let mut request = signed_fields(object())
            .bind(route.capsule, &route, &permitted, pinned, now())
            .unwrap();
        let local = LocalReview {
            requester: CriticalText::new("Boris".to_owned()).unwrap(),
            requester_device: CriticalText::new("Boris phone".to_owned()).unwrap(),
            requester_trust: TrustState::Verified,
            requester_member: claim_intent().payer,
            key_data: KeyDataStatus::Current,
            authorization_prompts: AuthorizationPrompts::new(prompts).unwrap(),
            first_approval_committed: true,
        };
        let session = SessionBinding {
            operation_id: OperationId::from_bytes(OPERATION),
            session_generation: SessionGeneration::new(7),
            cancellation_generation: CancellationGeneration::new(0),
        };
        let prepared = PreparedApproval::for_request(&mut request, now(), local, session).unwrap();
        let key = confirmation_key();
        Self {
            request,
            prepared,
            signer: bundle(
                *reply.sender.device.as_bytes(),
                KeyPurpose::ApprovalSigning,
                [7; 64],
            ),
            biometric: biometric_bundle(*reply.sender.device.as_bytes()),
            confirmation: enrolled.then(|| {
                P256PublicKey::from_bytes(key.verifying_key().to_sec1_point(false).as_bytes())
                    .unwrap()
            }),
        }
    }

    fn native(&self, fault: Fault) -> Native {
        Native::new(fault, self.prepared.token())
    }

    fn sign(
        &mut self,
        selection: (OperationId, Decision, ApprovalKey),
        native: &mut Native,
    ) -> Result<crate::decision::SignedResponse, ErrorCategory> {
        let (_, _, reply) = routes();
        let pins = ReplyPins {
            recipient: MemberReference::from_bytes([3; 32]),
            signer: &self.signer,
            biometric: Some(&self.biometric),
            head: self.request.get().sender_trust_head,
            policy: PolicyVersion::new(1),
            confirmation: self.confirmation.as_ref(),
        };
        self.prepared
            .sign_response(&mut self.request, &pins, &reply, selection, native)
    }
}

fn approve() -> (OperationId, Decision, ApprovalKey) {
    (
        OperationId::from_bytes(OPERATION),
        Decision::Approve,
        ApprovalKey::Ordinary,
    )
}

const fn step(position: u8, total: u8) -> AuthorizationStep {
    AuthorizationStep { position, total }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn signs_the_response_with_both_keys_and_verifies_it() {
    let mut case = Case::new(false);
    let mut native = case.native(Fault::None);
    let response = case.sign(approve(), &mut native).unwrap();
    assert_eq!(response.decision, Decision::Approve);
    assert_eq!(response.evidence, None);
    let keys: Vec<_> = native.calls.iter().map(|call| (call.1, call.3)).collect();
    assert_eq!(
        keys,
        [
            (SignatureKey::Classic, step(1, 2)),
            (SignatureKey::Quantum, step(2, 2)),
        ]
    );
    for (_, _, token, _) in &native.calls {
        assert_eq!(
            token.immutable_payload_hash,
            PayloadHash::from_bytes(digest(&response.message))
        );
        assert_eq!(token.operation_id, OperationId::from_bytes(OPERATION));
        assert_ne!(token, case.prepared.token());
    }
    let (_, _, reply) = routes();
    let pins = ReplyPins {
        recipient: MemberReference::from_bytes([3; 32]),
        signer: &case.signer,
        biometric: None,
        head: case.request.get().sender_trust_head,
        policy: PolicyVersion::new(1),
        confirmation: None,
    };
    let payload = Payload {
        message: &response.message,
        classic: &response.classic,
        quantum: &response.quantum,
        evidence: None,
    };
    let binding = pins
        .verify(&mut case.request, now(), reply.capsule, &reply, &payload)
        .unwrap();
    assert_eq!(binding.decision, Decision::Approve);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_decline_is_signed_as_a_decline() {
    let mut case = Case::new(false);
    let mut native = case.native(Fault::None);
    let selection = (
        OperationId::from_bytes(OPERATION),
        Decision::Decline,
        ApprovalKey::Ordinary,
    );
    let response = case.sign(selection, &mut native).unwrap();
    assert_eq!(response.decision, Decision::Decline);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn asks_for_protected_confirmation_before_the_signatures() {
    let mut case = Case::new(true);
    let mut native = case.native(Fault::None);
    let response = case.sign(approve(), &mut native).unwrap();
    assert!(response.evidence.is_some());
    assert_eq!(native.confirmations.len(), 1);
    let steps: Vec<_> = native.calls.iter().map(|call| call.3).collect();
    assert_eq!(steps, [step(1, 2), step(2, 2)]);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn one_prompt_gives_the_step_1_of_1_to_both_signatures() {
    let mut case = Case::with(false, false, 1);
    let mut native = case.native(Fault::None);
    case.sign(approve(), &mut native).unwrap();
    let steps: Vec<_> = native.calls.iter().map(|call| call.3).collect();
    assert_eq!(steps, [step(1, 1), step(1, 1)]);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_decline_with_protected_confirmation_is_signed_as_a_decline() {
    let mut case = Case::new(true);
    let mut native = case.native(Fault::None);
    let selection = (
        OperationId::from_bytes(OPERATION),
        Decision::Decline,
        ApprovalKey::Ordinary,
    );
    let response = case.sign(selection, &mut native).unwrap();
    assert_eq!(response.decision, Decision::Decline);
    assert!(response.evidence.is_some());
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn an_enrolled_key_gives_a_proof_also_when_the_policy_does_not_require_it() {
    let mut case = Case::with(false, true, 2);
    let mut native = case.native(Fault::None);
    let response = case.sign(approve(), &mut native).unwrap();
    assert!(response.evidence.is_some());
    assert_eq!(native.confirmations.len(), 1);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_required_confirmation_without_a_key_stops_before_any_prompt() {
    let mut case = Case::with(true, false, 2);
    let mut native = case.native(Fault::None);
    assert_eq!(
        case.sign(approve(), &mut native),
        Err(ErrorCategory::UnsupportedCapability)
    );
    assert_eq!(native.confirmations.len(), 0);
    assert_eq!(native.calls.len(), 0);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn stops_after_a_change_during_the_confirmation() {
    for fault in [
        Fault::LockAfterConfirm,
        Fault::CancelAfterConfirmationSignature,
    ] {
        let mut case = Case::new(true);
        let mut native = case.native(fault);
        assert_eq!(
            case.sign(approve(), &mut native),
            Err(ErrorCategory::StaleState)
        );
        assert_eq!(native.calls.len(), 0);
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn rejects_system_bytes_of_a_different_text() {
    let mut case = Case::new(true);
    let mut native = case.native(Fault::BadSystemBytes);
    assert_eq!(
        case.sign(approve(), &mut native),
        Err(ErrorCategory::InvalidEvidence)
    );
    assert_eq!(native.calls.len(), 0);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn stops_after_a_lock_after_the_last_signature() {
    let mut case = Case::new(false);
    let mut native = case.native(Fault::LockAfterQuantum);
    assert_eq!(
        case.sign(approve(), &mut native),
        Err(ErrorCategory::StaleState)
    );
    assert_eq!(native.calls.len(), 2);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_cancelled_confirmation_signs_nothing() {
    let mut case = Case::new(true);
    let mut native = case.native(Fault::CancelPrompt);
    assert_eq!(
        case.sign(approve(), &mut native),
        Err(ErrorCategory::Cancelled)
    );
    assert_eq!(native.calls.len(), 0);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn rejects_a_different_operation_before_any_prompt() {
    let mut case = Case::new(false);
    let mut native = case.native(Fault::None);
    let other = (
        OperationId::from_bytes([0x5b; 32]),
        Decision::Approve,
        ApprovalKey::Ordinary,
    );
    assert_eq!(
        case.sign(other, &mut native),
        Err(ErrorCategory::StaleState)
    );
    assert_eq!(native.calls.len(), 0);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn rejects_a_model_of_a_different_request() {
    let mut case = Case::new(false);
    let mut other = Case::new(false);
    let mut changed = object();
    changed.request.request_id = pact_types::RequestId::from_bytes([0x12; 32]);
    let (route, permitted, _) = routes();
    other.request = signed_fields(changed)
        .bind(route.capsule, &route, &permitted, policy(), now())
        .unwrap();
    case.request = other.request;
    let mut native = case.native(Fault::None);
    assert_eq!(
        case.sign(approve(), &mut native),
        Err(ErrorCategory::StaleState)
    );
    assert_eq!(native.calls.len(), 0);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn stops_after_a_lock_a_cancel_or_the_deadline_between_the_prompts() {
    for fault in [
        Fault::LockAfterClassic,
        Fault::CancelAfterClassic,
        Fault::DeadlineAfterClassic,
        Fault::EpochAfterClassic,
        Fault::PolicyAfterClassic,
    ] {
        let mut case = Case::new(false);
        let mut native = case.native(fault);
        assert_eq!(
            case.sign(approve(), &mut native),
            Err(ErrorCategory::StaleState)
        );
        assert_eq!(native.calls.len(), 1);
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn rejects_a_signature_that_does_not_verify() {
    let mut case = Case::new(false);
    let mut native = case.native(Fault::BadQuantum);
    assert_eq!(
        case.sign(approve(), &mut native),
        Err(ErrorCategory::InvalidEvidence)
    );
    assert_eq!(native.calls.len(), 2);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_selected_biometric_key_makes_both_signatures() {
    let mut case = Case::new(false);
    let mut native = case.native(Fault::None);
    let selected = (approve().0, Decision::Approve, ApprovalKey::Biometric);
    case.sign(selected, &mut native).unwrap();
    let keys: Vec<_> = native.calls.iter().map(|call| (call.0, call.1)).collect();
    assert_eq!(
        keys,
        [
            (ApprovalKey::Biometric, SignatureKey::Classic),
            (ApprovalKey::Biometric, SignatureKey::Quantum),
        ]
    );
}

#[test]
fn a_decline_with_the_biometric_key_stops_before_a_native_signature() {
    for confirmation in [false, true] {
        let mut case = Case::new(confirmation);
        let mut native = case.native(Fault::None);
        let selected = (approve().0, Decision::Decline, ApprovalKey::Biometric);
        assert_eq!(
            case.sign(selected, &mut native).err(),
            Some(ErrorCategory::InvalidEvidence)
        );
        assert_eq!(native.confirmations, Vec::<String>::new());
        assert_eq!(native.calls.len(), 0);
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_failed_biometric_key_does_not_become_the_ordinary_key() {
    for (fault, error, calls) in [
        (Fault::NoBiometry, ErrorCategory::Cancelled, 1),
        (Fault::OtherBundle, ErrorCategory::InvalidEvidence, 2),
    ] {
        let mut case = Case::new(false);
        let mut native = case.native(fault);
        let selected = (approve().0, Decision::Approve, ApprovalKey::Biometric);
        assert_eq!(case.sign(selected, &mut native).err(), Some(error));
        assert_eq!(native.calls.len(), calls);
        assert!(native.calls.iter().all(|c| c.0 == ApprovalKey::Biometric));
    }
}
