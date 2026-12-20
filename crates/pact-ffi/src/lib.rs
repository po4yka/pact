// SPDX-License-Identifier: MPL-2.0

//! Narrow application interface and callbacks (`docs/ARCHITECTURE.md` §4.4,
//! §15).
//!
//! `UniFFI` generates the Swift and Kotlin bindings from this crate. The
//! applications use [`core_info`] for capability information,
//! [`probe_secure_storage`] for the public provider probe, and [`VaultController`]
//! for foreground operations on the encrypted local vault. [`PreparedApproval`]
//! is the review model of an incoming request, and [`ApprovalResult`] is the
//! result of a response; no exported call returns them yet.
//!
//! Rules of the boundary (`docs/ARCHITECTURE.md` §15.6):
//!
//! - Each exported call returns `Result<_, PactError>`.
//! - A panic does not cross the ABI. Each exported call runs inside the
//!   panic boundary of this crate, which converts a panic to
//!   [`PactError::InternalFailure`].
//! - In a release build, the panic boundary installs the panic hook of this
//!   library at the start of the first exported call. The hook writes only
//!   the source file and the line of a panic, never the panic message.
//! - The exported surface has typed operations only. It has no call that
//!   signs arbitrary bytes (`docs/ARCHITECTURE.md` §15.1).

#![deny(missing_docs)]

mod approval;
mod boundary;
mod error;
mod info;
mod journal;
pub use journal::{JournalAccess, JournalCapacity, JournalContact, JournalOperation, JournalPhase};
mod lifecycle;
pub use lifecycle::{JournalNextAction, OperationStage, operation_guidance};
mod pairing;
mod result;
mod review;
mod storage;
mod vault;
pub use vault::{
    VaultBootTime, VaultClockProvider, VaultController, VaultEntry, VaultFilesProvider, VaultStatus,
};

pub use approval::{
    PaymentDraft, PaymentField, ReleaseApprovalPolicy, invalid_payment_field, payment_preview,
    release_approval_policy,
};
pub use error::PactError;
pub use info::{CoreInfo, ProfileDescriptor, ProfilePurpose, ProfileStatus, core_info};
pub use pairing::ComparisonCode;
pub use result::{ApprovalResult, ContactLink, FactStatus, FactSubject, IntentKind, ResultFact};
pub use review::{
    Decision, FreshnessProfile, KeyDataStatus, PaymentClaim, PaymentDetails, PreparedApproval,
    PreparedOperationId, ReviewTerms, TrustState,
};
pub use storage::{
    AccessPolicy, ProtectionLevel, SecretItem, SecretItemLength, SecureStorageProvider,
    probe_secure_storage, secret_item_lengths,
};

/// The candidate trial path of ADR-038, for debug and trial builds only. The
/// re-export keeps its `UniFFI` scaffolding in the library of this crate.
#[cfg(feature = "trial")]
pub use pact_trial;

uniffi::setup_scaffolding!();
