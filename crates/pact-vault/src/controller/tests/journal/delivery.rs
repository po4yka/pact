// SPDX-License-Identifier: MPL-2.0

use super::{Directory, TestResult, begin, begin_with_request, head, id, pair, peer, vault};
use crate::journal::{Entry, Outcome, Phase};
use crate::{Side, Vault};
use pact_codec::Writer;
use pact_crypto::{secret::SecretBytes, vault::recipient_public};
use pact_types::{
    CapsuleBinding, DeviceEpoch, DeviceId, Direction, Endpoint, ErrorCategory, KeyBundleHash,
    RelationshipId, Route, RoutingReference,
};
use zeroize::Zeroizing;

fn route(direction: Direction) -> Route {
    let endpoint = |n| Endpoint {
        device: DeviceId::from_bytes([n; 32]),
        epoch: DeviceEpoch::new(1),
    };
    Route {
        capsule: CapsuleBinding {
            profile: 2,
            reference: RoutingReference::from_bytes([6; 32]),
        },
        relationship: peer(),
        direction,
        sender: endpoint(3),
        recipient: endpoint(4),
        bundle: KeyBundleHash::from_bytes([5; 64]),
        generation: 1,
    }
}

/// Encodes the capsule framing for a storage test. The exchange layer checks the encrypted body.
fn capsule(binding: CapsuleBinding) -> Result<Vec<u8>, ErrorCategory> {
    let mut w = Writer::default();
    w.map(3)?;
    w.uint(0)?;
    w.map(4)?;
    for n in [0, 1, 1, binding.profile, 2] {
        w.uint(n)?;
    }
    w.bytes(&[7; 32])?;
    w.uint(3)?;
    w.bytes(binding.reference.as_bytes())?;
    w.uint(1)?;
    w.bytes(&[8; 1120])?;
    w.uint(2)?;
    w.bytes(&[9; 32])?;
    Ok(w.finish())
}

fn confirm(core: &Vault, route: Route) -> Result<(), ErrorCategory> {
    let seed = SecretBytes::from_vec(route.generation.to_be_bytes().repeat(4))?;
    core.confirm_route(route, Side::Outgoing, &recipient_public(&seed)?)
}

pub(super) fn save_request(core: &Vault) -> Result<Vec<u8>, ErrorCategory> {
    let outbound = route(Direction::Request);
    confirm(core, outbound)?;
    let packet = capsule(outbound.capsule)?;
    core.legacy_begin(begin_with_request(false, packet.clone()), 2)?;
    Ok(packet)
}

#[test]
fn peer_cutover_blocks_a_saved_reply_without_a_trust_change() -> TestResult {
    let dir = Directory::new()?;
    let first = vault(&dir.0, "")?;
    first.create()?;
    first.record(pair(), 1)?;
    let original = route(Direction::Response);
    confirm(&first, original)?;
    first.legacy_begin(begin(true), 2)?;
    let packet = capsule(original.capsule)?;
    let answer = Outcome::Answer {
        approved: true,
        reply: Zeroizing::new(packet.clone()),
    };
    first.record(Entry::Finish(id(), answer), 3)?;
    let reopened = vault(&dir.0, "")?;
    reopened.unlock()?;
    assert_eq!(reopened.saved_output(id(), 4)?.as_slice(), packet);

    let mut next = original;
    next.generation = 2;
    next.bundle = KeyBundleHash::from_bytes([10; 64]);
    next.capsule.reference = RoutingReference::from_bytes([11; 32]);
    confirm(&first, next)?;
    assert_eq!(
        reopened.saved_output(id(), 5),
        Err(ErrorCategory::StaleState)
    );
    let journal = first.read_journal()?.ok_or("missing journal")?;
    assert_eq!(
        journal.contacts().next().ok_or("missing peer")?.head,
        head(1)
    );
    assert_eq!(
        journal.operations().next().ok_or("missing reply")?.phase,
        Phase::Approved
    );
    Ok(())
}

