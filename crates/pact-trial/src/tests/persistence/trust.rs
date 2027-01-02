// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialIntent, TrialStore, draft};
use crate::{TrialIntentKind as Kind, TrialTrustHistory};

pub(super) struct Family {
    pub(super) primary: Phone,
    pub(super) secondary: Phone,
    pub(super) observer: Phone,
    /// The relationship of the secondary device and the observer.
    pub(super) peer: Vec<u8>,
}

impl Family {
    fn setup() -> Self {
        Self::with_biometric_key(None)
    }

    /// A family whose secondary device has the biometric key of `seed` at its pairings.
    pub(super) fn with_biometric_key(seed: Option<u8>) -> Self {
        let primary = Phone::new(1);
        let secondary = Phone::new(2);
        *secondary.hooks.biometric.lock().unwrap() = seed;
        let observer = Phone::new(3);
        observer.open().create_identity(super::name("Carol"));
        let id = primary.link(&secondary).unwrap();
        primary.link(&observer).unwrap();
        let peer = secondary.link(&observer).unwrap();
        let proof = secondary
            .open()
            .device_proof(id.clone(), secondary.native())
            .unwrap();
        let event = primary
            .open()
            .admit_device(id, proof, primary.native())
            .unwrap();
        secondary.open().accept_device(event.clone()).unwrap();
        let preview = observer.open().inspect_device(event.clone()).unwrap();
        assert_eq!(preview.primary_id, history(&primary).primary_id);
        assert_eq!(observer.open().device_links().unwrap().len(), 0);
        observer.open().accept_device(event).unwrap();
        Self {
            primary,
            secondary,
            observer,
            peer,
        }
    }

    pub(super) fn change(&self, permission: &str) -> Vec<u8> {
        let h = history(&self.primary);
        self.primary
            .open()
            .change_trust(
                h.primary_id,
                h.secondary_id,
                permission.into(),
                self.primary.native(),
            )
            .unwrap()
    }
}

fn history(phone: &Phone) -> TrialTrustHistory {
    let e = phone.open();
    let last = e.trust_history().unwrap().pop().unwrap();
    let screen = e.snapshot(None).unwrap().trust.pop().unwrap();
    assert_eq!(
        (&last.primary_id, &last.secondary_id, &last.status),
        (&screen.primary_id, &screen.secondary_id, &screen.status)
    );
    assert_eq!(
        (last.version, last.local_secondary),
        (screen.version, screen.local_secondary)
    );
    last
}

#[test]
fn update_pair_is_verified_before_commit_and_cannot_self_authorize() {
    let f = Family::setup();
    assert!(history(&f.secondary).local_secondary);
    assert!(!history(&f.observer).can_manage);
    let link = history(&f.primary);
    let attempt = |phone: &Phone, signer: &Phone| {
        phone.open().change_trust(
            link.primary_id.clone(),
            link.secondary_id.clone(),
            "checks".into(),
            signer.native(),
        )
    };
    assert!(attempt(&f.secondary, &f.secondary).is_err());
    assert!(attempt(&f.primary, &f.secondary).is_err());
    f.primary.store.fail.store(true, Ordering::SeqCst);
    assert!(attempt(&f.primary, &f.primary).is_err());
    f.primary.store.fail.store(false, Ordering::SeqCst);
    assert_eq!(history(&f.primary).version, 2);
    let signed = f.change("checks");
    let other = Phone::new(4);
    other.open().create_identity(super::name("David"));
    f.primary.link(&other).unwrap();
    f.secondary.link(&other).unwrap();
    assert!(other.open().apply_trust(signed.clone()).is_err());
    for idx in [0, 80, 150, signed.len() - 1] {
        let mut bad = signed.clone();
        bad[idx] ^= 1;
        assert!(f.observer.open().apply_trust(bad).is_err());
    }
    let preview = f.observer.open().inspect_trust(signed.clone()).unwrap();
    assert_eq!(preview.events.last().unwrap().permission, "checks");
    assert_eq!(history(&f.observer).version, 2);
    f.observer.open().apply_trust(signed.clone()).unwrap();
    let saved = f.observer.store.load().unwrap();
    f.observer.open().apply_trust(signed).unwrap();
    assert_eq!(f.observer.store.load().unwrap(), saved);
}

