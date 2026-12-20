// SPDX-License-Identifier: MPL-2.0

//! The local encrypted vault of Pact (ARCHITECTURE §10).

#![forbid(unsafe_code)]

mod controller;
pub mod journal;
mod recipient;
pub use recipient::{BootTime, Side};
mod database;
#[cfg(feature = "test-exchange")]
mod quorum;
mod snapshot;
#[cfg(feature = "test-exchange")]
pub use quorum::{TrialPolicy, TrialResult};

pub use controller::{Vault, VaultEntry, VaultStatus};

/// Checks canonical round trips for the local generation index in the fuzz target.
///
/// # Errors
///
/// Rejects malformed, conflicting or unbounded local state.
#[cfg(feature = "test-index")]
pub fn round_trip_index(bytes: &[u8]) -> Result<Vec<u8>, pact_types::ErrorCategory> {
    let index = recipient::Index::read(bytes)?;
    let mut w = pact_codec::Writer::default();
    index.write(&mut w)?;
    Ok(w.finish())
}

#[cfg(feature = "test-exchange")]
mod admission;
#[cfg(feature = "test-exchange")]
pub(crate) use admission::{ADMISSION_LIMIT, AdmissionRecord};
