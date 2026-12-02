// SPDX-License-Identifier: MPL-2.0

//! The local encrypted vault of Pact (ARCHITECTURE §10).

#![forbid(unsafe_code)]

mod controller;
mod database;
mod snapshot;

pub use controller::{Vault, VaultStatus};
