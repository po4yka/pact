// SPDX-License-Identifier: MPL-2.0

use chacha20poly1305::XChaCha20Poly1305;
use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use hkdf::Hkdf;
use pact_types::ErrorCategory;
use sha2::Sha512;

use super::{derive_block, open, seal, seal_with_nonce};
use crate::provider::ProviderResult;
use crate::secret::SecretBytes;

fn dek(bytes: [u8; 32]) -> SecretBytes {
    SecretBytes::from_vec(bytes.to_vec()).unwrap()
}

fn hkdf_key(dek: &[u8; 32], salt: &[u8; 32], context: &[u8]) -> [u8; 32] {
    let mut key = [0_u8; 32];
    Hkdf::<Sha512>::new(Some(salt), dek)
        .expand(context, &mut key)
        .unwrap();
    key
}

#[test]
fn derived_key_matches_an_independent_hkdf() {
    // Python 3 standard library: HKDF-SHA-512 with hmac and hashlib, L = 32.
    let expected: [u8; 32] = [
        0x25, 0xb5, 0xf3, 0xc0, 0xcf, 0xfc, 0x7e, 0xb4, 0xf7, 0x37, 0x5c, 0x2f, 0xfe, 0x3b, 0xb0,
        0xdf, 0xbe, 0x31, 0xd5, 0xba, 0x83, 0x93, 0x5e, 0x06, 0x62, 0x5d, 0x5e, 0x39, 0x05, 0x06,
        0x34, 0x74,
    ];
    let ikm: [u8; 32] = core::array::from_fn(|i| u8::try_from(i).unwrap());
    let salt: [u8; 32] = core::array::from_fn(|i| u8::try_from(i + 32).unwrap());
    let block = derive_block(&dek(ikm), &salt, b"Pact/VaultRecord/1").unwrap();
    assert_eq!(&block.as_bytes()[..32], &expected);
}

#[test]
fn derived_key_matches_the_hkdf_crate() {
    let contexts: [&[u8]; 5] = [
        b"",
        b"Pact/VaultManifest/1",
        &[0xa5; 127],
        &[0x5a; 128],
        &[0x3c; 300],
    ];
    for seed in 0_u8..8 {
        let ikm: [u8; 32] = core::array::from_fn(|i| seed ^ u8::try_from(i * 7).unwrap());
        let salt: [u8; 32] =
            core::array::from_fn(|i| seed.wrapping_mul(31) ^ u8::try_from(i).unwrap());
        for context in contexts {
            let block = derive_block(&dek(ikm), &salt, context).unwrap();
            assert_eq!(&block.as_bytes()[..32], &hkdf_key(&ikm, &salt, context));
        }
    }
}

#[test]
fn seal_uses_the_hkdf_key() {
    let ikm = [0x11; 32];
    let salt = [0x22; 32];
    let nonce = [0x33; 24];
    let context = b"context".as_slice();
    let aad = b"aad".as_slice();
    let value = b"value".as_slice();
    let sealed = seal_with_nonce(&dek(ikm), &salt, context, &nonce, aad, value).unwrap();
    let reference = XChaCha20Poly1305::new_from_slice(&hkdf_key(&ikm, &salt, context))
        .unwrap()
        .encrypt((&nonce).into(), Payload { msg: value, aad })
        .unwrap();
    assert_eq!(sealed, reference);
    let opened = open(&dek(ikm), &salt, context, &nonce, aad, &sealed).unwrap();
    assert_eq!(opened.as_slice(), value);
}

#[test]
fn refuses_a_dek_of_the_wrong_length() {
    let short = SecretBytes::from_vec(vec![0; 31]).unwrap();
    assert!(matches!(
        derive_block(&short, &[0; 32], b""),
        Err(ErrorCategory::StorageFailure)
    ));
}

const SALT: [u8; 32] = [9; 32];
const CONTEXT: &[u8] = b"context";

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
    let sealed = seal_with_nonce(&dek([10; 32]), &SALT, &context, &nonce, &aad, &[0x80])?;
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
    let dek = dek([10; 32]);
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
    let dek = dek([10; 32]);
    let (first_nonce, first) = seal(&dek, &SALT, CONTEXT, |n| Ok(header(n)), b"value")?;
    let (second_nonce, second) = seal(&dek, &SALT, CONTEXT, |n| Ok(header(n)), b"value")?;
    assert_ne!(first_nonce, second_nonce);
    assert_ne!(first, second);
    Ok(())
}

#[test]
fn seal_refuses_when_the_header_fails() {
    let result = seal(
        &dek([10; 32]),
        &SALT,
        CONTEXT,
        |_| Err(ErrorCategory::InvalidEvidence),
        b"value",
    );
    assert_eq!(result.err(), Some(ErrorCategory::InvalidEvidence));
}
