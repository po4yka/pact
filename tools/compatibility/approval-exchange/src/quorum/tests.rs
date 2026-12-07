// SPDX-License-Identifier: MPL-2.0

use super::*;
use crate::tests::{Device, device};
use QuorumResult::{Applied, Conflict, Duplicate};
use QuorumScope::{Identity, Relationship};

const ROLES: [QuorumRole; 4] = [Collector, Voter, Relay, ReaderRole];

fn setup(scope: QuorumScope, circle: bool) -> [Device; 4] {
    let devices = ROLES.map(|role| device(role as u8 + 1));
    let mut files = ROLES.map(|r| {
        devices[r as usize]
            .session
            .quorum_start(r, scope, circle)
            .unwrap()
    });
    for first in [true, false] {
        let codes = ROLES.map(|me| {
            let e = &devices[me as usize].session;
            let mut code = None;
            for (i, f) in files.iter().enumerate() {
                if i == me as usize {
                    continue;
                }
                assert!(code.is_none());
                code = if first {
                    e.quorum_card(f.clone())
                } else {
                    e.quorum_intro(f.clone())
                }
                .unwrap();
            }
            code.unwrap()
        });
        assert!(codes.iter().all(|c| c == &codes[0]));
        if first {
            files = ROLES.map(|r| devices[r as usize].session.quorum_introduce().unwrap());
        }
    }
    for d in &devices {
        assert!(
            d.session
                .quorum_confirm()
                .unwrap()
                .contains("Remove test approval")
        );
    }
    devices
}

fn export(from: &Device, to: QuorumRole) -> Vec<u8> {
    let bytes = from.session.quorum_send(to).unwrap();
    from.session.quorum_handoff(bytes.clone()).unwrap();
    bytes
}

fn voted(scope: QuorumScope, circle: bool) -> [Device; 4] {
    let devices = setup(scope, circle);
    let [a, b, _, _] = &devices;
    assert!(a.session.quorum_vote().unwrap().is_none());
    let vote = b.session.quorum_vote().unwrap().unwrap();
    b.session.quorum_handoff(vote.clone()).unwrap();
    assert_eq!(a.session.quorum_collect(vote.clone()), Ok(Applied));
    assert_eq!(a.session.quorum_collect(vote), Ok(Duplicate));
    devices
}

fn in_trial<T>(d: &Device, f: impl FnOnce(&Trial) -> T) -> T {
    d.session
        .run_session(|s| Ok(f(s.quorum.as_ref().unwrap())))
        .unwrap()
}

fn clear(d: &Device) -> Zeroizing<Vec<u8>> {
    in_trial(d, |q| q.accepted.as_ref().unwrap().envelope.clone())
}

#[test]
fn forwards_exact_accepted_bytes_in_new_hpke_and_deduplicates_reordered_votes() {
    let [a, b, c, d] = voted(Identity, true);
    assert_eq!(b.session.quorum_apply(export(&a, Voter)), Ok(Applied));
    let incoming = export(&a, Relay);
    assert_eq!(c.session.quorum_apply(incoming.clone()), Ok(Applied));
    assert_eq!(c.session.quorum_apply(incoming.clone()), Ok(Duplicate));
    let original = clear(&a);
    let mut envelope = Envelope::read(&original, 2).unwrap();
    envelope.votes.reverse();
    assert_eq!(
        c.session
            .quorum_apply(seal(&a, Relay, &envelope.encode().unwrap())),
        Ok(Duplicate)
    );
    let outgoing = export(&c, ReaderRole);
    assert_ne!(outgoing, incoming);
    assert_eq!(d.session.quorum_apply(outgoing), Ok(Applied));
    assert_eq!(original, clear(&d));
}

fn seal(from: &Device, to: QuorumRole, clear: &[u8]) -> Vec<u8> {
    in_trial(from, |q| {
        let route = q.roster.route(q.roster.role, to).unwrap();
        capsule::seal(&q.roster.card(to).unwrap().encryption, &route, clear).unwrap()
    })
}

#[test]
fn forwarding_requires_identity_scope_and_a_local_common_circle() {
    for (scope, circle) in [(Relationship, true), (Identity, false)] {
        let [a, _, c, _] = voted(scope, circle);
        assert_eq!(c.session.quorum_apply(export(&a, Relay)), Ok(Applied));
        assert_eq!(c.session.quorum_send(ReaderRole), Err(Rejected));
    }
}

