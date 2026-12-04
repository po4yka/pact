// SPDX-License-Identifier: MPL-2.0

use chacha20poly1305::XChaCha20Poly1305;
use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use hkdf::Hkdf;
use pact_types::ErrorCategory;
use sha2::Sha512;

use super::{derive_block, open, seal};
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
    let sealed = seal(&dek(ikm), &salt, context, &nonce, aad, value).unwrap();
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
