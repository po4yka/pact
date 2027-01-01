// SPDX-License-Identifier: MPL-2.0

//! A revocation of a device ends its biometric approval key (ADR-054, check 2). The record, the biometric bundle and the signed answer are the items of `protocol/vectors/trust-events.txt`.

use pact_trust::{
    DeviceKeyBundle, Domain, Identity, IdentityPolicy, Outcome, SelfRevocation, Signed,
    SigningKeys, TrustState, WaitingRevocations,
};
use pact_types::{ErrorCategory, KeyBundleHash, MemberReference, PolicyVersion};

use super::{now, policy, routes, signed_fields};
use crate::binding::ApprovalPolicy;
use crate::request::tests::{hex, request};
use crate::response::{Payload, Received, ReplyPins};
use crate::signed::tests::object;
use crate::{
    ApprovalRequest, CallChannel, ContactLink, Decision, Intent, KeyDataStatus,
    PinnedSigningBundle, ResultContext, TrustHead,
};

const VECTORS: &str = include_str!("../../../../../../protocol/vectors/trust-events.txt");
const DOMAIN: Domain = Domain::PRODUCTION;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;

fn item(name: &str) -> Vec<u8> {
    let fields = VECTORS
        .lines()
        .find_map(|line| line.strip_prefix(name)?.strip_prefix('|'))
        .unwrap();
    hex(fields.split('|').nth(1).unwrap())
}

fn core(name: &str) -> DeviceKeyBundle {
    DeviceKeyBundle::decode(&item(name)).unwrap()
}

fn hash_of(name: &str) -> KeyBundleHash {
    core(name).hash(DOMAIN).unwrap()
}

fn record() -> Identity {
    Identity::new(
        DOMAIN,
        MemberReference::from_bytes(item("member").try_into().unwrap()),
        IdentityPolicy::decode(DOMAIN, &item("policy")).unwrap(),
        TrustState::decode(DOMAIN, &item("state")).unwrap(),
        vec![core("core A"), core("core B"), core("core C")],
        &mut WaitingRevocations::default(),
    )
    .unwrap()
}

fn biometric_keys() -> SigningKeys {
    SigningKeys::decode_biometric(&item("biometric bundle of B")).unwrap()
}

/// The request of the answer in the vector file.
fn asked() -> ApprovalRequest {
    object().request
}

/// Checks the answer of B with the pins that `record` gives at the time of the check.
fn check(record: &Identity, stored: bool) -> Result<Option<Decision>, ErrorCategory> {
    let keys = stored.then(biometric_keys);
    let (signer, biometric) =
        PinnedSigningBundle::responder(record, hash_of("core B"), keys.as_ref(), &asked())?;
    let (mut incoming, mut permitted, mut reply) = routes();
    let device = core("core B").device;
    incoming.recipient.device = device;
    permitted.endpoint.device = device;
    reply.sender.device = device;
    let policy = ApprovalPolicy {
        confirmation_required: false,
        ..policy()
    };
    let mut request = signed_fields(object())
        .bind(incoming.capsule, &incoming, &permitted, policy, now())
        .unwrap();
    let pins = ReplyPins {
        recipient: MemberReference::from_bytes([3; 32]),
        signer: &signer,
        biometric: biometric.as_ref(),
        head: TrustHead {
            version: record.state().version,
            state_hash: record.state().hash(DOMAIN).unwrap(),
        },
        policy: PolicyVersion::new(1),
        confirmation: None,
    };
    let answer = Signed::decode(&item("approval with the biometric key of B")).unwrap();
    let payload = Payload {
        message: &answer.message,
        classic: &answer.classic,
        quantum: &answer.quantum,
        evidence: None,
    };
    let received = Received {
        header: reply.capsule,
        route: &reply,
        payload: &payload,
    };
    let context = ResultContext {
        contact: ContactLink::VerifiedInPerson,
        key_data: KeyDataStatus::Current,
        expects_biometric_key: true,
    };
    let result = pins.verify_result(&mut request, now(), &received, context)?;
    Ok(result.accepted())
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_revocation_of_the_device_ends_its_biometric_key() {
    assert_eq!(check(&record(), true), Ok(Some(Decision::Approve)));

    let mut marked = record();
    let event = SelfRevocation::decode(DOMAIN, &item("self-revocation")).unwrap();
    assert_eq!(marked.revoke_self(&event), Ok(true));
    assert_eq!(check(&marked, true), Err(INVALID));

    let mut revoked = record();
    let outcome = revoked.accept(
        &item("revocation of B"),
        &mut WaitingRevocations::default(),
        |_| Err(ErrorCategory::InternalFailure),
    );
    assert_eq!(outcome, Ok(Outcome::Applied));
    assert_eq!(check(&revoked, true), Err(INVALID));
}

/// The answer in the vector file names the trust head before the revocation of C, so this test checks its signature with the pin and not the whole result.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_revocation_of_another_device_keeps_the_biometric_key() {
    let mut record = record();
    let outcome = record.accept(
        &item("revocation"),
        &mut WaitingRevocations::default(),
        |_| Err(ErrorCategory::InternalFailure),
    );
    assert_eq!(outcome, Ok(Outcome::Applied));
    let keys = biometric_keys();
    let (_, biometric) =
        PinnedSigningBundle::responder(&record, hash_of("core B"), Some(&keys), &asked()).unwrap();
    let answer = Signed::decode(&item("approval with the biometric key of B")).unwrap();
    let key = biometric.unwrap().key;
    let verified = key.verify(&answer.message, &answer.classic, &answer.quantum);
    assert_eq!(verified, Ok(()));
    let revoked = PinnedSigningBundle::responder(&record, hash_of("core C"), None, &asked());
    assert_eq!(revoked.err(), Some(INVALID));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_contact_without_a_stored_biometric_bundle_rejects_the_answer() {
    assert_eq!(check(&record(), false), Err(INVALID));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_biometric_bundle_that_repeats_an_approval_key_is_refused() {
    let name = "biometric bundle of B with its approval keys";
    let repeated = SigningKeys::decode_biometric(&item(name)).unwrap();
    let refused = Some(ErrorCategory::MalformedInput);
    assert_eq!(
        core("core B").biometric_hash(DOMAIN, &repeated).err(),
        refused
    );
    let pins =
        PinnedSigningBundle::responder(&record(), hash_of("core B"), Some(&repeated), &asked());
    assert_eq!(pins.err(), refused);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_device_that_approves_only_contact_checks_gets_pins_only_for_them() {
    let pins = |intent| {
        PinnedSigningBundle::responder(&record(), hash_of("core C"), None, &request(intent))
    };
    assert!(pins(Intent::ContactCheck).is_ok());
    assert_eq!(
        pins(Intent::CallCheck(CallChannel::Voice)).err(),
        Some(INVALID)
    );
}
