// SPDX-License-Identifier: MPL-2.0

//! The tests of the device name of a card.

use crate::{
    TrialError, TrialPairingChoice::NewContact, identity::Card, tests::device, tests::signer,
};
use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_protocol::pairing::Commitment;

/// The device name of the test device with the variable `v`.
pub(crate) fn name(v: &str) -> String {
    format!("Phone {}", v.to_uppercase())
}

/// Replaces the device name at the end of a card with a name of the same
/// length in UTF-8 bytes.
fn rename(card: &[u8], from: &str, to: &str) -> Vec<u8> {
    assert_eq!(from.len(), to.len());
    let start = card.len().checked_sub(from.len()).unwrap();
    assert_eq!(&card[start..], from.as_bytes());
    let mut changed = card[..start].to_vec();
    changed.extend_from_slice(to.as_bytes());
    changed
}

/// The card of a device with the name "Phone B".
fn card() -> Vec<u8> {
    let b = device(2);
    b.create_identity(name("b"));
    b.run(|s| Ok(s.journal.profile.as_ref().unwrap().card.clone()))
        .unwrap()
}

/// Changes the name "Phone A" in the first code of a pairing. The new
/// commitment is correct, as an attacker between the phones makes it.
fn forged(packet: &[u8], name: &str) -> Vec<u8> {
    let mut r = Reader::new(packet);
    r.array(7).unwrap();
    r.require(1).unwrap();
    let mut commitment = Commitment::decode(r.bytes(256).unwrap()).unwrap();
    let mut offer = r.bytes(8192).unwrap().to_vec();
    let bundle = r.bytes(8192).unwrap().to_vec();
    r.null().unwrap();
    let state = r.bytes(8192).unwrap().to_vec();
    let policy = r.bytes(8192).unwrap().to_vec();
    let encoded = |text: &str| {
        let mut w = Writer::default();
        w.text(text).unwrap();
        w.finish()
    };
    let (old, new) = (encoded("Phone A"), encoded(name));
    let start = offer.windows(old.len()).position(|part| part == old);
    let start = start.unwrap();
    let end = start.checked_add(old.len()).unwrap();
    offer.splice(start..end, new);
    commitment.offer_hash = digest(&offer);
    let mut w = Writer::default();
    w.array(7).unwrap();
    w.uint(1).unwrap();
    w.bytes(&commitment.encode().unwrap()).unwrap();
    w.bytes(&offer).unwrap();
    w.bytes(&bundle).unwrap();
    w.null().unwrap();
    w.bytes(&state).unwrap();
    w.bytes(&policy).unwrap();
    w.finish()
}

#[test]
fn a_changed_device_name_makes_the_pairing_fail() {
    let (a, b) = (device(1), device(2));
    let first = a.start_pairing(name("a"), NewContact).unwrap();
    let changed = forged(&first.packet, "Phone C");
    let second = b.join_pairing(name("b"), NewContact, changed).unwrap();
    assert_eq!(second.peer_name.as_deref(), Some("Phone C"));
    assert!(!second.peer_verified);
    let review = a.receive_pairing(second.packet).unwrap();
    assert_eq!(review.peer_name.as_deref(), Some("Phone B"));
    let third = a.confirm_pairing(signer(1)).unwrap();
    assert_eq!(
        b.receive_pairing(third.packet).unwrap_err(),
        TrialError::Rejected
    );
    assert!(a.contact().unwrap().is_none());
    assert!(b.contact().unwrap().is_none());
}

#[test]
fn rejects_a_card_with_a_name_that_is_not_normal() {
    let card = card();
    assert!(Card::read(&card).is_ok());
    for bad in [
        "Phone\tB",
        "Phone\u{7}B",
        "Pho\u{202e}B",
        " PhoneB",
        "PhoneB ",
        "Phone  ",
    ] {
        let changed = rename(&card, "Phone B", bad);
        assert_eq!(
            Card::read(&changed).err(),
            Some(TrialError::Rejected),
            "{bad:?}"
        );
    }
}

#[test]
fn rejects_a_first_code_with_a_name_that_is_not_normal() {
    let long = "a".repeat(65);
    for bad in [" PhoneA", "PhoneA ", "Phone  A", long.as_str()] {
        let (a, b) = (device(1), device(2));
        let first = a.start_pairing(name("a"), NewContact).unwrap();
        let changed = forged(&first.packet, bad);
        assert_eq!(
            b.join_pairing(name("b"), NewContact, changed).unwrap_err(),
            TrialError::Rejected,
            "{bad:?}"
        );
    }
}

