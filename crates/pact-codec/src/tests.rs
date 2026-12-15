// SPDX-License-Identifier: MPL-2.0

use super::*;

#[test]
fn unsigned_boundaries_have_one_encoding() -> Result<(), ErrorCategory> {
    for value in [
        0,
        23,
        24,
        255,
        256,
        65535,
        65536,
        u64::from(u32::MAX),
        u64::MAX,
    ] {
        let mut writer = Writer::default();
        writer.uint(value)?;
        let bytes = writer.finish();
        let mut reader = Reader::new(&bytes);
        assert_eq!(reader.uint()?, value);
        reader.finish()?;
    }
    for input in [
        &[0x18, 0x17][..],
        &[0x19, 0, 0x18],
        &[0x1a, 0, 0, 1, 0],
        &[0x20],
        &[0xc0, 0],
    ] {
        assert!(Reader::new(input).uint().is_err());
    }
    Ok(())
}

#[test]
fn compound_values_require_exact_definite_lengths_and_full_input() {
    assert!(Reader::new(&[0xb8, 1]).map(1).is_err());
    assert!(Reader::new(&[0x9f, 0xff]).array(0).is_err());
    assert!(Reader::new(&[0x78, 1, b'a']).text(1).is_err());
    assert!(Reader::new(&[0x61, 0xff]).text(1).is_err());
    assert!(Reader::new(&[0x62, b'a', b'b']).text(1).is_err());
    assert!(Reader::new(&[0x58, 1, 0]).fixed::<1>().is_err());
    assert!(Reader::new(&[0]).finish().is_err());
}

#[test]
fn bounded_arrays_require_a_definite_length_in_range() {
    for (input, max, expected) in [
        (&[0x81_u8, 0x01][..], 2, Ok(1)),
        (&[0x82, 0x01, 0x02][..], 2, Ok(2)),
        (&[0x80][..], 2, Err(ErrorCategory::MalformedInput)),
        (
            &[0x83, 0x01, 0x02, 0x03][..],
            2,
            Err(ErrorCategory::MalformedInput),
        ),
        (
            &[0x9F, 0x01, 0xFF][..],
            2,
            Err(ErrorCategory::MalformedInput),
        ),
        (
            &[0x98, 0x01, 0x01][..],
            2,
            Err(ErrorCategory::MalformedInput),
        ),
        (
            &[0xA1, 0x01, 0x01][..],
            2,
            Err(ErrorCategory::MalformedInput),
        ),
    ] {
        assert_eq!(
            Reader::new(input).array_up_to(max),
            expected,
            "{input:02X?}"
        );
    }
}

#[test]
fn byte_strings_are_bounded_and_minimal() -> Result<(), ErrorCategory> {
    for value in [&[][..], &[7; 23], &[7; 24], &[7; 256]] {
        let mut writer = Writer::default();
        writer.bytes(value)?;
        let bytes = writer.finish();
        let mut reader = Reader::new(&bytes);
        assert_eq!(reader.bytes(256)?, value);
        reader.finish()?;
        if let Some(short) = value.len().checked_sub(1) {
            assert!(Reader::new(&bytes).bytes(short).is_err());
        }
    }
    for input in [&[0x58, 1, 7][..], &[0x5f, 0x41, 7, 0xff], &[0x61, 0x61]] {
        assert!(Reader::new(input).bytes(8).is_err());
    }
    Ok(())
}

#[test]
fn null_is_one_byte_and_nothing_else() -> Result<(), ErrorCategory> {
    let mut writer = Writer::default();
    writer.null()?;
    let bytes = writer.finish();
    assert_eq!(bytes, [0xf6]);
    let mut reader = Reader::new(&bytes);
    reader.null()?;
    reader.finish()?;
    for input in [&[0xf7][..], &[0xf4], &[0x40], &[0x00], &[0xf8, 0x16]] {
        assert!(Reader::new(input).null().is_err());
    }
    Ok(())
}

#[test]
fn sensitive_writes_clean_up_on_growth_and_early_return() -> Result<(), ErrorCategory> {
    use std::sync::atomic::{AtomicUsize, Ordering};
    static CLEARED: AtomicUsize = AtomicUsize::new(0);
    fn wipe(bytes: &mut [u8]) {
        if !bytes.is_empty() {
            CLEARED.fetch_add(1, Ordering::Relaxed);
            bytes.fill(0);
        }
    }
    let mut w = Writer::with_cleanup(wipe);
    w.array(2)?;
    w.bytes(&[7; 32])?;
    w.bytes(&[9; 4096])?;
    let original = w.byte_count();
    let bytes = w.finish();
    assert_eq!(bytes.len(), original);
    let mut r = Reader::new(&bytes);
    r.array(2)?;
    assert_eq!(r.bytes(32)?, &[7; 32]);
    assert_eq!(r.bytes(4096)?, &[9; 4096]);
    r.finish()?;
    let count = CLEARED.load(Ordering::Relaxed);
    assert!(count > 0);
    let mut incomplete = Writer::with_cleanup(wipe);
    incomplete.bytes(&[1; 16])?;
    drop(incomplete);
    assert_eq!(CLEARED.load(Ordering::Relaxed), count + 1);
    Ok(())
}