#[test]
fn request_access_follows_the_trust_restrictions() {
    let f = Family::setup();
    let access = || f.observer.open().request_access(f.peer.clone());
    assert!(access().unwrap().kinds.contains(&Kind::PaymentOpinion));
    f.observer.open().apply_trust(f.change("checks")).unwrap();
    assert_eq!(access().unwrap().kinds, [Kind::ContactCheck]);
    f.observer.selected(&f.peer).request_deferred().unwrap();
    f.observer.open().apply_trust(f.change("revoked")).unwrap();
    assert!(access().is_err());
}

#[test]
fn checks_only_device_is_not_a_remote_witness() {
    let f = Family::setup();
    f.observer.open().apply_trust(f.change("checks")).unwrap();
    let (view, _) = super::remote::begin(&f.observer, &Phone::new(4));
    assert!(!view.witnesses.contains(&f.peer));
    assert_eq!(view.witnesses.len(), 1);
}

#[test]
fn gaps_suspend_operations_until_the_exact_missing_event_arrives() {
    let f = Family::setup();
    let checks = f.change("checks");
    let full = f.change("full");
    let status = f.observer.open().apply_trust(full.clone()).unwrap();
    assert_eq!(status.status, "missing");
    assert_eq!(status.version, 2);
    assert!(
        f.observer
            .open()
            .start_rotation(f.peer.clone(), f.observer.native())
            .is_err()
    );
    assert!(
        f.observer
            .selected(&f.peer)
            .request_payment(draft())
            .is_err()
    );
    let status = f.observer.open().apply_trust(checks.clone()).unwrap();
    assert_eq!(status.version, 4);
    assert_eq!(status.status, "current");
    assert_eq!(
        f.observer
            .open()
            .inspect_trust(checks.clone())
            .unwrap()
            .status,
        "older"
    );
    let replay = f.observer.open().apply_trust(checks.clone()).unwrap();
    assert_eq!((replay.status.as_str(), replay.version), ("current", 4));
    f.secondary.open().apply_trust(checks).unwrap();
    assert!(
        f.secondary
            .selected(&f.peer)
            .request_payment(draft())
            .is_err()
    );
    f.secondary.open().apply_trust(full).unwrap();
    let sent = f
        .observer
        .selected(&f.peer)
        .request_payment(draft())
        .unwrap();
    f.secondary.selected(&f.peer).review(sent).unwrap();
}

#[test]
fn prior_authority_revokes_a_lost_secondary_and_ends_pending_requests() {
    let f = Family::setup();
    let checks = f.change("checks");
    f.observer.open().apply_trust(checks.clone()).unwrap();
    assert!(
        f.observer
            .selected(&f.peer)
            .request_payment(draft())
            .is_err()
    );
    let forbidden = f
        .secondary
        .selected(&f.peer)
        .request_payment(draft())
        .unwrap();
    assert!(f.observer.selected(&f.peer).review(forbidden).is_err());
    f.secondary.open().apply_trust(checks).unwrap();
    let request = f
        .observer
        .selected(&f.peer)
        .request(TrialIntent::ContactCheck)
        .unwrap();
    f.secondary.selected(&f.peer).review(request).unwrap();
    let packet = f.change("revoked");
    assert!(!history(&f.primary).can_manage);
    let applied = f.observer.open().apply_trust(packet.clone()).unwrap();
    assert_eq!(applied.status, "blocked");
    assert!(f.observer.open().select(f.peer.clone()).is_err());
    assert_eq!(
        f.observer.open().history().unwrap().first().unwrap().status,
        crate::TrialStatus::Revoked
    );
    f.secondary.open().apply_trust(packet).unwrap();
    assert!(
        f.secondary
            .selected(&f.peer)
            .request(TrialIntent::ContactCheck)
            .is_err()
    );
}

