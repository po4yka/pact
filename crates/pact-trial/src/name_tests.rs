// SPDX-License-Identifier: MPL-2.0

//! The tests of the device name of a card.

use crate::{TrialComparison, TrialError, tests::device};

/// The device name of the test device with the variable `v`.
pub(crate) fn name(v: &str) -> String {
    format!("Phone {}", v.to_uppercase())
}

/// Checks that two devices show the same code, each with the name of the
/// other device.
pub(crate) fn same(x: &TrialComparison, y: &TrialComparison) {
    assert_eq!(
        (x.position, x.total, &x.groups),
        (y.position, y.total, &y.groups)
    );
    assert_ne!(x.device_name, y.device_name);
}

/// Replaces the device name at the end of an offer with a name of the same
/// length in UTF-8 bytes.
fn rename(offer: &[u8], from: &str, to: &str) -> Vec<u8> {
    assert_eq!(from.len(), to.len());
    let start = offer.len().checked_sub(from.len()).unwrap();
    assert_eq!(&offer[start..], from.as_bytes());
    let mut changed = offer[..start].to_vec();
    changed.extend_from_slice(to.as_bytes());
    changed
}

#[test]
fn a_changed_device_name_makes_the_pairing_fail() {
    let a = device(1);
    let b = device(2);
    let ac = a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let code_a = a.compare(rename(&bc, "Phone B", "Phone C")).unwrap();
    let code_b = b.compare(ac).unwrap();
    assert_eq!(code_a.device_name, "Phone C");
    assert_ne!(code_a.groups, code_b.groups);
    let ai = a.introduce().unwrap();
    let bi = b.introduce().unwrap();
    assert_eq!(a.inspect(bi).unwrap_err(), TrialError::Rejected);
    assert_eq!(b.inspect(ai).unwrap_err(), TrialError::Rejected);
    assert!(a.contact().unwrap().is_none());
    assert!(b.contact().unwrap().is_none());
}

#[test]
fn rejects_an_offer_with_a_name_that_is_not_normal() {
    for bad in [
        "Phone\tB",
        "Phone\u{7}B",
        "Pho\u{202e}B",
        " PhoneB",
        "PhoneB ",
        "Phone  ",
    ] {
        let a = device(1);
        let b = device(2);
        a.offer(name("a")).unwrap();
        let bc = b.offer(name("b")).unwrap();
        let changed = rename(&bc, "Phone B", bad);
        assert_eq!(
            a.compare(changed).unwrap_err(),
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
            a.offer(blank.into()).unwrap_err(),
            TrialError::Rejected,
            "{blank:?}"
        );
    }
}

#[test]
fn the_receiver_rejects_a_name_that_shows_as_empty_space() {
    let a = device(1);
    let b = device(2);
    a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let blank = "\u{2800}\u{2800}";
    assert_eq!(
        a.compare(with_name(&bc, &[0x66], blank)).unwrap_err(),
        TrialError::Rejected
    );
}

#[test]
fn an_offer_needs_a_valid_name_and_a_bad_name_does_not_close() {
    let a = device(1);
    assert_eq!(a.offer(" \u{7} ".into()).unwrap_err(), TrialError::Rejected);
    assert_eq!(a.offer(String::new()).unwrap_err(), TrialError::Rejected);
    let offer = a.offer(format!("  {}  ", "x".repeat(80))).unwrap();
    let b = device(2);
    b.offer(name("b")).unwrap();
    assert_eq!(b.compare(offer).unwrap().device_name, "x".repeat(64));
}

/// Replaces the device name "Phone B" at the end of an offer with the CBOR
/// text header `header` and the bytes `name`.
fn with_name(offer: &[u8], header: &[u8], name: &str) -> Vec<u8> {
    let tail = b"\x67Phone B";
    let start = offer.len().checked_sub(tail.len()).unwrap();
    assert_eq!(&offer[start..], tail);
    let mut changed = offer[..start].to_vec();
    changed.extend_from_slice(header);
    changed.extend_from_slice(name.as_bytes());
    changed
}

#[test]
fn the_receiver_limits_the_name_to_64_bytes() {
    let wide = "я".repeat(32);
    assert_eq!(wide.len(), 64);
    let a = device(1);
    let b = device(2);
    a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let code = a.compare(with_name(&bc, &[0x78, 64], &wide)).unwrap();
    assert_eq!(code.device_name, wide);

    let a = device(1);
    let b = device(2);
    a.offer(name("a")).unwrap();
    let bc = b.offer(name("b")).unwrap();
    let long = "a".repeat(65);
    assert_eq!(
        a.compare(with_name(&bc, &[0x78, 65], &long)).unwrap_err(),
        TrialError::Rejected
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
fn an_offer_after_the_lock_is_cancelled_also_with_a_bad_name() {
    let a = device(1);
    a.lock();
    assert_eq!(a.offer(String::new()).unwrap_err(), TrialError::Cancelled);
}