#[test]
fn a_saved_request_requires_the_confirmed_outbound_binding_and_contact() -> TestResult {
    let expected = route(Direction::Request);
    let packet = capsule(expected.capsule)?;
    let mut wrong_device = expected;
    wrong_device.recipient.device = DeviceId::from_bytes([7; 32]);
    let mut wrong_pin = expected;
    wrong_pin.bundle = KeyBundleHash::from_bytes([8; 64]);
    let mut wrong_peer = expected;
    wrong_peer.relationship = RelationshipId::from_bytes([9; 32]);
    let mut wrong_reference = expected;
    wrong_reference.capsule.reference = RoutingReference::from_bytes([10; 32]);
    for mismatch in [
        wrong_device,
        wrong_pin,
        wrong_peer,
        wrong_reference,
        route(Direction::Response),
    ] {
        let dir = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.record(pair(), 1)?;
        confirm(&core, mismatch)?;
        core.legacy_begin(begin_with_request(false, packet.clone()), 2)?;
        assert_eq!(core.saved_output(id(), 3), Err(ErrorCategory::StaleState));
    }
    Ok(())
}

#[test]
fn a_receive_only_route_cannot_release_a_request() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    let inbound = route(Direction::Request);
    let packet = capsule(inbound.capsule)?;
    core.legacy_begin(begin_with_request(false, packet), 2)?;
    assert_eq!(core.saved_output(id(), 3), Err(ErrorCategory::StaleState));
    core.unlock()?;
    core.confirm_route(inbound, Side::Incoming, &core.recipient_public()?.1)?;
    assert_eq!(core.saved_output(id(), 4), Err(ErrorCategory::StaleState));
    Ok(())
}

#[test]
fn trailing_bytes_prevent_release_even_with_a_live_route() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    let outbound = route(Direction::Request);
    confirm(&core, outbound)?;
    let mut bytes = capsule(outbound.capsule)?;
    bytes.push(0);
    core.legacy_begin(begin_with_request(false, bytes), 2)?;
    assert_eq!(
        core.saved_output(id(), 3),
        Err(ErrorCategory::MalformedInput)
    );
    Ok(())
}

#[test]
fn a_clock_rollback_cannot_reopen_request_or_reply_delivery() -> TestResult {
    for incoming in [false, true] {
        let dir = Directory::new()?;
        let mut core = vault(&dir.0, "")?;
        core.create()?;
        core.record(pair(), 1)?;
        if incoming {
            let response = route(Direction::Response);
            confirm(&core, response)?;
            core.legacy_begin(begin(true), 2)?;
            core.record(
                Entry::Finish(
                    id(),
                    Outcome::Answer {
                        approved: false,
                        reply: Zeroizing::new(capsule(response.capsule)?),
                    },
                ),
                3,
            )?;
        } else {
            save_request(&core)?;
        }
        core.saved_output(id(), 199)?;
        core.unix_time = Box::new(|| Ok(200));
        assert_eq!(core.saved_output(id(), 199), Err(ErrorCategory::StaleState));
        let after = super::version(&dir)?;
        let restarted = vault(&dir.0, "")?;
        restarted.unlock_at(199)?;
        let journal = restarted.read_journal()?.ok_or("missing journal")?;
        let expected = if incoming {
            Phase::Declined
        } else {
            Phase::Expired
        };
        assert_eq!(
            journal.operations().next().ok_or("missing")?.phase,
            expected
        );
        assert_eq!(
            restarted.saved_output(id(), 199),
            Err(ErrorCategory::StaleState)
        );
        assert_eq!(super::version(&dir)?, after);
    }
    Ok(())
}