#[test]
fn same_version_conflicts_and_divergent_earlier_branches_are_sticky() {
    for rollback in [false, true] {
        let f = Family::setup();
        let snapshot = f.primary.store.load().unwrap();
        f.observer.open().apply_trust(f.change("checks")).unwrap();
        if rollback {
            f.observer.open().apply_trust(f.change("full")).unwrap();
        }
        *f.primary.store.bytes.lock().unwrap() = snapshot;
        let fork = f.change("full");
        let view = f.observer.open().apply_trust(fork).unwrap();
        assert_eq!(view.status, if rollback { "rollback" } else { "conflict" });
        assert_eq!(history(&f.observer).status, view.status);
        assert!(
            f.observer
                .selected(&f.peer)
                .request_payment(draft())
                .is_err()
        );
    }
}

#[test]
fn a_link_change_binds_later_requests_and_replies_to_the_new_head() {
    let f = Family::setup();
    let other = history(&f.primary).secondary_id;
    let id = f
        .primary
        .open()
        .contacts()
        .unwrap()
        .into_iter()
        .find(|p| p.device_id == other)
        .unwrap()
        .relationship_id;
    let old = f
        .secondary
        .selected(&id)
        .request(TrialIntent::ContactCheck)
        .unwrap();
    let update = f.change("checks");
    assert!(f.primary.selected(&id).review(old).is_err());
    f.secondary.open().apply_trust(update).unwrap();
    let primary = f.primary.selected(&id);
    let second = f.secondary.selected(&id);
    assert_eq!(primary.contact().unwrap().unwrap().trust_version, 3);
    assert_eq!(
        primary.contact().unwrap().unwrap().trust_hash,
        second.contact().unwrap().unwrap().trust_hash
    );
    let request = primary.request(TrialIntent::ContactCheck).unwrap();
    let review = second.review(request).unwrap();
    let reply = second
        .decide(review.operation_id, super::TrialDecision::Decline)
        .unwrap();
    assert_eq!(
        primary.accept(reply).unwrap().decision,
        Some(super::TrialDecision::Decline)
    );
}

#[test]
fn a_full_primary_can_still_revoke_after_local_block() {
    let f = Family::setup();
    let secondary = history(&f.primary).secondary_id;
    let id = f
        .primary
        .open()
        .contacts()
        .unwrap()
        .into_iter()
        .find(|c| c.device_id == secondary)
        .unwrap()
        .relationship_id;
    super::fill_to_revocation_reserve(&f.primary.selected(&id));
    f.primary.open().revoke(id.clone()).unwrap();
    let local = history(&f.primary);
    assert!(local.can_manage);
    assert_eq!(local.status, "blocked");
    assert!(local.revocation_only);
    assert!(
        f.primary
            .open()
            .change_trust(
                local.primary_id,
                local.secondary_id,
                "full".into(),
                f.primary.native()
            )
            .is_err()
    );
    let packet = f.change("revoked");
    assert!(!history(&f.primary).can_manage);
    assert!(f.primary.open().select(id).is_err());
    f.secondary.open().apply_trust(packet.clone()).unwrap();
    assert_eq!(f.secondary.open().device_links().unwrap().len(), 0);
    f.observer.open().apply_trust(packet).unwrap();
    assert!(f.observer.open().select(f.peer.clone()).is_err());
}

#[test]
fn signed_forks_are_visible_even_when_an_earlier_version_is_missing() {
    let f = Family::setup();
    let _first = f.change("checks");
    let prior = f.primary.store.load().unwrap();
    f.observer.open().apply_trust(f.change("full")).unwrap();
    *f.primary.store.bytes.lock().unwrap() = prior;
    let fork = f.change("full");
    let incoming = f.observer.open().inspect_trust(fork.clone()).unwrap();
    assert_eq!(incoming.status, "conflict");
    f.observer.open().apply_trust(fork).unwrap();
    assert_eq!(history(&f.observer).status, "conflict");
}

