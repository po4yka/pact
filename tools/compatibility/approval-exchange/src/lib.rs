// SPDX-License-Identifier: MPL-2.0

mod admission;
pub use admission::{AdmissionAction, AdmissionRole, AdmissionView};
mod api;
mod attestation;
mod capsule;
mod identity;
mod journal;
mod pair;
mod pairing;
mod quorum;
mod session;
pub use quorum::{QuorumResult, QuorumRole, QuorumScope};

pub use api::{
    Authorization, ContactDecision, ContactResult, Exchange, ExchangeClock, ExchangeError,
    ExchangeLanguage, ExchangeNative, PublicKeys,
};

uniffi::setup_scaffolding!();

#[cfg(test)]
mod tests;
