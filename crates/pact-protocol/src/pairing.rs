// SPDX-License-Identifier: MPL-2.0

//! The in-person pairing of two devices (`protocol/schemas/pairing.md`).
//!
//! Each device commits to its [`Offer`] in a scanned QR code. [`Party`] is an
//! offer together with the bundle, the identity state and the identity policy
//! that belong to it. [`Exchange`] makes and verifies the three signed messages
//! over the transcript of both offers. [`Action`] refuses a peer that conflicts
//! with a stored contact.
//!
//! The registry is a candidate. No release build has a pairing screen.

mod contacts;
mod exchange;
mod offer;

pub use contacts::{Action, KnownDevice, refuse_known_relationship};
pub use exchange::Exchange;
pub use offer::{Commitment, Offer, Package, Party};

use pact_types::ErrorCategory;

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