#[test]
fn filling_a_gap_previews_a_mismatched_successor_before_commit() {
    let f = Family::setup();
    let prior = f.primary.store.load().unwrap();
    let _first = f.change("checks");
    f.observer.open().apply_trust(f.change("full")).unwrap();
    *f.primary.store.bytes.lock().unwrap() = prior;
    let fork = f.change("checks");
    let preview = f.observer.open().inspect_trust(fork.clone()).unwrap();
    assert_eq!(preview.status, "conflict");
    assert_eq!(history(&f.observer).status, "missing");
    f.observer.open().apply_trust(fork).unwrap();
    assert_eq!(history(&f.observer).status, "conflict");
}

#[test]
fn preview_advances_to_the_next_gap_without_changing_the_saved_head() {
    let f = Family::setup();
    let third = f.change("checks");
    let fourth = f.change("full");
    let _fifth = f.change("checks");
    let sixth = f.change("full");
    let reader = f.observer.open();
    reader.apply_trust(sixth).unwrap();
    reader.apply_trust(fourth).unwrap();
    let preview = reader.inspect_trust(third.clone()).unwrap();
    assert_eq!((preview.status.as_str(), preview.version), ("missing", 4));
    assert_eq!(history(&f.observer).version, 2);
    assert_eq!(reader.apply_trust(third).unwrap().version, preview.version);
}

#[test]
fn blocking_the_primary_preserves_a_gap_that_suspends_the_secondary() {
    let f = Family::setup();
    let _first = f.change("checks");
    let later = f.change("full");
    let id = f
        .observer
        .open()
        .contacts()
        .unwrap()
        .into_iter()
        .find(|pin| pin.relationship_id != f.peer)
        .unwrap()
        .relationship_id;
    f.observer.open().apply_trust(later.clone()).unwrap();
    f.observer.open().revoke(id).unwrap();
    assert_eq!(history(&f.observer).status, "missing");
    assert_eq!(
        f.observer.open().inspect_trust(later).unwrap().status,
        "missing"
    );
    assert!(
        f.observer
            .selected(&f.peer)
            .request(TrialIntent::ContactCheck)
            .is_err()
    );
}

#[test]
fn history_restricts_delivery_without_hiding_the_preview_or_status() {
    let f = Family::setup();
    let change = f.change("checks");
    let publisher = history(&f.primary);
    assert!(!publisher.revocation_only);
    assert_ne!(publisher.events[0].packet, Vec::<u8>::new());
    assert_eq!(publisher.events[1].packet, change);
    for reader in [&f.observer, &f.secondary] {
        let preview = reader.open().inspect_trust(change.clone()).unwrap();
        assert_eq!(preview.events.last().unwrap().packet, change);
        reader.open().apply_trust(change.clone()).unwrap();
        let saved = history(reader);
        assert_eq!(saved.events[0].packet.is_empty(), !saved.local_secondary);
        assert_eq!(saved.events[1].packet, Vec::<u8>::new());
        assert_eq!(saved.events[1].permission, "checks");
    }
}

#[test]
fn only_revocation_is_available_in_the_last_slot() {
    let f = Family::setup();
    let writer = f.primary.open();
    let original = history(&f.primary);
    let change = |permission: &str| {
        writer.change_trust(
            original.primary_id.clone(),
            original.secondary_id.clone(),
            permission.into(),
            f.primary.native(),
        )
    };
    for version in 3..=65 {
        change(if version % 2 == 0 { "full" } else { "checks" }).unwrap();
    }
    let last = writer.trust_history().unwrap().pop().unwrap();
    assert!(last.can_manage && last.revocation_only);
    assert_eq!(last.version, 65);
    assert!(change("full").is_err());
    f.change("revoked");
    let closed = history(&f.primary);
    assert_eq!(closed.version, 66);
    assert!(!closed.can_manage);
}
