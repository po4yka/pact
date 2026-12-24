// SPDX-License-Identifier: MPL-2.0

use super::*;

#[test]
fn both_gatt_directions_keep_exact_bytes_and_bind_the_qr_secret() -> Result<(), ErrorCategory> {
    for (bytes, mtu) in [(1, 9), (17, 20), (FILE_LIMIT, 188), (353, 512)] {
        let key = portable::generate()?;
        let peer = portable::parse(portable::present(&key)?)?;
        let file = vec![42; bytes];
        let sealed = seal(&key, &file)?;
        let mut partial = Vec::new();
        let mut total = 0;
        while partial.len() < sealed.len() {
            let offset = u32::try_from(partial.len()).map_err(|_| MalformedInput)?;
            let part = frame(&sealed, offset, mtu)?;
            assert!(part.len() <= 188);
            total = append(&mut partial, &part, total)?;
            let before = partial.clone();
            assert!(append(&mut partial, &part, total).is_err());
            assert_eq!(partial, before);
        }
        assert_eq!(partial, sealed);
        assert_eq!(open(&peer, &partial)?, file);
        assert!(open(&portable::generate()?, &partial).is_err());
        if let Some(byte) = partial.last_mut() {
            *byte ^= 1;
        }
        assert!(open(&peer, &partial).is_err());
    }
    Ok(())
}

#[test]
fn rejects_inconsistent_or_unbounded_frames() -> Result<(), ErrorCategory> {
    let sealed = vec![0; 41];
    let first = frame(&sealed, 0, 20)?;
    assert!(frame(&sealed, 0, 8).is_err());
    assert!(frame(&sealed, 41, 20).is_err());
    assert!(frame(&[0; 40], 0, 20).is_err());
    assert!(frame(&vec![0; MAX_SEALED + 1], 0, 20).is_err());
    let mut bytes = Vec::new();
    for invalid in [
        &[][..],
        &[0; 8],
        &[0; 189],
        &[255; 9],
        &frame(&sealed, 1, 20)?,
    ] {
        assert!(append(&mut bytes, invalid, 0).is_err());
        assert_eq!(bytes.len(), 0);
    }
    let total = append(&mut bytes, &first, 0)?;
    let second = frame(&sealed, 12, 20)?;
    for wrong in [0, 1, 40, 42, u32::MAX] {
        assert!(append(&mut bytes, &second, wrong).is_err());
    }
    assert!(append(&mut bytes, &frame(&[0; 42], 12, 188)?, total).is_err());
    assert!(append(&mut bytes, &frame(&sealed, 13, 20)?, total).is_err());
    assert_eq!(bytes.len(), 12);
    Ok(())
}

#[test]
fn rejects_wrong_key_format() {
    assert!(portable::parse("A".repeat(64)).is_err());
    assert!(portable::parse("0".repeat(63)).is_err());
    assert!(portable::parse("😇".repeat(16)).is_err());
}

#[test]
fn the_capsule_of_the_largest_signed_payload_fits() -> Result<(), ErrorCategory> {
    const LARGEST_SIGNED_PAYLOAD: usize = 65_536;
    const CONTENT_HEAD: usize = 2;
    const GCM_TAG: usize = 16;
    let ciphertext = vec![0; LARGEST_SIGNED_PAYLOAD + CONTENT_HEAD + GCM_TAG];
    let mut w = pact_codec::Writer::default();
    w.map(3)?;
    w.uint(0)?;
    w.map(4)?;
    for field in [0, 1, 1, 2, 2] {
        w.uint(field)?;
    }
    w.bytes(&[1; 32])?;
    w.uint(3)?;
    w.bytes(&[2; 32])?;
    w.uint(1)?;
    w.bytes(&[0; 1120])?;
    w.uint(2)?;
    w.bytes(&ciphertext)?;
    let mut file = w.finish();
    assert_eq!(file.len(), 66_761);
    capsule(&file)?;
    file.resize(FILE_LIMIT + 1, 0);
    assert!(capsule(&file).is_err());
    Ok(())
}