fn manifest(d: &Device) -> Vec<u8> {
    rusqlite::Connection::open(d.path.join("vault.sqlite3"))
        .unwrap()
        .query_row("SELECT sealed FROM bootstrap", [], |r| r.get(0))
        .unwrap()
}

fn sign_event(d: &Device, event: &Event) -> Zeroizing<Vec<u8>> {
    in_trial(d, |q| {
        let role = q.roster.role;
        let tbs = event.object(&q.roster, q.pins().unwrap(), role).unwrap();
        management::endorse(&d.session, q.roster.card(role).unwrap(), &tbs).unwrap()
    })
}

#[test]
fn a_valid_fork_suspends_exports_and_survives_vault_reopen() {
    let [a, b, c, _] = voted(Identity, true);
    let packet = export(&a, Relay);
    let initial = manifest(&c);
    assert_eq!(c.session.quorum_apply(packet.clone()), Ok(Applied));
    let committed = manifest(&c);
    assert_ne!(committed, initial);
    assert_eq!(c.session.quorum_apply(packet), Ok(Duplicate));
    assert_eq!(committed, manifest(&c));
    let pending = c.session.quorum_send(ReaderRole).unwrap();
    let (pins, hash) = in_trial(&c, |q| {
        (*q.pins().unwrap(), q.accepted.as_ref().unwrap().event)
    });
    let fork = Event::new(&pins, Identity, [7; 32]).unwrap();
    let first = sign_event(&a, &fork);
    let second = sign_event(&b, &fork);
    let body = Envelope {
        body: &fork.body,
        votes: vec![
            capsule::parse(&first).unwrap(),
            capsule::parse(&second).unwrap(),
        ],
    }
    .encode()
    .unwrap();
    assert_eq!(c.session.quorum_apply(seal(&a, Relay, &body)), Ok(Conflict));
    let conflicted = manifest(&c);
    assert_ne!(committed, conflicted);
    assert_eq!(c.session.quorum_handoff(pending), Err(Stale));
    let v = c.reopen();
    assert!(v.apply_trial_event(&pins, hash).unwrap() == TrialResult::Conflict);
    assert_eq!(conflicted, manifest(&c));
    let disk = std::fs::read(c.path.join("vault.sqlite3")).unwrap();
    assert!(
        !disk
            .windows(64)
            .any(|bytes| bytes == hash || bytes == fork.hash || bytes == pins.policy.as_bytes())
    );
}

#[test]
fn only_two_matching_authorized_votes_can_change_the_manifest() {
    let [a, _, c, d] = voted(Identity, true);
    let before = manifest(&c);
    let original = clear(&a);
    let valid = in_trial(&a, |q| q.proposed().unwrap());
    let outsider = sign_event(&d, &valid);
    let other = in_trial(&a, |q| {
        Event::new(q.pins().unwrap(), Identity, [9; 32]).unwrap()
    });
    let mixed = sign_event(&a, &other);
    for i in 0..9 {
        let mut env = Envelope::read(&original, 2).unwrap();
        let mut altered = env.body.to_vec();
        let mut bad_pq = env.votes[1].quantum.to_vec();
        match i {
            0 => {
                env.votes.pop();
            }
            1 => env.votes[1] = Envelope::read(&original, 2).unwrap().votes.remove(0),
            2 => env.votes[1] = capsule::parse(&outsider).unwrap(),
            3 => env.votes[0] = capsule::parse(&mixed).unwrap(),
            4 => env.votes[0].classic = &[0; 64],
            5 => {
                bad_pq[30] ^= 1;
                env.votes[1].quantum = &bad_pq;
            }
            6 => {
                altered[10] ^= 1;
                env.body = &altered;
            }
            7 => {
                *altered.last_mut().unwrap() = 0x80;
                env.body = &altered;
            }
            _ => {
                altered.push(0);
                env.body = &altered;
            }
        }
        let packet = seal(&a, Relay, &env.encode().unwrap());
        let verdict = c
            .session
            .run_session(|s| Ok(s.quorum.as_mut().unwrap().apply(&c.session, &packet)))
            .unwrap();
        assert_eq!(verdict, Err(Rejected));
        assert_eq!(manifest(&c), before);
    }
    let mut excessive = original.clone();
    excessive.push(0);
    assert_eq!(
        c.session.quorum_apply(seal(&a, Relay, &excessive)),
        Err(Rejected)
    );
    assert_eq!(manifest(&c), before);
}

