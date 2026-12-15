// SPDX-License-Identifier: MPL-2.0

use super::*;

fn direct() -> (Device, Device) {
    let b = device(1);
    let d = device(2);
    let c = device(3);
    b.session.admission_start(Role::Broker).unwrap();
    c.session.admission_start(Role::Contact).unwrap();
    compare(&b, &c);
    d.session.admission_start(Role::Device).unwrap();
    compare(&b, &d);
    receive(&b, &packet(&d));
    receive(&c, &allow(&b, Action::Admit));
    receive(&b, &allow(&c, Action::Consent));
    receive(&d, &packet(&b));
    receive(&b, &packet(&d));
    receive(&c, &packet(&b));
    receive(&d, &packet(&c));
    let a = allow(&d, Action::Challenge);
    let z = allow(&c, Action::Challenge);
    receive(&d, &z);
    receive(&c, &a);
    let ad = packet(&d);
    let ac = packet(&c);
    receive(&c, &ad);
    receive(&d, &ac);
    (d, c)
}

#[test]
fn signed_decline_survives_resume_and_exact_redelivery() {
    let (mut d, mut c) = direct();
    assert_eq!(
        d.session.admission_submit(Action::Decline, vec![]).err(),
        Some(ExchangeError::Stale)
    );
    let request = allow(&d, Action::Verify);
    let review = receive(&c, &request);
    assert!(review.actions.contains(&Action::Verify));
    assert!(review.actions.contains(&Action::Decline));
    let expiry = d.utc.load(Ordering::Acquire) / 1000 + 300;
    assert_eq!(review.deadline_seconds, Some(expiry));
    restart(&mut c, 3);
    let restored = c.session.admission_resume().unwrap();
    assert!(restored.actions.contains(&Action::Decline));
    assert_eq!(restored.deadline_seconds, Some(expiry));
    let signed = apply(&c, Action::Decline, &[]);
    assert_eq!(signed.step, "You signed a decline for D2.");
    let answer = packet(&c);
    let prompts = c.prompts.load(Ordering::Acquire);
    restart(&mut c, 3);
    assert_eq!(c.session.admission_resume().unwrap().step, signed.step);
    assert_eq!(
        c.session.admission_submit(Action::Verify, vec![]).err(),
        Some(ExchangeError::Stale)
    );
    apply(&c, Action::Retry, &request);
    assert_eq!(packet(&c), answer);
    assert_eq!(c.prompts.load(Ordering::Acquire), prompts);
    let result = receive(&d, &answer);
    assert_eq!(
        result.step,
        "Carol declined the test contact check. Both signatures verified."
    );
    assert!(!result.actions.contains(&Action::Resend));
    restart(&mut d, 2);
    assert_eq!(d.session.admission_resume().unwrap().step, result.step);
    assert_eq!(receive(&d, &answer).step, result.step);
}

#[test]
fn review_keeps_the_first_observation_after_restart_even_if_utc_stops() {
    let (d, mut c) = direct();
    let ask = allow(&d, Action::Verify);
    c.utc.fetch_add(295_000, Ordering::Release);
    receive(&c, &ask);
    c.clock.fetch_add(4_999, Ordering::Release);
    restart(&mut c, 3);
    c.session.admission_resume().unwrap();
    receive(&c, &ask);
    let prompts = c.prompts.load(Ordering::Acquire);
    c.clock.fetch_add(1, Ordering::Release);
    assert_eq!(
        c.session.admission_submit(Action::Verify, vec![]).err(),
        Some(ExchangeError::Stale)
    );
    assert_eq!(c.prompts.load(Ordering::Acquire), prompts);
    assert!(c.session.admission_packet().is_err());
}

#[test]
fn expiry_during_the_first_signature_stops_the_second_prompt() {
    let (d, c) = direct();
    let ask = allow(&d, Action::Verify);
    c.utc.fetch_add(295_000, Ordering::Release);
    receive(&c, &ask);
    let prompts = c.prompts.load(Ordering::Acquire);
    c.latency.store(6_000, Ordering::Release);
    assert_eq!(
        c.session.admission_submit(Action::Verify, vec![]).err(),
        Some(ExchangeError::Stale)
    );
    assert_eq!(c.prompts.load(Ordering::Acquire), prompts + 1);
    assert!(c.session.admission_packet().is_err());
}

#[test]
fn a_signed_reply_cannot_leave_after_expiry_or_return_after_a_clock_rollback() {
    let (d, mut c) = direct();
    let ask = allow(&d, Action::Verify);
    receive(&c, &ask);
    let answer = allow(&c, Action::Verify);
    c.utc.fetch_add(299_999, Ordering::Release);
    apply(&c, Action::Retry, &ask);
    assert_eq!(packet(&c), answer);
    c.utc.fetch_add(1, Ordering::Release);
    assert_eq!(
        c.session.admission_handoff(answer),
        Err(ExchangeError::Stale)
    );
    c.utc.fetch_sub(1, Ordering::Release);
    assert!(c.session.admission_packet().is_err());
    for action in [Action::Receive, Action::Retry] {
        assert!(c.session.admission_submit(action, ask.clone()).is_err());
    }
    restart(&mut c, 3);
    assert!(c.session.admission_resume().is_err());
    c.session.admission_cancel().unwrap();
}

