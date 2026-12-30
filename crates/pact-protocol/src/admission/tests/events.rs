// SPDX-License-Identifier: MPL-2.0

//! The transitions of the trust state and the self-revocation.

use super::*;

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn each_event_row_has_its_outcome() {
    let applied = Ok(Outcome::Applied);
    let invalid = Err(ErrorCategory::InvalidEvidence);
    let stale = Err(ErrorCategory::StaleState);
    let cases = [
        ("revocation", applied),
        ("permission change", applied),
        ("revocation of B", applied),
        ("revocation endorsed by B", applied),
        ("admission", applied),
        ("endorsement without management permission", invalid),
        ("endorsement of another event", invalid),
        ("skipped version", stale),
        ("admission with other permissions", invalid),
    ];
    for (name, expected) in cases {
        let mut identity = identity();
        assert_eq!(apply(&mut identity, &item(name)), expected, "{name}");
        let version = if expected == applied { 2 } else { 1 };
        assert_eq!(identity.state().version.get(), version, "{name}");
    }
    let mut identity = identity();
    assert_eq!(
        apply(&mut identity, &item("permissions after a revocation")),
        stale
    );
    assert_eq!(apply(&mut identity, &item("revocation")), applied);
    assert_eq!(
        apply(&mut identity, &item("permissions after a revocation")),
        invalid
    );
    assert_eq!(identity.state(), &state("state after the revocation"));
}

