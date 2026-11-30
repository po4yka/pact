// SPDX-License-Identifier: MPL-2.0

//! States of pairing, requests, responses, and events
//! (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the protocol state machines: each transition between
//! the pending, completed, revoked, and uncertain states
//! (`docs/ARCHITECTURE.md` §4.2, §9.1), and the commit of a result before its
//! release (`docs/ARCHITECTURE.md` §9.4).
//!
//! The crate has no code yet. The protocol is not frozen
//! (`docs/ARCHITECTURE.md` §18.1).

#![forbid(unsafe_code)]
#![deny(missing_docs)]
