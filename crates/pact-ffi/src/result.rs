// SPDX-License-Identifier: MPL-2.0

//! The result of a response as separate facts
//! (`docs/ARCHITECTURE.md` §16.5, `docs/DESIGN.md` §5.3).
//!
//! The records are the FFI form of [`pact_protocol::ResponseResult`].
//! The UI shows the facts in their order, and before the list it repeats the
//! fact at [`ApprovalResult::headline`]. It does not merge the facts into one
//! mark.
//!
//! No exported call returns these records yet. The call that returns them
//! converts only a result that the operation store committed
//! (`docs/ARCHITECTURE.md` §9.2, item 5), and that store is open
//! (`docs/adr/0037-core-api-for-review-and-result.md`). The applications
//! build the records directly for previews and tests.

use crate::review::{Decision, FreshnessProfile, KeyDataStatus};

/// The result of a response.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct ApprovalResult {
    /// The facts in the order of `docs/ARCHITECTURE.md` §16.5.
    pub facts: Vec<ResultFact>,
    /// The position in `facts` of the fact that the screen repeats before
    /// the list: the failed fact, or else the first fact that needs
    /// attention. It is absent when each fact is confirmed.
    pub headline: Option<u32>,
    /// The signed decision if Rust accepted the response. It is absent when
    /// a check rejected the response.
    pub decision: Option<Decision>,
}

/// One fact of a result and its status.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Record)]
pub struct ResultFact {
    /// What the fact is about.
    pub subject: FactSubject,
    /// The status of the fact.
    pub status: FactStatus,
}

/// What a fact of a result is about.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum FactSubject {
    /// The link to the contact.
    ContactLink {
        /// How this device verified the link.
        link: ContactLink,
    },
    /// The response is from the permitted device of the contact.
    ResponseOwner,
    /// The decision for the intent of the request.
    Meaning {
        /// The intent type of the request.
        intent: IntentKind,
        /// The signed decision. It is absent when Rust did not accept the
        /// binding of the response.
        decision: Option<Decision>,
    },
    /// The freshness of the response.
    Freshness {
        /// The freshness profile of the request.
        profile: FreshnessProfile,
        /// The delay between the request and the response in whole seconds.
        /// Only the deferred profile has it: its freshness depends on the
        /// clock of this device.
        delay_seconds: Option<u64>,
    },
    /// How current the key data of the contact is.
    KeyData {
        /// The status of the key data.
        status: KeyDataStatus,
    },
    /// An additional proof of a trusted display was verified. A result has
    /// this fact only after that verification.
    TrustedDisplay,
}

/// The status of one fact of a result.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum FactStatus {
    /// Rust checked the fact, and the check passed.
    Confirmed,
    /// The fact is true. The user must know it before the user trusts the
    /// result.
    NeedsAttention,
    /// Rust checked the fact, and the check rejected the response.
    Failed,
    /// Rust did not check the fact, because an earlier check failed.
    NotChecked,
}

/// How this device verified the link to the contact.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum ContactLink {
    /// The keys were verified in person.
    VerifiedInPerson,
    /// The link is not verified in person.
    NotVerified,
}

/// The intent type of a request (`docs/ARCHITECTURE.md` §7.1).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum IntentKind {
    /// A check that a trusted device answers.
    ContactCheck,
    /// A confirmation that the requester asked for a payment.
    ClaimConfirmation,
    /// A confirmation that a number or an account is that of the responder.
    DetailsConfirmation,
    /// The opinion of the responder on a transfer. An approval is no
    /// permission to pay.
    PaymentOpinion,
}
