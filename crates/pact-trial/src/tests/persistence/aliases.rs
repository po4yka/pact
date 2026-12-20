// SPDX-License-Identifier: MPL-2.0

use super::{Phone, TrialIntent, TrialStore};

#[test]
fn a_private_label_survives_reopen_and_never_replaces_the_signed_name() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let before = a.open().contacts().unwrap().remove(0);
    let label = "Иван · работа";
    a.open()
        .set_contact_alias(id.clone(), Some(label.into()))
        .unwrap();
    let exchange = a.selected(&id);
    let mut after = exchange.contact().unwrap().unwrap();
    assert!(!format!("{after:?}").contains(label));
    assert_eq!(after.local_alias.take().as_deref(), Some(label));
    assert_eq!(before, after);
    assert_eq!(b.open().contacts().unwrap()[0].local_alias, None);
    let packet = exchange.request(TrialIntent::ContactCheck).unwrap();
    let reopened = a.open();
    reopened.set_contact_alias(id.clone(), None).unwrap();
    let restored = a.open().select(id).unwrap();
    assert_eq!(restored.contact, before);
    assert_eq!(restored.outgoing, Some(packet));
}

#[test]
fn reject_ambiguous_names_unknown_pins_and_stale_writers() {
    let (a, b) = (Phone::new(1), Phone::new(2));
    let id = a.link(&b).unwrap();
    let stale = a.open();
    a.open()
        .set_contact_alias(id.clone(), Some("Б".repeat(32)))
        .unwrap();
    let saved = a.store.load().unwrap();
    assert!(stale.set_contact_alias(id.clone(), None).is_err());
    for invalid in [
        String::new(),
        "Б".repeat(33),
        "a\nb".into(),
        "\u{202e}".into(),
        "  ".into(),
    ] {
        assert!(
            a.open()
                .set_contact_alias(id.clone(), Some(invalid))
                .is_err()
        );
    }
    assert!(a.open().set_contact_alias(vec![0; 32], None).is_err());
    assert_eq!(a.store.load().unwrap(), saved);
    a.open().revoke(id.clone()).unwrap();
    assert!(
        a.open()
            .set_contact_alias(id, Some("Reused".into()))
            .is_err()
    );
}

#[test]
fn revocation_removes_only_the_inaccessible_private_label() {
    let (a, b, c) = (Phone::new(1), Phone::new(2), Phone::new(3));
    let first = a.link(&b).unwrap();
    let second = a.link(&c).unwrap();
    let book = a.open();
    book.set_contact_alias(first.clone(), Some("Old alias".into()))
        .unwrap();
    book.set_contact_alias(second.clone(), Some("Work".into()))
        .unwrap();
    book.revoke(first.clone()).unwrap();
    let saved =
        crate::journal::Journal::read(zeroize::Zeroizing::new(a.store.load().unwrap())).unwrap();
    assert!(!saved.aliases.contains_key(first.as_slice()));
    assert_eq!(
        saved.aliases.get(second.as_slice()).map(String::as_str),
        Some("Work")
    );
    assert!(a.open().select(first).is_err());
}
