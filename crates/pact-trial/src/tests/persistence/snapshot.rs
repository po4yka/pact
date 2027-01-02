// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialError, TrialIntent};
use crate::{TrialRecoveryKind, deferred::CLOCK_STEP};

/// The number of reads and writes of the store in one call.
fn cost<T>(phone: &Phone, call: impl FnOnce() -> T) -> (T, [u64; 2]) {
    let count = || [&phone.store.loads, &phone.store.commits].map(|n| n.load(Ordering::SeqCst));
    let before = count();
    let value = call();
    let after = count();
    (value, [0, 1].map(|i| after[i].saturating_sub(before[i])))
}

#[test]
fn one_transaction_gives_every_field_of_a_screen() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    a.link(&c).unwrap();
    let packet = a.selected(&id).request(TrialIntent::ContactCheck).unwrap();
    let e = a.open();
    let (_, single) = cost(&a, || e.has_identity().unwrap());
    let (screen, all) = cost(&a, || e.snapshot(Some(id.clone())).unwrap());
    assert_eq!(all, single);

    assert!(screen.has_identity && !screen.paused);
    assert!(
        screen
            .contacts
            .iter()
            .map(|c| &c.contact)
            .eq(&e.contacts().unwrap())
    );
    for saved in &screen.contacts {
        let id = saved.contact.relationship_id.clone();
        assert_eq!(saved.access, e.request_access(id).unwrap());
    }
    assert_eq!(screen.contacts.len(), 2);
    assert_eq!(screen.history.len(), e.history().unwrap().len());
    assert_eq!(screen.tasks.len(), 1);
    assert_eq!(screen.tasks[0].kind, TrialRecoveryKind::ResendRequest);
    assert_eq!(screen.remote_stage, e.remote_stage().unwrap());
    assert_eq!(screen.devices.len(), 2);
    assert_eq!(screen.current, Some(id));
    assert!(screen.trust.is_empty());
    assert!(screen.contacts.iter().all(|c| !c.introduced));
    assert_eq!(screen.selected.unwrap().outgoing, Some(packet.clone()));
    let next = e.snapshot(None).unwrap();
    assert!(next.selected.is_none());
    assert_eq!(next.current, screen.current);
}

#[test]
fn a_key_change_pauses_the_contact_and_an_unknown_contact_fails() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    a.open().start_rotation(id.clone(), a.native()).unwrap();
    let e = a.open();
    let screen = e.snapshot(Some(id)).unwrap();
    assert!(screen.paused && screen.selected.is_none() && screen.current.is_none());
    assert!(e.contact().unwrap().is_none());
    assert_eq!(e.snapshot(Some(vec![7; 32])).err(), Some(TrialError::Stale));
}

#[test]
fn a_read_of_a_live_request_writes_only_after_a_clock_step() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let packet = a.selected(&id).request_deferred().unwrap();
    let e = a.selected(&id);
    for (millis, commits) in [
        (1, 0),
        (CLOCK_STEP - 1, 0),
        (CLOCK_STEP, 1),
        (CLOCK_STEP + 1, 0),
    ] {
        a.clock.store(millis, Ordering::SeqCst);
        let (found, [_, writes]) = cost(&a, || e.handoff().unwrap());
        assert_eq!(found, Some(packet.clone()));
        assert_eq!(writes, commits, "at {millis}");
    }
    let (_, [reads, writes]) = cost(&a, || e.snapshot(Some(id.clone())).unwrap());
    assert_eq!([reads, writes], [2, 0]);

    a.store.boot.store(1, Ordering::SeqCst);
    a.clock.store(CLOCK_STEP - 1, Ordering::SeqCst);
    assert!(a.open().select(id).unwrap().outgoing.is_none());
}

#[test]
fn a_deadline_closes_between_two_clock_steps() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    a.selected(&id).request_deferred().unwrap();
    let e = a.selected(&id);
    let day = 24 * 3_600_000;
    for millis in [day - CLOCK_STEP, day - 1] {
        a.clock.store(millis, Ordering::SeqCst);
        assert!(e.handoff().unwrap().is_some());
    }
    a.clock.store(day, Ordering::SeqCst);
    assert_eq!(e.handoff().unwrap(), None);
}

#[test]
fn a_screen_drops_an_expired_invitation_before_it_reads_the_stage() {
    let a = Phone::new(1);
    a.step(crate::TrialRemoteAction::Create, &[]);
    assert_eq!(a.open().snapshot(None).unwrap().remote_stage, "plan");
    a.clock.store(24 * 3_600_000, Ordering::SeqCst);
    let e = a.open();
    assert_eq!(e.remote_stage().unwrap(), "expired");
    let screen = e.snapshot(None).unwrap();
    assert!(screen.tasks.is_empty());
    assert_eq!(screen.remote_stage, "");
}
