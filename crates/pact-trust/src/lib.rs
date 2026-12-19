// SPDX-License-Identifier: MPL-2.0

//! Device trust and operation policy shared by the application and the candidate exchange.

#![forbid(unsafe_code)]

use pact_codec::Writer;
use pact_crypto::{signature::CompositeVerifyingKey, vault::digest};
use pact_types::{DeviceId, ErrorCategory, KeyBundleHash};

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

/// The permanent target and management keys from one pinned device card.
pub struct DeviceAuthority {
    /// The device that can revoke itself.
    pub device: DeviceId,
    /// The exact pinned bundle. A replacement requires a new event.
    pub bundle: KeyBundleHash,
    /// The management signing bundle of this device.
    pub signing: KeyBundleHash,
    /// Both pinned management verification keys.
    pub keys: CompositeVerifyingKey,
}

impl DeviceAuthority {
    /// Returns the canonical type 4 identity endorsement for self-revocation.
    /// The fixed head commits to the initial device bundle, independent of the relationship.
    ///
    /// # Errors
    ///
    /// Fails if canonical encoding fails.
    pub fn revocation_input(&self) -> Result<Vec<u8>, ErrorCategory> {
        let mut event = Writer::default();
        event.array(2)?;
        event.text("Pact/TrustEvent/1")?;
        event.array(2)?;
        event.uint(1)?;
        event.bytes(self.bundle.as_bytes())?;
        let mut w = Writer::default();
        w.array(11)?;
        w.text("Pact/SignedObject/1")?;
        for value in [1, 1, 4, 1] {
            w.uint(value)?;
        }
        w.bytes(self.signing.as_bytes())?;
        w.bytes(self.device.as_bytes())?;
        w.bytes(&[0; 32])?;
        w.bytes(&[0; 32])?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(self.bundle.as_bytes())?;
        w.array(2)?;
        w.uint(1)?;
        w.bytes(&digest(&event.finish()))?;
        Ok(w.finish())
    }

    /// Checks an identity endorsement against the local pin, including its purpose.
    ///
    /// # Errors
    ///
    /// Rejects a different object, device, profile or either invalid signature.
    pub fn check_revocation(
        &self,
        message: &[u8],
        classic: &[u8],
        quantum: &[u8],
    ) -> Result<(), ErrorCategory> {
        if message != self.revocation_input()? {
            return Err(ErrorCategory::InvalidEvidence);
        }
        self.keys.verify(message, classic, quantum)
    }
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
