// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.
//!
//! The Wycheproof vectors come from the signature backend spike
//! (`tools/compatibility/signature-backends/vectors/convert.sh` gives the
//! commit and the format).

use super::*;

const MLDSA87_VECTORS: &str =
    include_str!("../../../../tools/compatibility/signature-backends/vectors/mldsa87.txt");
const P256_VECTORS: &str =
    include_str!("../../../../tools/compatibility/signature-backends/vectors/p256.txt");

/// The P-256 group order `n`, big-endian.
const N: [u8; 32] = [
    0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0x00, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xbc, 0xe6, 0xfa, 0xad, 0xa7, 0x17, 0x9e, 0x84, 0xf3, 0xb9, 0xca, 0xc2, 0xfc, 0x63, 0x25, 0x51,
];

/// One Wycheproof test: its key, ID, result, and the remaining fields.
struct Case {
    key: Vec<u8>,
    id: u32,
    valid: bool,
    fields: Vec<Vec<u8>>,
}

fn cases(text: &str) -> Vec<Case> {
    let mut key = Vec::new();
    let mut cases = Vec::new();
    for line in text.lines() {
        let fields: Vec<&str> = line.split(' ').collect();
        if fields[0] == "key" {
            key = hex(fields[1]);
            continue;
        }
        cases.push(Case {
            key: key.clone(),
            id: fields[0].parse().unwrap(),
            valid: fields[1] == "valid",
            fields: fields[2..].iter().map(|f| hex(f)).collect(),
        });
    }
    cases
}

fn hex(text: &str) -> Vec<u8> {
    if text == "-" {
        return Vec::new();
    }
    text.as_bytes()
        .chunks(2)
        .map(|pair| u8::from_str_radix(core::str::from_utf8(pair).unwrap(), 16).unwrap())
        .collect()
}

/// Decodes only the line of the test and the key line of its group, so that
/// the tests that Miri runs do not decode the whole file.
fn case(text: &str, id: u32) -> Case {
    let mut key = "";
    for line in text.lines() {
        if let Some(group_key) = line.strip_prefix("key ") {
            key = group_key;
        } else if line.split(' ').next() == Some(id.to_string().as_str()) {
            return cases(&format!("key {key}\n{line}")).remove(0);
        }
    }
    panic!("no test {id}");
}

/// floor(n / 2): a signature with a larger `s` has a high `s`.
const HALF_N: [u8; 32] = [
    0x7f, 0xff, 0xff, 0xff, 0x80, 0x00, 0x00, 0x00, 0x7f, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xde, 0x73, 0x7d, 0x56, 0xd3, 0x8b, 0xcf, 0x42, 0x79, 0xdc, 0xe5, 0x61, 0x7e, 0x31, 0x92, 0xa8,
];

fn high_s(signature: &[u8]) -> bool {
    signature[32..] > HALF_N[..]
}

