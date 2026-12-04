// SPDX-License-Identifier: MPL-2.0

//! States of pairing, requests, responses, and events
//! (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the protocol state machines: each transition between
//! the pending, completed, revoked, and uncertain states
//! (`docs/ARCHITECTURE.md` §4.2, §9.1), and the commit of a result before its
//! release (`docs/ARCHITECTURE.md` §9.4).
//!
//! At this time it has the review model of an incoming request,
//! [`PreparedApproval`] (`docs/ARCHITECTURE.md` §15.5), and the typed values
//! of its terms: critical text, amounts with the formatting rules of
//! `docs/DESIGN.md` §6.1, and payment details. The request parser, the
//! signatures, and the operation states are not implemented. The protocol is
//! not frozen (`docs/ARCHITECTURE.md` §18.1).

#![forbid(unsafe_code)]
#![deny(missing_docs)]

mod money;
mod payment;
mod request;
mod review;
mod text;

pub use money::{Amount, Currency, FormattingRules};
pub use payment::{BankAccount, PaymentDetails};
pub use request::{ApprovalRequest, ClaimIntent, Intent};
pub use review::{
    AuthorizationPrompts, Decision, FreshnessProfile, KeyDataStatus, PaymentClaim,
    PermittedDecisions, PreparedApproval, Review, ReviewTerms,
};
pub use text::CriticalText;
