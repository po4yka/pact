// SPDX-License-Identifier: MPL-2.0

//! Candidate trial path of ADR-038 for the main flows.
//!
//! This crate is a candidate of ADR-038 and is for debug and trial builds
//! only. A release build of `pact-ffi` does not contain it: the Cargo feature
//! `trial` of `pact-ffi` is not a default feature, and
//! `tools/check_release_features.py` fails when the release graph has this
//! crate or `hpke`.
//!
//! The crate moves the contact check of the Stage B crate
//! (`tools/compatibility/approval-exchange`): the candidate pairing and the
//! capsules. It does not move the quorum, the second-device admission, the
//! attestation, or the recipient key rotation. Contacts are in the memory of
//! the session only, so the crate stores nothing that a release build reads.
//!
//! The `UniFFI` namespace is `pact_trial`. Each exported name has the prefix
//! `Trial`.

#![deny(missing_docs)]

#[allow(
    dead_code,
    reason = "Step 2 of the trial path sends and receives requests with it"
)]
mod capsule;
mod error;
mod exchange;
mod identity;
mod native;
#[allow(
    dead_code,
    reason = "Step 2 of the trial path sends and receives requests with it"
)]
mod pair;
mod pairing;
mod session;

pub use error::TrialError;
pub use exchange::{TrialComparison, TrialContact, TrialExchange};
pub use native::{TrialClock, TrialNative, TrialPublicKeys};

uniffi::setup_scaffolding!("pact_trial");

#[cfg(test)]
mod tests;
