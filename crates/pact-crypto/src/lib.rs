// SPDX-License-Identifier: MPL-2.0

//! Provider interfaces and verified compositions (`docs/ARCHITECTURE.md`
//! §4.4).
//!
//! This crate has the native provider interfaces of `docs/ARCHITECTURE.md`
//! §15.2 and the fail-closed provider [`provider::Unsupported`].
//!
//! The crate has no cryptographic operation yet. It will own the
//! compositions of `docs/CRYPTOGRAPHY.md` (`Pact-Sign-1`, `Pact-Seal-1`),
//! built only from the selected libraries and platform providers. No
//! cryptographic library is selected (`docs/CRYPTOGRAPHY.md` §14).

#![forbid(unsafe_code)]

pub mod provider;
