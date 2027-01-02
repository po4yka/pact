// SPDX-License-Identifier: MPL-2.0

//! Device trust and operation policy shared by the application and the candidate exchange.

#![forbid(unsafe_code)]

mod book;
mod bundle;
mod domain;
mod event;
mod identity;
mod self_revocation;
mod signed;
mod state;

pub use book::{Pin, Received, Share, TrustBook};
pub use bundle::{DeviceKeyBundle, SigningKeys};
pub use domain::Domain;
pub use event::{Envelope, EventKind, TrustEvent};
pub use identity::{Identity, Outcome, Proposal, Standing};
pub use self_revocation::{
    SelfRevocation, WaitingRevocations, revocation_hash, self_revocation_input,
};
pub use signed::{Signed, endorsement_input};
pub use state::{
    ApprovalPermission, DeviceEntry, IdentityPolicy, RelationshipPolicy, TrustState,
    responder_set_hash,
};

use pact_crypto::signature::CompositeVerifyingKey;
use pact_types::KeyBundleHash;

/// The maximum time for which the local history keeps the full terms.
pub const TERMS_MILLIS: u64 = 90 * 86_400_000;

/// The two clocks and boot evidence at an operation boundary.
#[derive(Clone, Copy, PartialEq, Eq)]
pub struct Reading {
    /// UTC milliseconds since the Unix epoch.
    pub utc: u64,
    /// Monotonic milliseconds since boot.
    pub elapsed: u64,
    /// A local boot identifier.
    pub boot: [u8; 32],
}

impl Reading {
    /// A restart must not give the operation a new lifetime.
    #[must_use]
    pub fn permits(self, now: Self, expires: u64) -> bool {
        self.boot == now.boot
            && self.utc <= now.utc
            && now.utc < expires
            && expires.saturating_sub(self.utc) <= 300_000
            && now
                .elapsed
                .checked_sub(self.elapsed)
                .is_some_and(|delta| delta < expires.saturating_sub(self.utc))
    }
}

/// The management keys of one pinned device card.
pub struct DeviceAuthority {
    /// The management signing bundle of this device.
    pub signing: KeyBundleHash,
    /// Both pinned management verification keys.
    pub keys: CompositeVerifyingKey,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn restart_does_not_extend_a_request() {
        let start = Reading {
            utc: 100,
            elapsed: 50,
            boot: [1; 32],
        };
        let expires = 300_100;
        assert!(start.permits(
            Reading {
                elapsed: 300_049,
                ..start
            },
            expires
        ));
        for now in [
            Reading {
                boot: [2; 32],
                ..start
            },
            Reading {
                elapsed: 49,
                ..start
            },
            Reading { utc: 99, ..start },
            Reading {
                utc: expires,
                ..start
            },
            Reading {
                elapsed: 300_050,
                ..start
            },
        ] {
            assert!(!start.permits(now, expires));
        }
        assert!(!start.permits(start, 300_101));
    }
}
