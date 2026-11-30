// SPDX-License-Identifier: MPL-2.0

//! Permissions, key requirements, and freshness requirements
//! (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the checks of permissions, key requirements, and
//! freshness (`docs/ARCHITECTURE.md` §4.2, §9.3).
//!
//! The crate has no code yet. The freshness rules are an open decision
//! (`docs/ARCHITECTURE.md` §19, "Freshness" and "Deferred freshness").

#![forbid(unsafe_code)]
