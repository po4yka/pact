// SPDX-License-Identifier: MPL-2.0

use super::{Device, ExchangeError::Stale, Ordering, compared, paired};
use pact_protocol::binding::Deadline;
use pact_types::UtcTime;
use std::time::Duration;

fn limit_registration(device: &Device) {
    device
        .session
        .run(|s| {
            let now = s.local_time(&device.session)?;
            let end = UtcTime::from_unix_epoch(now.utc.since_unix_epoch() + Duration::from_secs(1));
            s.pairing
                .set_registration_deadline(Deadline::registration(end, now)?);
            Ok(())
        })
        .unwrap();
}

#[test]
fn stale_registration_stops_pairing_and_new_requests() {
    let (a, _b) = compared();
    limit_registration(&a);
    a.utc.fetch_add(1000, Ordering::Release);
    assert_eq!(a.session.pair(), Err(Stale));

    let (a, _b) = paired();
    limit_registration(&a);
    a.clock.fetch_add(1000, Ordering::Release);
    assert_eq!(a.session.request().map(drop), Err(Stale));
    assert_eq!(a.prompts.load(Ordering::Acquire), 0);
}

#[test]
fn registration_expiry_during_authorization_stops_the_second_signature() {
    let (a, _b) = paired();
    limit_registration(&a);
    a.latency.store(1000, Ordering::Release);
    assert_eq!(a.session.request().map(drop), Err(Stale));
    assert_eq!(a.prompts.load(Ordering::Acquire), 1);
}

#[test]
fn registration_must_be_current_at_each_request_handoff() {
    let (a, _b) = paired();
    limit_registration(&a);
    let packet = a.session.request().unwrap();
    a.utc.fetch_add(999, Ordering::Release);
    a.session.handoff(packet.clone()).unwrap();
    a.utc.fetch_add(1, Ordering::Release);
    assert_eq!(a.session.handoff(packet), Err(Stale));
}

#[test]
fn expired_registration_does_not_prompt_to_open_a_reply() {
    let (a, b) = compared();
    limit_registration(&a);
    a.session.pair().unwrap();
    b.session.pair().unwrap();
    let request = a.session.request().unwrap();
    a.session.handoff(request.clone()).unwrap();
    b.session.review(request).unwrap();
    let response = b.session.reply(true).unwrap();
    let presence = a.slots.presence.load(Ordering::Acquire);
    a.clock.fetch_add(1000, Ordering::Release);
    assert_eq!(a.session.accept(response), Err(Stale));
    assert_eq!(a.slots.presence.load(Ordering::Acquire), presence);
}
