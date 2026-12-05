// SPDX-License-Identifier: MPL-2.0

mod api;
mod attestation;
mod capsule;
mod identity;
mod journal;
mod pair;
mod pairing;
mod session;

pub use api::{Exchange, ExchangeClock, ExchangeError, ExchangeNative, PublicKeys};

uniffi::setup_scaffolding!();

#[cfg(test)]
mod tests;
