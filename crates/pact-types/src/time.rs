// SPDX-License-Identifier: MPL-2.0

//! The two kinds of time that the platform reports.

use core::time::Duration;

/// A reading of the monotonic clock of the platform
/// (`docs/ARCHITECTURE.md` §15.2).
///
/// The value is the time since an origin that the platform selects. The type
/// is distinct from [`UtcTime`], so the two clocks cannot be mixed
/// (`docs/ARCHITECTURE.md` §9.3).
///
/// The type is a candidate. It has no boot identifier, so it cannot tell
/// apart two readings from different boots. The boot identifier is an open
/// decision (`docs/ARCHITECTURE.md` §19, "Freshness").
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct MonotonicTime(Duration);

impl MonotonicTime {
    /// Wraps the time since the origin of the monotonic clock.
    #[must_use]
    pub const fn from_origin(elapsed: Duration) -> Self {
        Self(elapsed)
    }

    /// Returns the time since the origin of the monotonic clock.
    #[must_use]
    pub const fn since_origin(self) -> Duration {
        self.0
    }
}

/// A reading of the UTC wall clock of the platform
/// (`docs/ARCHITECTURE.md` §15.2).
///
/// The user and the network can change this clock. A freshness decision does
/// not use it alone (`docs/ARCHITECTURE.md` §9.3).
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct UtcTime(Duration);

impl UtcTime {
    /// Wraps the time since 1970-01-01T00:00:00Z.
    #[must_use]
    pub const fn from_unix_epoch(elapsed: Duration) -> Self {
        Self(elapsed)
    }

    /// Returns the time since 1970-01-01T00:00:00Z.
    #[must_use]
    pub const fn since_unix_epoch(self) -> Duration {
        self.0
    }
}

#[cfg(test)]
mod tests;
