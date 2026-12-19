// SPDX-License-Identifier: MPL-2.0

//! Provider interfaces and verified compositions (`docs/ARCHITECTURE.md`
//! §4.4).
//!
//! This crate has the native provider interfaces of `docs/ARCHITECTURE.md`
//! §15.2, the fail-closed provider [`provider::Unsupported`], the secret
//! buffer type [`secret::SecretBytes`], and the checked operations of the
//! platform secure storage in [`secure_storage`].
//!
//! The selected local vault composition is in [`vault`]. The verification of
//! the two signatures of `Pact-Sign-1` is in [`signature`]. Capsule processing
//! requires its own provider decision (`docs/CRYPTOGRAPHY.md` §14).

#![forbid(unsafe_code)]

pub mod portable;
pub mod provider;
pub mod secret;
pub mod secure_storage;
pub mod signature;
pub mod vault;
