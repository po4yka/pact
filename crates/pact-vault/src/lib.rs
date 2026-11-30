// SPDX-License-Identifier: MPL-2.0

//! AEAD records, transactions, journal, and export
//! (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the encrypted local state of `docs/ARCHITECTURE.md`
//! §10 and the candidate profile `Pact-Vault-1` (`docs/CRYPTOGRAPHY.md` §9).
//!
//! The crate has no code yet. The storage engine and the cryptographic
//! library are not selected (`docs/ARCHITECTURE.md` §19, "State format" and
//! "Portable backend").

#![forbid(unsafe_code)]