#[test]
fn another_deadline_can_pass_while_confirming_the_first_expiry() -> TestResult {
    use std::sync::atomic::{AtomicU64, Ordering};
    let dir = Directory::new()?;
    let mut core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    let response = route(Direction::Response);
    confirm(&core, response)?;
    for (n, deadline) in [(1, 199), (2, 200)] {
        let Entry::Begin(mut request) = begin(true) else {
            return Err("missing request".into());
        };
        request.id = pact_types::RequestId::from_bytes([n; 32]);
        request.deadline = deadline;
        let reply = Entry::Finish(
            request.id,
            Outcome::Answer {
                approved: true,
                reply: Zeroizing::new(capsule(response.capsule)?),
            },
        );
        core.legacy_begin(Entry::Begin(request), 2)?;
        core.record(reply, 3)?;
    }
    core.saved_output(id(), 198)?;
    let time = AtomicU64::new(199);
    core.unix_time = Box::new(move || Ok(time.fetch_add(1, Ordering::SeqCst)));
    assert_eq!(core.saved_output(id(), 199), Err(ErrorCategory::StaleState));
    let reopened = vault(&dir.0, "")?;
    reopened.unlock_at(199)?;
    assert_eq!(
        reopened.saved_output(id(), 199),
        Err(ErrorCategory::StaleState)
    );
    Ok(())
}

fn sample(millis: u64) -> crate::BootTime {
    crate::BootTime {
        boot: [1; 32],
        millis,
    }
}

fn start_timed_request(dir: &Directory) -> Result<Vault, ErrorCategory> {
    let mut core = vault(&dir.0, "")?;
    core.clock = Box::new(|| Ok(Some(sample(1_000))));
    core.create()?;
    core.record(pair(), 1)?;
    let outbound = route(Direction::Request);
    confirm(&core, outbound)?;
    let packet = capsule(outbound.capsule)?;
    core.record(begin_with_request(false, packet.clone()), 2)?;
    assert_eq!(core.saved_output(id(), 2)?.as_slice(), packet);
    Ok(core)
}

#[test]
fn elapsed_deadline_during_commit_blocks_an_otherwise_valid_route() -> TestResult {
    use std::sync::atomic::{AtomicU64, Ordering};
    let dir = Directory::new()?;
    let mut core = start_timed_request(&dir)?;
    let millis = AtomicU64::new(198_999);
    core.clock = Box::new(move || Ok(Some(sample(millis.fetch_add(1, Ordering::SeqCst)))));
    assert_eq!(core.saved_output(id(), 2), Err(ErrorCategory::StaleState));
    let reopened = vault(&dir.0, "")?;
    let rows = reopened.unlock_at(2)?.journal.ok_or("missing journal")?;
    let op = rows
        .first()
        .and_then(|c| c.operations.first())
        .ok_or("missing request")?;
    assert_eq!(op.phase, Phase::Expired);
    Ok(())
}

#[test]
fn a_clock_error_after_saving_progress_requires_recovery() -> TestResult {
    use std::sync::atomic::{AtomicBool, Ordering};
    let dir = Directory::new()?;
    let mut core = start_timed_request(&dir)?;
    let before = super::version(&dir)?;
    let first = AtomicBool::new(true);
    core.clock = Box::new(move || {
        if first.swap(false, Ordering::SeqCst) {
            Ok(Some(sample(2_000)))
        } else {
            Err(ErrorCategory::UnsupportedCapability)
        }
    });
    assert_eq!(
        core.saved_output(id(), 2),
        Err(ErrorCategory::OutcomeUnknown)
    );
    assert_ne!(super::version(&dir)?, before);
    assert_eq!(core.read_journal().err(), Some(ErrorCategory::Locked));
    let mut reopened = vault(&dir.0, "")?;
    reopened.clock = Box::new(|| Ok(Some(sample(2_000))));
    reopened.unlock_at(2)?;
    let packet = capsule(route(Direction::Request).capsule)?;
    assert_eq!(reopened.saved_output(id(), 2)?.as_slice(), packet);
    Ok(())
}