#[test]
fn the_device_name_is_normalized_and_limited() {
    use crate::trial_device_name as normal;
    assert_eq!(
        normal("  Anna's \t Pixel\n9  ".into()).as_deref(),
        Some("Anna's Pixel 9")
    );
    assert_eq!(
        normal("Телефон Анны".into()).as_deref(),
        Some("Телефон Анны")
    );
    assert_eq!(normal(" \t\n".into()), None);
    assert_eq!(normal(String::new()), None);
    assert_eq!(normal("Pixel\u{0}9".into()), None);
    assert_eq!(normal("Pixel\u{200b}9".into()), None);
    assert_eq!(normal("Pixel \u{202e}9".into()), None);
    let long = "a".repeat(70);
    assert_eq!(normal(long).map(|n| n.len()), Some(64));
    let wide = format!("{}я", "a".repeat(63));
    assert_eq!(normal(wide).as_deref(), Some("a".repeat(63).as_str()));
    let words = format!("{} b", "a".repeat(63));
    assert_eq!(normal(words).as_deref(), Some("a".repeat(63).as_str()));
}

/// Names that show as empty space. U+2800, U+16FE4, and U+1D159 are blank
/// characters of a visible category, and the other characters are invisible.
const BLANK_NAMES: [&str; 16] = [
    "\u{2800}",
    "\u{2800}\u{2800}",
    " \u{2800} ",
    "\u{3000}\u{2800}\t",
    "\u{2800}\u{200d}",
    "\u{16FE4}",
    " \u{1D159} ",
    "\u{200c}\u{200d}",
    "\u{3164}",
    "\u{115f}\u{1160}",
    "\u{ffa0}",
    "\u{200b}",
    "\u{2060}",
    "\u{feff}",
    "\u{ad}",
    "\u{180e}",
];

#[test]
fn a_name_that_shows_as_empty_space_is_blank() {
    for blank in BLANK_NAMES {
        assert_eq!(crate::trial_device_name(blank.into()), None, "{blank:?}");
        let a = device(1);
        assert_eq!(
            a.start_pairing(blank.into(), NewContact).unwrap_err(),
            TrialError::Rejected,
            "{blank:?}"
        );
    }
}

#[test]
fn the_receiver_rejects_a_name_that_shows_as_empty_space() {
    let blank = "\u{2800}\u{2800}";
    assert_eq!(
        Card::read(&with_name(&card(), &[0x66], blank)).err(),
        Some(TrialError::Rejected)
    );
}

#[test]
fn a_pairing_needs_a_valid_name_and_a_bad_name_does_not_close() {
    let (a, b) = (device(1), device(2));
    for bad in [" \u{7} ", ""] {
        assert_eq!(
            a.start_pairing(bad.into(), NewContact).unwrap_err(),
            TrialError::Rejected
        );
        assert_eq!(
            a.join_pairing(bad.into(), NewContact, vec![0]).unwrap_err(),
            TrialError::Rejected
        );
    }
    let long = format!("  {}  ", "x".repeat(80));
    let first = a.start_pairing(long, NewContact).unwrap();
    let second = b.join_pairing(name("b"), NewContact, first.packet).unwrap();
    assert_eq!(second.peer_name, Some("x".repeat(64)));
}

/// Replaces the device name "Phone B" at the end of a card with the CBOR
/// text header `header` and the bytes `name`.
fn with_name(card: &[u8], header: &[u8], name: &str) -> Vec<u8> {
    let tail = b"\x67Phone B";
    let start = card.len().checked_sub(tail.len()).unwrap();
    assert_eq!(&card[start..], tail);
    let mut changed = card[..start].to_vec();
    changed.extend_from_slice(header);
    changed.extend_from_slice(name.as_bytes());
    changed
}

#[test]
fn the_receiver_limits_the_name_to_64_bytes() {
    let wide = "я".repeat(32);
    assert_eq!(wide.len(), 64);
    let card = card();
    let changed = Card::read(&with_name(&card, &[0x78, 64], &wide)).unwrap();
    assert_eq!(changed.name.as_str(), wide);
    let long = "a".repeat(65);
    assert_eq!(
        Card::read(&with_name(&card, &[0x78, 65], &long)).err(),
        Some(TrialError::Rejected)
    );
}

#[test]
fn a_cut_drops_a_joiner_at_the_end() {
    let name = format!("{}\u{1f468}\u{200d}\u{1f469}", "a".repeat(57));
    assert_eq!(
        crate::trial_device_name(name).as_deref(),
        Some(format!("{}\u{1f468}", "a".repeat(57)).as_str())
    );
}

#[test]
fn a_pairing_after_the_lock_is_cancelled_also_with_a_bad_name() {
    let a = device(1);
    a.lock();
    assert_eq!(
        a.start_pairing(String::new(), NewContact).unwrap_err(),
        TrialError::Cancelled
    );
}
