// SPDX-License-Identifier: MPL-2.0

//! The pairing of two devices (`protocol/schemas/pairing.md` and
//! `protocol/schemas/remote-pairing.md`).
//!
//! Each device commits to its [`Offer`]: in person with a scanned QR code, and
//! on the remote path with a text in a verified chat. [`Party`] is an offer
//! together with the bundle, the identity state and the identity policy that
//! belong to it. [`Exchange`] makes and verifies the three signed messages over
//! the transcript of both offers. [`Action`] refuses a peer that conflicts with
//! a stored contact. [`File`] carries the items and the capsules of the remote
//! path.
//!
//! The registries are candidates. No release build has a pairing screen.

mod contacts;
mod exchange;
mod offer;
mod remote;

pub use contacts::{Action, KnownDevice, refuse_known_relationship, refuse_used_relationship};
pub use exchange::Exchange;
pub use offer::{Commitment, Offer, Package, Party};
pub use remote::{File, exchange_ended};

use pact_types::ErrorCategory;

/// The path that the user selects before the first step.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Path {
    /// Two phones that scan each other (`pairing.md`).
    InPerson,
    /// A verified chat and files (`remote-pairing.md`).
    Remote,
}

impl Path {
    /// The code of `role` in a commitment of this path. The device admission
    /// has the codes 3 and 4.
    const fn code(self, role: Role) -> u64 {
        match (self, role) {
            (Self::InPerson, Role::Initiator) => 1,
            (Self::InPerson, Role::Responder) => 2,
            (Self::Remote, Role::Initiator) => 5,
            (Self::Remote, Role::Responder) => 6,
        }
    }
}

/// The role of a device in one pairing.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Role {
    /// The device that shows the first QR code.
    Initiator,
    /// The device that scans the first QR code.
    Responder,
}

impl Role {
    /// The role of the other device.
    #[must_use]
    pub const fn peer(self) -> Self {
        match self {
            Self::Initiator => Self::Responder,
            Self::Responder => Self::Initiator,
        }
    }

    /// The number of the role in the registry.
    #[must_use]
    pub const fn value(self) -> u64 {
        match self {
            Self::Initiator => 1,
            Self::Responder => 2,
        }
    }

    /// Reads the number of a role.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for another number.
    pub const fn from_value(value: u64) -> Result<Self, ErrorCategory> {
        match value {
            1 => Ok(Self::Initiator),
            2 => Ok(Self::Responder),
            _ => Err(ErrorCategory::MalformedInput),
        }
    }
}

#[cfg(test)]
pub(crate) mod tests;