#[test]
fn a_vote_cannot_apply_alone_and_the_relay_cannot_vote() {
    let [a, b, c, d] = setup(Identity, true);
    let vote = b.session.quorum_vote().unwrap().unwrap();
    b.session.quorum_handoff(vote.clone()).unwrap();
    assert_eq!(a.session.quorum_collect(vote), Err(Stale));
    assert_eq!(c.session.quorum_vote(), Err(Rejected));
    assert_eq!(d.session.offer(), Err(Stale));
    assert_eq!(b.session.quorum_vote(), Err(Stale));
}

#[test]
fn stale_packets_and_role_reuse_are_rejected() {
    let [a, _, _, _] = voted(Identity, true);
    let packet = export(&a, Relay);
    let [_, _, c, _] = setup(Identity, true);
    assert_eq!(c.session.quorum_apply(packet), Err(Rejected));
    let d = device(4);
    let mut card = d.session.quorum_start(Relay, Identity, true).unwrap();
    card[1] = Voter as u8;
    assert_eq!(d.session.quorum_card(card), Err(Rejected));
}

#[test]
fn handoff_needs_exact_committed_bytes_and_a_live_session() {
    let [a, _, c, _] = voted(Identity, true);
    let sent = export(&a, Relay);
    assert_eq!(c.session.quorum_apply(sent.clone()), Ok(Applied));
    let pending = c.session.quorum_send(ReaderRole).unwrap();
    c.session.vault.lock().unwrap();
    assert_eq!(
        c.session.quorum_handoff(pending),
        Err(crate::ExchangeError::Cancelled)
    );
    a.session.quorum_send(Voter).unwrap();
    assert_eq!(a.session.quorum_handoff(sent), Err(Stale));
}

#[test]
fn repeat_export_returns_committed_bytes_per_destination() {
    let [a, _, _, _] = voted(Identity, true);
    let packet = export(&a, Relay);
    export(&a, Voter);
    assert!(packet == export(&a, Relay));
    rusqlite::Connection::open(a.path.join("session.sqlite"))
        .unwrap()
        .execute("DELETE FROM messages", [])
        .unwrap();
    assert_eq!(
        a.session.quorum_send(Relay),
        Err(crate::ExchangeError::Storage)
    );
}

#[test]
fn aborted_vote_has_no_export_and_cannot_be_signed_twice() {
    let [_, b, _, _] = setup(Identity, true);
    let (pins, hash) = in_trial(&b, |q| (*q.pins().unwrap(), q.proposed().unwrap().hash));
    b.interrupt_signing();
    assert_eq!(
        b.session.quorum_vote(),
        Err(crate::ExchangeError::Cancelled)
    );
    let reopened = b.reopen();
    assert_eq!(
        reopened.reserve_trial_vote(&pins, hash),
        Err(pact_types::ErrorCategory::StaleState)
    );
    let count: i32 = rusqlite::Connection::open(b.path.join("session.sqlite"))
        .unwrap()
        .query_row("SELECT COUNT(*) FROM messages", [], |r| r.get(0))
        .unwrap();
    assert_eq!(count, 0);
}

#[test]
fn duplicate_after_reopen_cannot_repin_or_apply_to_a_fresh_generation() {
    let [a, _, _, _] = voted(Identity, true);
    let (generation, pins, hash) = in_trial(&a, |q| {
        (
            q.roster.generation,
            *q.pins().unwrap(),
            q.accepted.as_ref().unwrap().event,
        )
    });
    let reopened = a.reopen();
    let before = manifest(&a);
    assert!(reopened.apply_trial_event(&pins, hash).unwrap() == TrialResult::Duplicate);
    assert_eq!(before, manifest(&a));
    assert!(reopened.pin_quorum(generation, pins, &[]).is_err());
    drop(reopened);
    let reopened = a.reopen();
    reopened.rotate_recipient().unwrap();
    assert!(reopened.apply_trial_event(&pins, hash).is_err());
}