/// Returns `r || (n - s)`: the other valid signature with the same `r`.
fn negate_s(signature: &[u8]) -> Vec<u8> {
    let mut out = signature.to_vec();
    let mut borrow = false;
    for (byte, n) in out[32..].iter_mut().zip(N).rev() {
        let (difference, first) = n.overflowing_sub(*byte);
        let (difference, second) = difference.overflowing_sub(u8::from(borrow));
        *byte = difference;
        borrow = first || second;
    }
    assert!(!borrow);
    out
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs the 262 verifications too slowly")]
fn p256_follows_wycheproof_with_low_s() {
    for c in cases(P256_VECTORS) {
        let key = P256PublicKey::from_bytes(&c.key).unwrap();
        let result = verify_p256(&key, &c.fields[0], &c.fields[1]);
        if c.valid && !high_s(&c.fields[1]) {
            assert_eq!(result, Ok(()), "test {}", c.id);
        } else if c.valid {
            assert_eq!(
                result,
                Err(ErrorCategory::InvalidEvidence),
                "high-S test {}",
                c.id
            );
        } else {
            assert!(result.is_err(), "test {}", c.id);
        }
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs the 241 verifications too slowly")]
fn mldsa87_follows_wycheproof() {
    for c in cases(MLDSA87_VECTORS) {
        let result = MlDsa87PublicKey::from_bytes(&c.key)
            .and_then(|key| verify_mldsa87(&key, &c.fields[1], &c.fields[0], &c.fields[2]));
        assert_eq!(result.is_ok(), c.valid, "test {}", c.id);
    }
}

#[test]
fn p256_rejects_a_high_s_signature_that_the_backend_accepts() {
    // Test 1 has a low `s`; `n - s` is the same signature with a high `s`.
    let c = case(P256_VECTORS, 1);
    let key = P256PublicKey::from_bytes(&c.key).unwrap();
    let high = negate_s(&c.fields[1]);
    assert!(high_s(&high));
    let backend = p256::ecdsa::Signature::from_slice(&high).unwrap();
    assert!(key.0.verify(&c.fields[0], &backend).is_ok());
    assert_eq!(verify_p256(&key, &c.fields[0], &c.fields[1]), Ok(()));
    assert_eq!(
        verify_p256(&key, &c.fields[0], &high),
        Err(ErrorCategory::InvalidEvidence)
    );
}

#[test]
fn p256_key_must_be_uncompressed_and_on_the_curve() {
    let key = case(P256_VECTORS, 1).key;
    let compressed = [&[2 | (key[64] & 1)], &key[1..33]].concat();
    let mut other_tag = key.clone();
    other_tag[0] = 0x06 | (key[64] & 1);
    let mut off_curve = key.clone();
    off_curve[64] ^= 1;
    let mut long = key.clone();
    long.push(0);
    for bad in [
        &compressed,
        &key[1..].to_vec(),
        &other_tag,
        &off_curve,
        &long,
        &Vec::new(),
    ] {
        assert_eq!(
            P256PublicKey::from_bytes(bad).err(),
            Some(ErrorCategory::MalformedInput)
        );
    }
    assert!(P256PublicKey::from_bytes(&key).is_ok());
    // A coordinate equal to the field prime p is outside the field.
    let p = hex("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff");
    for bad in [
        [&[4], &p[..], &key[33..]].concat(),
        [&key[..33], &p[..]].concat(),
    ] {
        assert_eq!(
            P256PublicKey::from_bytes(&bad).err(),
            Some(ErrorCategory::MalformedInput)
        );
    }
}

#[test]
fn p256_rejects_r_or_s_outside_the_range() {
    let c = case(P256_VECTORS, 1);
    let key = P256PublicKey::from_bytes(&c.key).unwrap();
    let (r, s) = c.fields[1].split_at(32);
    for (r, s) in [
        (&[0; 32][..], s),
        (r, &[0; 32][..]),
        (&N[..], s),
        (r, &N[..]),
    ] {
        let signature = [r, s].concat();
        let result = verify_p256(&key, &c.fields[0], &signature);
        assert_eq!(result, Err(ErrorCategory::InvalidEvidence));
    }
}

#[test]
fn signatures_and_keys_must_have_the_exact_length() {
    let c = case(P256_VECTORS, 1);
    let key = P256PublicKey::from_bytes(&c.key).unwrap();
    for len in [0, 63, 65, 72] {
        let signature = vec![1; len];
        assert_eq!(
            verify_p256(&key, &c.fields[0], &signature),
            Err(ErrorCategory::MalformedInput)
        );
    }
    let c = case(MLDSA87_VECTORS, 148);
    let key = MlDsa87PublicKey::from_bytes(&c.key).unwrap();
    for len in [0, 4626, 4628] {
        let signature = vec![0; len];
        let result = verify_mldsa87(&key, &c.fields[1], &c.fields[0], &signature);
        assert_eq!(result, Err(ErrorCategory::MalformedInput));
    }
    for len in [0, 2591, 2593] {
        let bytes = vec![0; len];
        assert_eq!(
            MlDsa87PublicKey::from_bytes(&bytes).err(),
            Some(ErrorCategory::MalformedInput)
        );
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn mldsa87_context_is_part_of_the_signature() {
    let c = case(MLDSA87_VECTORS, 148);
    let key = MlDsa87PublicKey::from_bytes(&c.key).unwrap();
    assert_eq!(
        verify_mldsa87(&key, &c.fields[1], MLDSA87_CONTEXT, &c.fields[2]),
        Ok(())
    );
    let result = verify_mldsa87(&key, &c.fields[1], b"Pact-Sign-1", &c.fields[2]);
    assert_eq!(result, Err(ErrorCategory::InvalidEvidence));
}

/// P-256 test 225 and ML-DSA-87 test 148 both sign the empty message.
fn composite() -> (CompositeVerifyingKey, Vec<u8>, Vec<u8>) {
    let classic = case(P256_VECTORS, 225);
    let post_quantum = case(MLDSA87_VECTORS, 148);
    assert!(classic.fields[0].is_empty() && post_quantum.fields[1].is_empty());
    let key = CompositeVerifyingKey::new(
        P256PublicKey::from_bytes(&classic.key).unwrap(),
        MlDsa87PublicKey::from_bytes(&post_quantum.key).unwrap(),
    );
    (
        key,
        classic.fields[1].clone(),
        post_quantum.fields[2].clone(),
    )
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn composite_accepts_only_two_valid_signatures() {
    let (key, classic, post_quantum) = composite();
    assert_eq!(key.verify(b"", &classic, &post_quantum), Ok(()));
    let mut bad_classic = classic.clone();
    bad_classic[63] ^= 1;
    let mut bad_post_quantum = post_quantum.clone();
    bad_post_quantum[100] ^= 1;
    let invalid = Err(ErrorCategory::InvalidEvidence);
    assert_eq!(key.verify(b"", &bad_classic, &post_quantum), invalid);
    assert_eq!(key.verify(b"", &classic, &bad_post_quantum), invalid);
    assert_eq!(
        key.verify(b"another message", &classic, &post_quantum),
        invalid
    );
    assert_eq!(key.verify(b"", &negate_s(&classic), &post_quantum), invalid);
    let malformed = Err(ErrorCategory::MalformedInput);
    assert_eq!(key.verify(b"", &post_quantum, &classic), malformed);
    assert_eq!(key.verify(b"", &classic, &[]), malformed);
    // Both lengths are checked before the P-256 verification fails.
    assert_eq!(key.verify(b"", &bad_classic, &[]), malformed);
}

#[test]
fn debug_output_has_no_key_bytes() {
    let classic = case(P256_VECTORS, 225);
    let post_quantum = case(MLDSA87_VECTORS, 148);
    let key = CompositeVerifyingKey::new(
        P256PublicKey::from_bytes(&classic.key).unwrap(),
        MlDsa87PublicKey::from_bytes(&post_quantum.key).unwrap(),
    );
    assert_eq!(
        format!("{key:?}"),
        "CompositeVerifyingKey { p256: P256PublicKey(..), mldsa87: MlDsa87PublicKey(..) }"
    );
}
