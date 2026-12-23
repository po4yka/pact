// SPDX-License-Identifier: MPL-2.0

mod admission;
pub use admission::{AdmissionAction, AdmissionRole, AdmissionStep, AdmissionView};
mod api;
mod attestation;
mod capsule;
mod identity;
mod journal;
mod pair;
mod pairing;
mod quorum;
mod session;
pub use quorum::{QuorumResult, QuorumReview, QuorumRole, QuorumScope};

pub use api::{
    Authorization, ContactDecision, ContactResult, Exchange, ExchangeClock, ExchangeError,
    ExchangeNative, PublicKeys,
};

uniffi::setup_scaffolding!();

#[cfg(test)]
mod tests;
