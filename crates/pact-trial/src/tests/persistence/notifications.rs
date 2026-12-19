// SPDX-License-Identifier: MPL-2.0

use super::{Ordering, Phone, TrialIntent};

#[test]
fn only_the_opposite_device_of_this_pair_can_use_the_invitation() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let id = a.link(&b).unwrap();
    let other = a.link(&c).unwrap();
    let receiver = b.open();
    let invite = receiver.notification_invitation(id.clone()).unwrap();
    assert_eq!(invite.tag.len(), 64);
    assert_ne!(
        invite.tag,
        receiver.notification_invitation(id.clone()).unwrap().tag
    );
    assert_eq!(
        receiver
            .notification_tag(id.clone(), invite.code.clone(), None)
            .unwrap(),
        None
    );
    let sender = a.open();
    assert_eq!(
        sender
            .notification_tag(other, invite.code.clone(), None)
            .unwrap(),
        None
    );
    for bad in [
        invite.code.to_uppercase(),
        format!("{}0", invite.code),
        "pact-alert1:".into(),
    ] {
        assert_eq!(
            sender.notification_tag(id.clone(), bad, None).unwrap(),
            None
        );
    }
    assert_eq!(
        sender
            .notification_tag(id.clone(), invite.code.clone(), None)
            .unwrap(),
        Some(invite.tag)
    );
    sender.revoke(id.clone()).unwrap();
    assert_eq!(
        sender
            .notification_tag(id.clone(), invite.code, None)
            .unwrap(),
        None
    );
    assert!(sender.notification_invitation(id).is_err());
}

#[test]
fn an_alert_requires_the_same_pending_request_after_an_async_return() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let invite = b.open().notification_invitation(id.clone()).unwrap();
    let sender = a.selected(&id);
    let packet = sender.request(TrialIntent::ContactCheck).unwrap();
    let check = |bytes| sender.notification_tag(id.clone(), invite.code.clone(), Some(bytes));
    assert_eq!(check(Vec::new()).unwrap(), None);
    assert_eq!(check(packet.clone()).unwrap(), Some(invite.tag.clone()));
    sender.cancel_pending().unwrap();
    assert_eq!(check(packet).unwrap(), None);
    let next = sender.request(TrialIntent::ContactCheck).unwrap();
    a.clock.store(301_000, Ordering::SeqCst);
    assert_eq!(check(next.clone()).unwrap(), None);
    sender.lock();
    assert!(check(next).is_err());
}
