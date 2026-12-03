// SPDX-License-Identifier: MPL-2.0

use super::*;

const SALT: [u8; 32] = [9; 32];
const CONTEXT: &[u8] = b"context";

fn dek() -> ProviderResult<SecretBytes> {
    SecretBytes::from_vec(vec![10; 32])
}

fn header(nonce: &[u8; 24]) -> Vec<u8> {
    [b"header".as_slice(), nonce].concat()
}

/// Public fixture from `tools/compatibility/storage_probe.py` (`destination_record`)
/// and libsodium 1.0.22: generation 1, type 2, value C([]). The context and the header
/// are the canonical CBOR that `pact-vault` writes for this record.
#[test]
fn rust_seals_the_same_record_as_the_independent_host_probe() -> ProviderResult<()> {
    let mut nonce = [0; 24];
    for (i, b) in (0u8..24).zip(&mut nonce) {
        *b = i;
    }
    let context = [
        [0x84, 0x72].as_slice(),
        b"Pact/VaultRecord/1",
        &[0x58, 0x20],
        &[8; 32],
        &[0x02, 0x58, 0x20],
        &[11; 32],
    ]
    .concat();
    let aad = [
        [0xa7, 0x00, 0x01, 0x01, 0x58, 0x20].as_slice(),
        &[8; 32],
        &[0x02, 0x58, 0x20],
        &[11; 32],
        &[0x03, 0x02, 0x04, 0x01, 0x05, 0x01, 0x06, 0x58, 0x18],
        &nonce,
    ]
    .concat();
    let sealed = seal_with_nonce(&dek()?, &SALT, &context, &nonce, &aad, &[0x80])?;
    assert_eq!(
        sealed,
        [
            185, 119, 36, 237, 188, 108, 163, 56, 150, 5, 79, 80, 88, 47, 224, 77, 170
        ]
    );
    Ok(())
}

#[test]
fn seal_draws_the_nonce_and_returns_it_with_the_ciphertext() -> ProviderResult<()> {
    let dek = dek()?;
    let mut seen = None;
    let (nonce, sealed) = seal(
        &dek,
        &SALT,
        CONTEXT,
        |n| {
            seen = Some(*n);
            Ok(header(n))
        },
        b"value",
    )?;
    assert_eq!(seen, Some(nonce));
    let opened = open(&dek, &SALT, CONTEXT, &nonce, &header(&nonce), &sealed)?;
    assert_eq!(opened.as_slice(), b"value");
    assert_eq!(
        sealed,
        seal_with_nonce(&dek, &SALT, CONTEXT, &nonce, &header(&nonce), b"value")?
    );
    Ok(())
}

#[test]
fn each_seal_uses_a_new_nonce() -> ProviderResult<()> {
    let dek = dek()?;
    let (first_nonce, first) = seal(&dek, &SALT, CONTEXT, |n| Ok(header(n)), b"value")?;
    let (second_nonce, second) = seal(&dek, &SALT, CONTEXT, |n| Ok(header(n)), b"value")?;
    assert_ne!(first_nonce, second_nonce);
    assert_ne!(first, second);
    Ok(())
}

#[test]
fn seal_refuses_when_the_header_fails() -> ProviderResult<()> {
    let result = seal(
        &dek()?,
        &SALT,
        CONTEXT,
        |_| Err(ErrorCategory::InvalidEvidence),
        b"value",
    );
    assert_eq!(result.err(), Some(ErrorCategory::InvalidEvidence));
    Ok(())
}
