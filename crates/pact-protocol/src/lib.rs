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
//! [`PreparedApproval`] (`docs/ARCHITECTURE.md` §15.5), the typed values of
//! its terms (critical text, amounts with the formatting rules of
//! `docs/DESIGN.md` §6.1, and payment details), the candidate request payload
//! [`ApprovalRequest`], and its signed object [`SignedRequest`]. The module
//! [`pairing`] has the candidate messages of a pairing in person and their
//! checks, and [`admission`] has those of the admission of a second device.
//! The module [`trust`] verifies trust events and self-revocations and
//! commits them in the encrypted journal. The capsule and the operation
//! states are not implemented. The protocol is not frozen (`docs/ARCHITECTURE.md` §18.1).

#![forbid(unsafe_code)]
#![deny(missing_docs)]

mod action;
pub mod admission;
pub mod confirmation;
pub mod decision;
mod details;
mod money;
mod outcome;
pub mod pairing;
mod payment;
mod request;
mod review;
mod signed;
mod text;
pub mod trust;

pub use action::{ActionKind, DeviceTarget, FamilyAction};
pub use details::{ContactDetail, PhoneNumber};
pub use money::{Amount, Currency, FormattingRules};
pub use outcome::{
    ContactLink, Fact, FactStatus, IntentKind, ResponseResult, ResultContext, ResultFact,
};
pub use payment::{BankAccount, PaymentDetails, PaymentField};
pub use request::{
    ApprovalRequest, CallChannel, ClaimIntent, Intent, PaymentOpinion, RequiredProfiles,
};
pub use review::{
    AuthorizationPrompts, Decision, FreshnessProfile, KeyDataStatus, LocalReview, PaymentClaim,
    PermittedDecisions, PreparedApproval, Review, ReviewTerms, SessionBinding, TrustState,
};
pub use signed::{PinnedSigningBundle, SignedRequest, TrustHead, VerifiedRequest};
pub use signed::{binding, response};
pub use text::CriticalText;
