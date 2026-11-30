// SPDX-License-Identifier: MPL-2.0

//! Capsules, outbox, inbox, and redelivery (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the capsule framing and the queues of
//! `docs/ARCHITECTURE.md` §8. A redelivery sends the stored bytes
//! (`docs/ARCHITECTURE.md` §9.5).
//!
//! The crate has no code yet. The capsule representations and the local
//! channel are open decisions (`docs/ARCHITECTURE.md` §19).

#![forbid(unsafe_code)]