/// ADR-054: the record gives no core of a revoked device, so a caller has no device for its stored biometric key.
#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_revocation_ends_the_trust_in_the_device() {
    let mut identity = identity();
    let c = hash_of("core C");
    assert_eq!(identity.trusted(c).unwrap().1, &core("core C"));
    assert_eq!(
        apply(&mut identity, &item("revocation")),
        Ok(Outcome::Applied)
    );
    assert_eq!(identity.trusted(c), None);
    assert!(identity.trusted(hash_of("core A")).is_some());
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_second_event_for_one_state_is_a_conflict() {
    let mut identity = identity();
    assert_eq!(
        apply(&mut identity, &item("revocation")),
        Ok(Outcome::Applied)
    );
    assert_eq!(
        apply(&mut identity, &item("revocation")),
        Ok(Outcome::Duplicate)
    );
    // The same event with another endorsement is the same transition.
    assert_eq!(
        apply(&mut identity, &item("revocation endorsed by B")),
        Ok(Outcome::Duplicate)
    );
    assert!(!identity.is_conflicted());
    assert_eq!(
        apply(&mut identity, &item("permission change")),
        Ok(Outcome::Conflict)
    );
    assert!(identity.is_conflicted());
    assert_eq!(identity.trusted(hash_of("core A")), None);
    assert_eq!(
        apply(&mut identity, &item("revocation of B")),
        Ok(Outcome::Conflict)
    );
    assert_eq!(identity.state().version.get(), 2);
    // An admission for a used state is also a conflict.
    let mut identity = self::identity();
    assert_eq!(
        apply(&mut identity, &item("revocation")),
        Ok(Outcome::Applied)
    );
    assert_eq!(
        apply(&mut identity, &item("admission")),
        Ok(Outcome::Conflict)
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_full_state_admits_no_device() {
    let mut full = state("state");
    // 13 more devices make 16.
    for n in 0xf0..=0xfc_u8 {
        let mut entry = full.devices[0];
        entry.device = DeviceId::from_bytes([n; 32]);
        entry.bundle = KeyBundleHash::from_bytes([n; 64]);
        full.devices.push(entry);
    }
    full.devices.sort_by_key(|entry| *entry.device.as_bytes());
    let mut identity = Identity::new(
        DOMAIN,
        member(),
        policy(),
        full.clone(),
        vec![core("core A")],
        &mut WaitingRevocations::default(),
    )
    .unwrap();
    let mut envelope = Envelope::decode(&item("admission")).unwrap();
    envelope.event.previous = full.hash(DOMAIN).unwrap();
    let message = endorsement_input(
        DOMAIN,
        &core("core A"),
        (full.version, envelope.event.previous),
        &envelope.event.hash(DOMAIN).unwrap(),
    )
    .unwrap();
    envelope.endorsements = vec![sign(A, &message)];
    // The check of the evidence passes, so only the limit can refuse the event.
    let accepted = identity.accept(
        &envelope.encode().unwrap(),
        &mut WaitingRevocations::default(),
        |_| Ok(core("core of the new device")),
    );
    assert_eq!(accepted, Err(ErrorCategory::InvalidEvidence));
}

#[test]
fn an_envelope_or_an_event_outside_its_format_is_malformed() {
    let malformed = Some(ErrorCategory::MalformedInput);
    let mut longer = item("revocation");
    longer.push(0);
    assert_eq!(Envelope::decode(&longer).err(), malformed);
    let mut envelope = Envelope::decode(&item("revocation")).unwrap();
    envelope.event.version = TrustStateVersion::new(1).unwrap();
    assert_eq!(envelope.event.encode().err(), malformed);
    envelope = Envelope::decode(&item("revocation")).unwrap();
    envelope.endorsements.clear();
    assert_eq!(envelope.encode().err(), malformed);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn two_endorsements_count_only_distinct_devices() {
    let mut envelope = Envelope::decode(&item("revocation")).unwrap();
    envelope.endorsements.push(envelope.endorsements[0].clone());
    let twice = envelope.encode().unwrap();
    assert_eq!(
        apply(&mut identity(), &twice),
        Err(ErrorCategory::InvalidEvidence)
    );

    let second = Envelope::decode(&item("revocation endorsed by B")).unwrap();
    envelope.endorsements[1] = second.endorsements[0].clone();
    assert_eq!(
        apply(&mut identity(), &envelope.encode().unwrap()),
        Ok(Outcome::Applied)
    );
    // One invalid signature refuses the envelope, although the other is valid.
    envelope.endorsements[1].classic[0] ^= 1;
    assert_eq!(
        apply(&mut identity(), &envelope.encode().unwrap()),
        Err(ErrorCategory::InvalidEvidence)
    );
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_self_revocation_marks_the_device() {
    let mut identity = identity();
    let b = hash_of("core B");
    let event = self_revocation("self-revocation");
    assert_eq!(identity.revoke_self(&event), Ok(true));
    assert_eq!(identity.revoke_self(&event), Ok(true));
    assert_eq!(identity.trusted(b), None);
    assert_eq!(
        identity
            .marked()
            .map(|entry| entry.bundle)
            .collect::<Vec<_>>(),
        [b]
    );
    assert_eq!(identity.state(), &state("state"));
    // The endorsement of a marked device does not count.
    assert_eq!(
        apply(&mut identity, &item("revocation endorsed by B")),
        Err(ErrorCategory::InvalidEvidence)
    );
    assert_eq!(
        apply(&mut identity, &item("revocation")),
        Ok(Outcome::Applied)
    );
    assert_eq!(identity.trusted(b), None);
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_self_revocation_needs_the_management_key_and_the_policy_path() {
    let by_approval = self_revocation("self-revocation by the approval key");
    assert_eq!(
        identity().revoke_self(&by_approval),
        Err(ErrorCategory::InvalidEvidence)
    );

    // A valid management signature over another payload: B endorsed the revocation of C, not its own.
    let mut envelope = Envelope::decode(&item("revocation endorsed by B")).unwrap();
    let other = SelfRevocation::new(DOMAIN, envelope.endorsements.remove(0)).unwrap();
    assert_eq!(
        identity().revoke_self(&other),
        Err(ErrorCategory::InvalidEvidence)
    );

    let mut unlisted = identity_with(
        "state without self-revocation",
        "policy without self-revocation",
        &["core B"],
    );
    assert_eq!(
        unlisted.revoke_self(&self_revocation("self-revocation")),
        Err(ErrorCategory::InvalidEvidence)
    );
    assert!(unlisted.trusted(hash_of("core B")).is_some());
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_self_revocation_waits_for_the_core_of_its_device() {
    let mut identity = identity_with("state", "policy", &["core A"]);
    let event = self_revocation("self-revocation");
    assert_eq!(identity.revoke_self(&event), Ok(false));
    let mut waiting = WaitingRevocations::default();
    assert!(waiting.keep(event.clone()));
    assert!(waiting.keep(event));
    assert_eq!(waiting.entries().len(), 1);
    identity.add_core(core("core C"), &mut waiting).unwrap();
    assert_eq!(waiting.entries().len(), 1);
    identity.add_core(core("core B"), &mut waiting).unwrap();
    assert_eq!(waiting.entries().len(), 0);
    assert_eq!(identity.trusted(hash_of("core B")), None);
    assert_eq!(
        identity.add_core(core("core of the new device"), &mut waiting),
        Err(ErrorCategory::InvalidEvidence)
    );
}
