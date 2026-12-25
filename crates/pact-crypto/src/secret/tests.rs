// SPDX-License-Identifier: MPL-2.0

use pact_types::ErrorCategory;
use zeroize::{Zeroize, ZeroizeOnDrop};

use super::SecretBytes;

/// Fails to compile if `$type` implements `$trait`.
///
/// Two blanket implementations of a helper trait exist: one for each type and
/// one for each type that implements `$trait`. If `$type` implements
/// `$trait`, the type parameter of the helper is ambiguous and the compiler
/// rejects the constant.
macro_rules! assert_not_impl {
    ($type:ty, $trait:path) => {
        const _: fn() = || {
            trait AmbiguousIfImpl<A> {
                fn some_item() {}
            }
            impl<T: ?Sized> AmbiguousIfImpl<()> for T {}
            struct Invalid;
            impl<T: ?Sized + $trait> AmbiguousIfImpl<Invalid> for T {}
            let _ = <$type as AmbiguousIfImpl<_>>::some_item;
        };
    };
}

assert_not_impl!(SecretBytes, core::fmt::Debug);
assert_not_impl!(SecretBytes, core::fmt::Display);
assert_not_impl!(SecretBytes, Clone);
assert_not_impl!(SecretBytes, Copy);
assert_not_impl!(SecretBytes, PartialEq);
assert_not_impl!(SecretBytes, core::hash::Hash);
assert_not_impl!(SecretBytes, Default);

fn assert_zeroize_on_drop<T: Zeroize + ZeroizeOnDrop>() {}

#[test]
fn has_the_zeroize_traits() {
    assert_zeroize_on_drop::<SecretBytes>();
}

#[test]
fn from_vec_keeps_the_bytes() {
    let secret = SecretBytes::from_vec(vec![1, 2, 3]).unwrap();
    assert_eq!(secret.expose_secret(), &[1, 2, 3]);
    assert_eq!(secret.len(), 3);
    assert!(!secret.is_empty());
}

#[test]
fn from_vec_does_not_copy_the_buffer() {
    let bytes = vec![7_u8; 32];
    let address = bytes.as_ptr();
    let secret = SecretBytes::from_vec(bytes).unwrap();
    assert_eq!(secret.expose_secret().as_ptr(), address);
}

#[test]
fn from_vec_rejects_empty_and_long_input() {
    assert_eq!(
        SecretBytes::from_vec(Vec::new()).err(),
        Some(ErrorCategory::MalformedInput)
    );
    assert_eq!(
        SecretBytes::from_vec(vec![0; SecretBytes::MAX_LEN + 1]).err(),
        Some(ErrorCategory::MalformedInput)
    );
    assert!(SecretBytes::from_vec(vec![0; SecretBytes::MAX_LEN]).is_ok());
}

#[test]
fn zeroed_gives_a_buffer_to_fill_in_place() {
    let mut secret = SecretBytes::zeroed(4).unwrap();
    assert_eq!(secret.expose_secret(), &[0, 0, 0, 0]);
    secret.expose_secret_mut().copy_from_slice(&[9, 8, 7, 6]);
    assert_eq!(secret.expose_secret(), &[9, 8, 7, 6]);
}

#[test]
fn zeroed_rejects_zero_and_long_length() {
    assert_eq!(
        SecretBytes::zeroed(0).err(),
        Some(ErrorCategory::MalformedInput)
    );
    assert_eq!(
        SecretBytes::zeroed(SecretBytes::MAX_LEN + 1).err(),
        Some(ErrorCategory::MalformedInput)
    );
}

#[test]
fn zeroize_clears_the_secret() {
    let mut secret = SecretBytes::from_vec(vec![5; 16]).unwrap();
    secret.zeroize();
    assert!(secret.is_empty());
    assert_eq!(secret.expose_secret().len(), 0);
}

#[test]
fn matches_only_the_same_bytes() {
    let secret = SecretBytes::from_vec(vec![1, 2, 3]).unwrap();
    assert!(secret.matches(&[1, 2, 3]));
    for other in [&[1, 2, 4][..], &[1, 2], &[1, 2, 3, 0], &[]] {
        assert!(!secret.matches(other));
    }
}
