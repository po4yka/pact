// SPDX-License-Identifier: MPL-2.0

//! The responder set hash on the device that gets the request.

use pact_trust::responder_set_hash;
use pact_types::{KeyPurpose, ResponderSetHash, TrustStateVersion};

use super::*;
use crate::{
    PinnedSigningBundle, SignedRequest, TrustHead, VerifiedRequest,
    admission::tests as vectors,
    binding::{ApprovalPolicy, LocalTime},
    request::tests::{hex, request},
};

const ITEMS: &str = include_str!("../../../../../protocol/vectors/items.txt");

/// The row has the hash and the hashed bytes, which end with the bundle hash.
#[test]
fn the_responder_set_hash_has_the_value_of_the_registry() {
    let mut row = ITEMS
        .lines()
        .find_map(|line| line.strip_prefix("responder set|"))
        .unwrap()
        .split('|');
    let (hash, encoded) = (hex(row.next().unwrap()), hex(row.next().unwrap()));
    let bundle = KeyBundleHash::from_bytes(*encoded.last_chunk().unwrap());
    let computed = responder_set_hash(DOMAIN, bundle).unwrap();
    assert_eq!(computed.as_bytes().as_slice(), hash);
}

/// A contact check that device A signs for this phone.
fn signed_request(set: ResponderSetHash) -> VerifiedRequest {
    let sender = core(A);
    let bundle = sender
        .signing_hash(DOMAIN, KeyPurpose::ApprovalSigning)
        .unwrap();
    let mut body = request(Intent::ContactCheck);
    body.initiator_device_id = sender.device;
    body.initiator_device_epoch = sender.epoch;
    body.intended_responder = own().member;
    body.permitted_responder_set_hash = set;
    body.relationship_id = relationship(A);
    let object = SignedRequest {
        request: body,
        signing_bundle_hash: bundle,
        sender_trust_head: TrustHead {
            version: TrustStateVersion::new(1).unwrap(),
            state_hash: state("state").hash(DOMAIN).unwrap(),
        },
    };
    let signed = vectors::sign(vectors::A + 2, &object.to_be_signed().unwrap());
    let key = sender.approval.verifying_key().unwrap();
    let pin = PinnedSigningBundle::new(sender.device, bundle, KeyPurpose::ApprovalSigning, key);
    SignedRequest::verify(&signed.message, &signed.classic, &signed.quantum, &pin).unwrap()
}

/// The request path of the device that gets the capsule.
fn bind(phone: &Phone, verified: VerifiedRequest) -> Result<()> {
    let responder = responder(&phone.book(), &Intent::ContactCheck)?;
    let body = request(Intent::ContactCheck);
    let reply = reply_route(A);
    let route = Route {
        direction: Direction::Request,
        sender: reply.recipient,
        recipient: responder.endpoint,
        ..reply
    };
    let policy = ApprovalPolicy {
        version: body.request_policy_version,
        hash: body.request_policy_hash,
        confirmation_required: false,
    };
    let now = LocalTime {
        utc: body.issued_at,
        elapsed: pact_types::MonotonicTime::from_origin(core::time::Duration::from_secs(1)),
        boot: Some([1; 32]),
    };
    verified
        .bind(route.capsule, &route, &responder, policy, now)
        .map(|_| ())
}

#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn only_the_set_of_the_own_bundle_passes_the_request_path() {
    let mut phone = Phone::paired();
    let own_bundle = bundle(ANNA).hash(DOMAIN).unwrap();
    let set = responder_set_hash(DOMAIN, own_bundle).unwrap();
    let raw = ResponderSetHash::from_bytes(*own_bundle.as_bytes());
    let other = responder_set_hash(DOMAIN, hash_of(B)).unwrap();
    for (set, expected) in [(set, Ok(())), (raw, Err(INVALID)), (other, Err(INVALID))] {
        assert_eq!(bind(&phone, signed_request(set)), expected);
    }

    bind(&phone, signed_request(set)).unwrap();
    phone.begin(A).unwrap();
    phone.approve(A).unwrap();
    let id = phone.pending(A).id;
    phone.restart();
    let reply = packet(reply_route(A).capsule);
    assert_eq!(*phone.vault.saved_output(id, NOW).unwrap(), reply);
}

/// Device C can approve only a contact check before the permission change.
#[test]
#[cfg_attr(miri, ignore = "Miri cannot run SQLite")]
fn the_own_permission_limits_the_intents() {
    let action = Intent::DeviceRevocation(crate::DeviceTarget {
        device: DeviceId::from_bytes([1; 32]),
        bundle: KeyBundleHash::from_bytes([2; 64]),
    });
    let phone = Phone::empty();
    store_own(&phone.vault, own_vector_identity(C), NOW).unwrap();
    assert!(responder(&phone.book(), &Intent::ContactCheck).is_ok());
    assert_eq!(responder(&phone.book(), &action), Err(INVALID));
    phone.receive(&item("permission change")).unwrap();
    assert!(responder(&phone.book(), &action).is_ok());
    assert_eq!(
        responder(&TrustBook::default(), &Intent::ContactCheck),
        Err(STALE)
    );
}
