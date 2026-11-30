// SPDX-License-Identifier: MPL-2.0

//! Fixed-size identifiers, hashes, and counters.

use core::fmt;

use crate::error::LengthError;

/// Defines a distinct identifier type that wraps a fixed number of bytes.
///
/// The type has no `Display` implementation, and its `Debug` output does not
/// contain the bytes: an identifier in a log is metadata that can link two
/// records (`docs/ARCHITECTURE.md` §16.2).
macro_rules! byte_identifier {
    ($(#[$meta:meta])* $name:ident, $len:literal) => {
        $(#[$meta])*
        #[derive(Clone, Copy, PartialEq, Eq, Hash)]
        pub struct $name([u8; $len]);

        impl $name {
            /// The length of the value in bytes.
            pub const LEN: usize = $len;

            /// Wraps the exact bytes of the value.
            #[must_use]
            pub const fn from_bytes(bytes: [u8; $len]) -> Self {
                Self(bytes)
            }

            /// Returns the exact bytes of the value.
            #[must_use]
            pub const fn as_bytes(&self) -> &[u8; $len] {
                &self.0
            }
        }

        impl TryFrom<&[u8]> for $name {
            type Error = LengthError;

            fn try_from(bytes: &[u8]) -> Result<Self, Self::Error> {
                match <[u8; $len]>::try_from(bytes) {
                    Ok(array) => Ok(Self(array)),
                    Err(_) => Err(LengthError::new($len, bytes.len())),
                }
            }
        }

        impl fmt::Debug for $name {
            fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
                f.write_str(concat!(stringify!($name), "(..)"))
            }
        }
    };
}

/// Defines a distinct counter type that wraps a `u64`.
macro_rules! counter {
    ($(#[$meta:meta])* $name:ident) => {
        $(#[$meta])*
        #[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
        pub struct $name(u64);

        impl $name {
            /// Wraps the value of the counter.
            #[must_use]
            pub const fn new(value: u64) -> Self {
                Self(value)
            }

            /// Returns the value of the counter.
            #[must_use]
            pub const fn get(self) -> u64 {
                self.0
            }
        }
    };
}

byte_identifier!(
    /// The random identifier of an approval request
    /// (`docs/ARCHITECTURE.md` §7.2, `request_id: Bytes32`).
    RequestId,
    32
);

byte_identifier!(
    /// The random identifier of a device
    /// (`docs/CRYPTOGRAPHY.md` §6, `device_id: Bytes32`).
    DeviceId,
    32
);

byte_identifier!(
    /// The SHA-512 hash of a key bundle, all 64 bytes
    /// (`docs/CRYPTOGRAPHY.md` §3.2, §6).
    ///
    /// A short UI representation of this hash is not a trust key.
    KeyBundleHash,
    64
);

byte_identifier!(
    /// The identifier of one prepared operation
    /// (`docs/ARCHITECTURE.md` §15.4).
    ///
    /// The length is the length of a random ID in `docs/CRYPTOGRAPHY.md`
    /// §3.2.
    OperationId,
    32
);

byte_identifier!(
    /// The SHA-512 hash of the immutable payload of an operation
    /// (`docs/ARCHITECTURE.md` §15.4, `immutable_payload_hash`).
    PayloadHash,
    64
);

byte_identifier!(
    /// A random challenge from a verifier
    /// (`docs/ARCHITECTURE.md` §7.2, `challenge: Bytes32`).
    Challenge,
    32
);

byte_identifier!(
    /// An opaque reference to a private key that the platform holds
    /// (`docs/ARCHITECTURE.md` §4.3).
    ///
    /// The handle is never key material. Its representation is a candidate:
    /// the provider design is an open decision (`docs/ARCHITECTURE.md` §19).
    KeyHandle,
    32
);

counter!(
    /// The generation of the unlocked session
    /// (`docs/ARCHITECTURE.md` §15.4, `session_generation`).
    SessionGeneration
);

counter!(
    /// The epoch of a device (`docs/CRYPTOGRAPHY.md` §6,
    /// `device_epoch: UInt64`).
    DeviceEpoch
);

counter!(
    /// The version of the policy that an operation was prepared under
    /// (`docs/ARCHITECTURE.md` §15.4, `policy_version`).
    PolicyVersion
);

counter!(
    /// The cancellation generation of an operation
    /// (`docs/ARCHITECTURE.md` §15.4, `cancellation_generation`).
    CancellationGeneration
);

#[cfg(test)]
mod tests {
    use super::*;
    use crate::error::ErrorCategory;

    #[test]
    fn an_identifier_keeps_its_exact_bytes() {
        let mut bytes = [0_u8; 32];
        for (index, byte) in bytes.iter_mut().enumerate() {
            *byte = u8::try_from(index).unwrap();
        }
        let id = RequestId::from_bytes(bytes);
        assert_eq!(id.as_bytes(), &bytes);
        assert_eq!(RequestId::try_from(bytes.as_slice()), Ok(id));
    }

    #[test]
    fn the_lengths_follow_the_specification() {
        assert_eq!(RequestId::LEN, 32);
        assert_eq!(DeviceId::LEN, 32);
        assert_eq!(OperationId::LEN, 32);
        assert_eq!(Challenge::LEN, 32);
        assert_eq!(KeyHandle::LEN, 32);
        assert_eq!(KeyBundleHash::LEN, 64);
        assert_eq!(PayloadHash::LEN, 64);
    }

    #[test]
    fn a_short_or_long_byte_string_is_rejected() {
        for length in [0_usize, 31, 33, 64] {
            let bytes = vec![0_u8; length];
            let error = DeviceId::try_from(bytes.as_slice()).unwrap_err();
            assert_eq!(error.expected(), 32);
            assert_eq!(error.actual(), length);
            assert_eq!(ErrorCategory::from(error), ErrorCategory::MalformedInput);
        }
        assert!(KeyBundleHash::try_from([0_u8; 32].as_slice()).is_err());
        assert!(KeyBundleHash::try_from([0_u8; 64].as_slice()).is_ok());
    }

    #[test]
    fn the_debug_output_does_not_contain_the_bytes() {
        let id = OperationId::from_bytes([0xAB; 32]);
        let text = format!("{id:?}");
        assert_eq!(text, "OperationId(..)");
        assert!(!text.to_lowercase().contains("ab"));
        assert!(!text.contains("171"));
    }

    #[test]
    fn different_bytes_are_different_identifiers() {
        let first = RequestId::from_bytes([1; 32]);
        let second = RequestId::from_bytes([2; 32]);
        assert_ne!(first, second);
        assert_eq!(first, RequestId::from_bytes([1; 32]));
    }

    #[test]
    fn a_counter_keeps_its_value_and_its_order() {
        let earlier = SessionGeneration::new(7);
        let later = SessionGeneration::new(8);
        assert_eq!(earlier.get(), 7);
        assert!(earlier < later);
        assert_eq!(DeviceEpoch::new(u64::MAX).get(), u64::MAX);
        assert_eq!(PolicyVersion::new(3), PolicyVersion::new(3));
        assert_ne!(
            CancellationGeneration::new(0),
            CancellationGeneration::new(1)
        );
    }
}
