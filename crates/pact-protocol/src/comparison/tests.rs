// SPDX-License-Identifier: MPL-2.0

use super::{ComparisonCode, ComparisonStep};

fn digest() -> [u8; 64] {
    core::array::from_fn(|i| u8::try_from(i).unwrap().wrapping_mul(17))
}

#[test]
fn gives_sixteen_groups_of_eight_lowercase_hex_digits() {
    let code = ComparisonCode::new(ComparisonStep::Offer, &digest());
    assert_eq!(code.groups().len(), ComparisonCode::GROUPS);
    assert_eq!(code.groups()[0], "00112233");
    assert_eq!(code.groups()[1], "44556677");
    assert_eq!(code.groups()[15], "fc0d1e2f");
    for group in code.groups() {
        assert_eq!(group.len(), 8);
        assert!(
            group
                .bytes()
                .all(|c| matches!(c, b'0'..=b'9' | b'a'..=b'f'))
        );
    }
}

#[test]
fn the_groups_keep_each_byte_of_the_digest() {
    for value in [[0_u8; 64], [0xff; 64], digest()] {
        let code = ComparisonCode::new(ComparisonStep::Introduction, &value);
        let joined: String = code.groups().concat();
        let digits: Vec<u8> = joined
            .bytes()
            .map(|c| u8::try_from(char::from(c).to_digit(16).unwrap()).unwrap())
            .collect();
        let bytes: Vec<u8> = digits
            .as_chunks::<2>()
            .0
            .iter()
            .map(|[high, low]| high * 16 + low)
            .collect();
        assert_eq!(bytes, value);
    }
}

#[test]
fn a_change_of_one_byte_changes_exactly_one_group() {
    let base = ComparisonCode::new(ComparisonStep::Offer, &digest());
    for index in 0..64 {
        let mut value = digest();
        value[index] ^= 0x80;
        let changed = ComparisonCode::new(ComparisonStep::Offer, &value);
        let differ = base
            .groups()
            .iter()
            .zip(changed.groups())
            .filter(|(a, b)| a != b)
            .count();
        assert_eq!(differ, 1);
    }
}

#[test]
fn numbers_the_two_steps() {
    assert_eq!(ComparisonStep::Offer.position(), 1);
    assert_eq!(ComparisonStep::Introduction.position(), 2);
    assert_eq!(ComparisonStep::TOTAL, 2);
    let code = ComparisonCode::new(ComparisonStep::Introduction, &digest());
    assert_eq!(code.step(), ComparisonStep::Introduction);
}
