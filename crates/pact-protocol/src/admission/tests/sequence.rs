// SPDX-License-Identifier: MPL-2.0

//! The admission from the first code to the record of each device.

use pact_trust::{Pin, TrustBook};

use super::*;

fn grant_of(admission: &Admission) -> Grant {
    Grant {
        id: selection().id,
        hash: admission.hash(),
        route: RoutingReference::from_bytes([0x83; 32]),
    }
}

/// The code, the first state and the core of the new device.
fn new_device() -> (Request, TrustState, DeviceKeyBundle) {
    let request = Request::decode(&item("admission request")).unwrap();
    (request, first_state(), core("core of the new device"))
}

fn challenge() -> SecretBytes {
    SecretBytes::from_vec(item("admission challenge")).unwrap()
}

/// The messages of types 14 and 12.
fn answers() -> [Signed; 2] {
    let [_, _, possession, acknowledgment] = evidence_items();
    [possession, acknowledgment].map(|bytes| Signed::decode(&bytes).unwrap())
}

fn verified(admission: &Admission) -> Evidence {
    let [possession, acknowledgment] = answers();
    admission
        .evidence(
            &payload(&possession),
            &payload(&acknowledgment),
            challenge(),
        )
        .unwrap()
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_admitting_device_reproduces_each_message() {
    let own = identity();
    let admission = start(&own, "core A").unwrap();
    assert_eq!(
        admission.transcript().encode(DOMAIN).unwrap(),
        item("admission transcript")
    );
    assert_eq!(
        grant_of(&admission).encode().unwrap(),
        item("admission grant")
    );
    let confirmation = Signed::decode(&item("admission confirmation")).unwrap();
    assert_eq!(
        admission.confirmation(&challenge()).unwrap().as_slice(),
        confirmation.message
    );
    let evidence = verified(&admission);
    assert_eq!(evidence.bytes(), evidence_of(&evidence_items()));
    let envelope = Envelope::decode(&item("admission")).unwrap();
    assert_eq!(
        admission.event(&own, [0x75; 32], &evidence).unwrap(),
        envelope.event
    );
    let (request, ..) = new_device();
    let other = Selection {
        id: [0x82; 32],
        ..selection()
    };
    let new = item("core of the new device");
    let second = Admission::start(&own, hash_of("core A"), &request, &new, other, &[]).unwrap();
    assert_eq!(
        second.event(&own, [0x75; 32], &evidence).err(),
        Some(ErrorCategory::InvalidEvidence)
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_new_device_reproduces_its_messages_and_joins() {
    let own = identity();
    let admission = start(&own, "core A").unwrap();
    let (request, first, new_core) = new_device();
    let newcomer = Newcomer {
        state: &first,
        has_contact: false,
        request: &request,
        core: &new_core,
    };
    let package = admission.package(&own).unwrap();
    let joining = Joining::receive(DOMAIN, &newcomer, &grant_of(&admission), &package).unwrap();

    let confirmation = Signed::decode(&item("admission confirmation")).unwrap();
    let received = joining
        .admission()
        .verify_confirmation(&payload(&confirmation))
        .unwrap();
    assert!(received.matches(&item("admission challenge")));
    let [possession, acknowledgment] = answers();
    let new_side = joining.admission();
    assert_eq!(
        new_side.possession().unwrap().as_slice(),
        possession.message
    );
    assert_eq!(
        new_side.acknowledgment(&received).unwrap().as_slice(),
        acknowledgment.message
    );

    let mut contact = identity();
    assert_eq!(
        apply(&mut contact, &item("admission")),
        Ok(Outcome::Applied)
    );
    let (entry, stored) = contact.trusted(hash_of("core of the new device")).unwrap();
    assert!(!entry.management);
    assert_eq!(stored, &new_core);
    let mut waiting = WaitingRevocations::default();
    let joined = joining
        .join(&newcomer, &mut waiting, &item("admission"))
        .unwrap();
    assert_eq!(joined.state(), contact.state());
    assert_eq!(joined.member(), member());
}

/// Device C has no management permission. The case with another core names another hash, so no other rule refuses the core.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_admitting_device_refuses_a_wrong_start() {
    let invalid = Some(ErrorCategory::InvalidEvidence);
    assert_eq!(start(&identity(), "core C").err(), invalid);

    let mut marked = identity();
    marked
        .revoke_self(&self_revocation("self-revocation"))
        .unwrap();
    assert_eq!(
        start(&marked, "core A").err(),
        Some(ErrorCategory::StaleState)
    );

    let (request, ..) = new_device();
    let refused = |request: &Request, core: &str, selection: Selection, known: &[KnownDevice]| {
        Admission::start(
            &identity(),
            hash_of("core A"),
            request,
            &item(core),
            selection,
            known,
        )
        .err()
    };
    let new = "core of the new device";
    let other_hash = Request {
        bundle: hash_of("core B"),
        ..request.clone()
    };
    assert_eq!(refused(&other_hash, new, selection(), &[]), invalid);
    let none = Selection {
        approval: ApprovalPermission::None,
        ..selection()
    };
    assert_eq!(
        refused(&request, new, none, &[]),
        Some(ErrorCategory::MalformedInput)
    );
    assert_eq!(
        refused(&request, new, selection(), &[another_person()]),
        invalid
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_new_device_refuses_what_does_not_agree() {
    let own = identity();
    let admission = start(&own, "core A").unwrap();
    let grant = grant_of(&admission);
    let package = admission.package(&own).unwrap();
    let (request, first, new_core) = new_device();
    let newcomer = Newcomer {
        state: &first,
        has_contact: false,
        request: &request,
        core: &new_core,
    };
    let receive = |own: &Newcomer<'_>, grant: &Grant, package: &Package| {
        Joining::receive(DOMAIN, own, grant, package).err()
    };
    let stale = Some(ErrorCategory::StaleState);
    let invalid = Some(ErrorCategory::InvalidEvidence);
    assert_eq!(receive(&newcomer, &grant, &package), None);
    let with_contact = Newcomer {
        has_contact: true,
        ..newcomer
    };
    assert_eq!(receive(&with_contact, &grant, &package), stale);
    let two_devices = state("state");
    let with_device = Newcomer {
        state: &two_devices,
        ..newcomer
    };
    assert_eq!(receive(&with_device, &grant, &package), stale);
    let other_code = Grant {
        hash: [0; 64],
        ..grant
    };
    assert_eq!(receive(&newcomer, &other_code, &package), invalid);
    let same_route = Grant {
        route: request.route,
        ..grant
    };
    assert_eq!(receive(&newcomer, &same_route, &package), invalid);
    let mut missing = package.clone();
    missing.bundles.pop();
    assert_eq!(receive(&newcomer, &grant, &missing), invalid);
    let mut twice = package.clone();
    twice.bundles[1] = twice.bundles[0].clone();
    assert_eq!(receive(&newcomer, &grant, &twice), invalid);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_failed_join_keeps_the_waiting_self_revocations() {
    let own = identity();
    let admission = start(&own, "core A").unwrap();
    let (request, first, new_core) = new_device();
    let newcomer = Newcomer {
        state: &first,
        has_contact: false,
        request: &request,
        core: &new_core,
    };
    let package = admission.package(&own).unwrap();
    let joining = Joining::receive(DOMAIN, &newcomer, &grant_of(&admission), &package).unwrap();
    let mut waiting = WaitingRevocations::default();
    assert!(waiting.keep(self_revocation("self-revocation")));
    let envelope = item("admission");
    let with_contact = Newcomer {
        has_contact: true,
        ..newcomer
    };
    assert_eq!(
        joining.join(&with_contact, &mut waiting, &envelope).err(),
        Some(ErrorCategory::StaleState)
    );
    assert_eq!(
        joining
            .join(&newcomer, &mut waiting, &item("revocation"))
            .err(),
        Some(ErrorCategory::InvalidEvidence)
    );
    assert_eq!(waiting.entries().len(), 1);
    let joined = joining.join(&newcomer, &mut waiting, &envelope).unwrap();
    assert_eq!(joined.trusted(hash_of("core B")), None);
    assert_eq!(waiting.entries().len(), 0);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_mark_after_the_start_stops_the_admission() {
    let mut own = identity();
    let admission = start(&own, "core A").unwrap();
    let evidence = verified(&admission);
    own.revoke_self(&self_revocation("self-revocation"))
        .unwrap();
    let stale = Some(ErrorCategory::StaleState);
    assert_eq!(admission.package(&own).err(), stale);
    assert_eq!(admission.event(&own, [0x75; 32], &evidence).err(), stale);
}

/// The store could not keep an event that takes trust away from this device. The state hash is the same.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn an_event_without_space_stops_the_admission() {
    let pin = Pin {
        own: Some(core("core A").device),
        member: member(),
        policy: policy(),
        state: state("state"),
        cores: ["core A", "core B", "core C"].map(core).to_vec(),
    };
    let record = TrustBook::default().pin(pin).unwrap().unwrap();
    let mut behind = Writer::default();
    behind.array(2).unwrap();
    behind.uint(5).unwrap();
    behind.bytes(member().as_bytes()).unwrap();
    let book = TrustBook::replay([record.as_slice(), &behind.finish()]).unwrap();
    let (own, _) = book.own().unwrap();
    assert!(own.is_behind());

    let admission = start(&identity(), "core A").unwrap();
    let evidence = verified(&admission);
    let stale = Some(ErrorCategory::StaleState);
    assert_eq!(start(own, "core A").err(), stale);
    assert_eq!(admission.package(own).err(), stale);
    assert_eq!(admission.event(own, [0x75; 32], &evidence).err(), stale);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_admitting_device_uses_only_its_own_challenge() {
    let admission = start(&identity(), "core A").unwrap();
    let [possession, acknowledgment] = answers();
    let other = SecretBytes::from_vec(vec![1; 32]).unwrap();
    assert_eq!(
        admission.evidence(&payload(&possession), &payload(&acknowledgment), other),
        Err(ErrorCategory::InvalidEvidence)
    );
}

/// A contact gets the vector admission with one changed evidence item. The endorsement of the event is valid.
fn with_item(index: usize, part: Vec<u8>) -> Result<Outcome, ErrorCategory> {
    let mut items = evidence_items();
    items[index] = part;
    apply(&mut identity(), &endorsed(evidence_of(&items)))
}

/// The new device signs again over a changed transcript, so only the changed rule can refuse it.
fn signed_over(change: fn(&mut Transcript)) -> Result<Outcome, ErrorCategory> {
    let [new_core, transcript, ..] = evidence_items();
    let mut changed = Transcript::decode(DOMAIN, &transcript).unwrap();
    change(&mut changed);
    let admission = Admission::new(
        DOMAIN,
        changed,
        state("state").version,
        core("core A"),
        core("core of the new device"),
    )
    .unwrap();
    let possession = sign(NEW + 2, &admission.possession().unwrap());
    let acknowledgment = sign(NEW, &admission.acknowledgment(&challenge()).unwrap());
    let items = [
        new_core,
        admission.bytes().to_vec(),
        possession.encode().unwrap(),
        acknowledgment.encode().unwrap(),
    ];
    apply(&mut identity(), &endorsed(evidence_of(&items)))
}

/// Device A endorsed, so device B cannot be the admitting device.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_contact_refuses_a_wrong_transcript() {
    let invalid = Err(ErrorCategory::InvalidEvidence);
    assert_eq!(signed_over(|_| ()), Ok(Outcome::Applied));
    assert_eq!(
        signed_over(|t| t.member = MemberReference::from_bytes([1; 32])),
        invalid
    );
    assert_eq!(signed_over(|t| t.management = true), invalid);
    assert_eq!(signed_over(|t| t.admitting = hash_of("core B")), invalid);
}

/// The relationship of an admission is zero (`admission.md`, "Messages").
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_contact_refuses_wrong_evidence() {
    let invalid = Err(ErrorCategory::InvalidEvidence);
    let items = evidence_items();
    assert_eq!(with_item(0, items[0].clone()), Ok(Outcome::Applied));
    assert_eq!(with_item(0, item("core C")), invalid);

    let [possession, _] = answers();
    let by_management = sign(NEW, &possession.message);
    assert_eq!(with_item(2, by_management.encode().unwrap()), invalid);

    let [_, acknowledgment] = answers();
    let mut message = acknowledgment.message;
    let zero = [&[0x58, 0x20][..], &[0; 32]].concat();
    let at = message.windows(zero.len()).position(|w| w == zero).unwrap();
    message[at + 2] = 1;
    assert_eq!(with_item(3, sign(NEW, &message).encode().unwrap()), invalid);

    let mut identity = identity();
    assert_eq!(
        accept_event(
            &mut identity,
            &[another_person()],
            &mut WaitingRevocations::default(),
            &item("admission")
        ),
        invalid
    );
    let five = [&items[..], &items[..1]].concat();
    assert_eq!(
        apply(&mut identity, &endorsed(evidence_of(&five))),
        Err(ErrorCategory::MalformedInput)
    );
    assert_eq!(identity.state(), &state("state"));
}