#[test]
fn the_sender_cannot_resend_or_accept_after_the_shortened_window() {
    let (mut d, c) = direct();
    let ask = allow(&d, Action::Verify);
    receive(&c, &ask);
    let answer = allow(&c, Action::Verify);
    d.utc.fetch_add(299_999, Ordering::Release);
    assert_eq!(packet(&d), ask);
    restart(&mut d, 2);
    d.session.admission_resume().unwrap();
    d.clock.fetch_add(1, Ordering::Release);
    assert!(d.session.admission_submit(Action::Receive, answer).is_err());
    assert_eq!(
        d.session.admission_submit(Action::Resend, vec![]).err(),
        Some(ExchangeError::Stale)
    );
    assert!(d.session.admission_packet().is_err());
    assert!(d.session.admission_handoff(ask).is_err());
}

#[test]
fn missing_time_or_a_backward_reading_blocks_export() {
    let (d, mut c) = direct();
    let ask = allow(&d, Action::Verify);
    receive(&c, &ask);
    let answer = allow(&c, Action::Verify);
    d.utc.store(u64::MAX, Ordering::Release);
    assert_eq!(
        d.session.admission_handoff(ask),
        Err(ExchangeError::Unavailable)
    );
    c.utc.fetch_add(2, Ordering::Release);
    assert_eq!(packet(&c), answer);
    restart(&mut c, 3);
    c.utc.fetch_sub(1, Ordering::Release);
    assert_eq!(
        c.session.admission_resume().err(),
        Some(ExchangeError::Stale)
    );
    c.utc.fetch_add(1, Ordering::Release);
    assert!(c.session.admission_resume().is_err());
}

#[test]
fn ordinary_contact_checks_also_charge_time_after_review_and_signing() {
    let (a, b) = paired();
    let req = a.session.request().unwrap();
    a.session.handoff(req.clone()).unwrap();
    b.utc.fetch_add(295_000, Ordering::Release);
    b.session.review(req).unwrap();
    b.clock.fetch_add(6_000, Ordering::Release);
    assert_eq!(b.session.reply(true), Err(ExchangeError::Stale));
    let (a, b) = paired();
    let req = a.session.request().unwrap();
    a.session.handoff(req.clone()).unwrap();
    b.session.review(req).unwrap();
    let ok = b.session.reply(true).unwrap();
    b.utc.fetch_add(301_000, Ordering::Release);
    assert_eq!(b.session.handoff(ok), Err(ExchangeError::Stale));
}

#[test]
fn cancellation_during_handoff_never_releases_the_previous_generation() {
    let (mut d, _c) = direct();
    let ask = allow(&d, Action::Verify);
    let old = d.session.vault.recipient_public().unwrap().0;
    *d.cancel_on_clock.lock().unwrap() = Arc::downgrade(&d.session);
    assert_eq!(
        d.session.admission_handoff(ask.clone()),
        Err(ExchangeError::Cancelled)
    );
    *d.cancel_on_clock.lock().unwrap() = Weak::new();
    restart(&mut d, 2);
    d.session.admission_start(Role::Device).unwrap();
    assert!(d.session.vault.recipient_public().unwrap().0 > old);
    assert!(d.session.admission_handoff(ask).is_err());
    assert!(!packet(&d).is_empty());
}

#[test]
fn handoff_keeps_the_last_clock_sample() {
    let (d, c) = direct();
    let ask = allow(&d, Action::Verify);
    receive(&c, &ask);
    let answer = allow(&c, Action::Verify);
    let start = c.utc.load(Ordering::Acquire);
    CLOCK_READS.with(|q| q.borrow_mut().extend([start + 290_000, start + 299_000]));
    c.session.admission_handoff(answer.clone()).unwrap();
    CLOCK_READS.with(|q| assert!(q.borrow().is_empty()));
    c.clock.fetch_add(2_000, Ordering::Release);
    c.utc.store(start + 291_000, Ordering::Release);
    assert_eq!(
        c.session.admission_handoff(answer),
        Err(ExchangeError::Stale)
    );
}

#[test]
fn restart_keeps_the_shortest_window_even_if_the_last_utc_reading_stays_fixed() {
    let (mut d, _c) = direct();
    let ask = allow(&d, Action::Verify);
    let start = d.utc.load(Ordering::Acquire);
    CLOCK_READS.with(|q| q.borrow_mut().extend([start + 290_000, start + 299_000]));
    d.session.admission_handoff(ask).unwrap();
    CLOCK_READS.with(|q| assert!(q.borrow().is_empty()));
    d.clock.fetch_add(1_000, Ordering::Release);
    d.utc.store(start + 299_000, Ordering::Release);
    restart(&mut d, 2);
    assert_eq!(
        d.session.admission_resume().err(),
        Some(ExchangeError::Stale)
    );
}
