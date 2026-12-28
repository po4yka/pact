// SPDX-License-Identifier: MPL-2.0

//! Fixed-size identifiers, hashes, and counters.

use core::fmt;
use core::num::NonZeroU64;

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
    /// The identifier of a device: a hash of the public keys of its bundle,
    /// or a random value in the trial (`docs/CRYPTOGRAPHY.md` §6,
    /// `device_id: Bytes32`).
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
    /// SHA-512 of the exact request `ToBeSigned` bytes (CRYPTOGRAPHY §7.1).
    RequestHash,
    64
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
    /// The public, random routing reference for one relationship, direction,
    /// recipient device, and recipient key generation. It grants no authority.
    RoutingReference,
    32
);

byte_identifier!(
    /// A reference to a member: a person in a relationship, not a device
    /// (`docs/ARCHITECTURE.md` §5.1, §7.2 `intended_responder`).
    MemberReference,
    32
);

byte_identifier!(
    /// The random identifier of one in-person pairing
    /// (`protocol/schemas/pairing.md`, `pairing_id`).
    PairingId,
    32
);

byte_identifier!(
    /// The identifier of a relationship between two members
    /// (`docs/ARCHITECTURE.md` §7.2, `relationship_id`).
    RelationshipId,
    32
);

byte_identifier!(
    /// The SHA-512 hash of the set of the devices that can respond to a
    /// request (`docs/ARCHITECTURE.md` §7.2,
    /// `permitted_responder_set_hash`).
    ResponderSetHash,
    64
);

byte_identifier!(
    /// The SHA-512 hash of a request policy (`docs/ARCHITECTURE.md` §7.2,
    /// `request_policy_hash`).
    PolicyHash,
    64
);

byte_identifier!(
    /// The SHA-512 hash of the canonical trust state of an identity scope
    /// (`docs/ARCHITECTURE.md` §11.2, `state_hash`).
    TrustStateHash,
    64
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

/// The version of the canonical trust state of an identity scope
/// (`docs/ARCHITECTURE.md` §11.2, `next_state_version`). The first state has
/// version 1, so no trust state has version 0.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct TrustStateVersion(NonZeroU64);

impl TrustStateVersion {
    /// Wraps a version, or returns `None` for 0.
    #[must_use]
    pub const fn new(value: u64) -> Option<Self> {
        match NonZeroU64::new(value) {
            Some(value) => Some(Self(value)),
            None => None,
        }
    }

    /// Returns the value of the version.
    #[must_use]
    pub const fn get(self) -> u64 {
        self.0.get()
    }
}

counter!(
    /// The cancellation generation of an operation
    /// (`docs/ARCHITECTURE.md` §15.4, `cancellation_generation`).
    CancellationGeneration
);

#[cfg(test)]
mod tests;
