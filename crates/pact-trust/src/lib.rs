// SPDX-License-Identifier: MPL-2.0

//! Contacts, device sets, versions, and revocations
//! (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the trust state of `docs/ARCHITECTURE.md` §5 and §11:
//! the pinned key bundles of each contact, the governing events, and the
//! trust head.
//!
//! The crate has no code yet. The trust head and the event formats are open
//! decisions (`docs/ARCHITECTURE.md` §19).

#![forbid(unsafe_code)]
