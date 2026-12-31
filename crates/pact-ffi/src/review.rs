// SPDX-License-Identifier: MPL-2.0

//! The review model that the review screen shows
//! (`docs/ARCHITECTURE.md` §15.5, `docs/DESIGN.md` §5.2).
//!
//! The records are immutable copies of [`pact_protocol::PreparedApproval`].
//! The Rust core formats each critical value, so the UI shows the text
//! without a change (`docs/DESIGN.md` §6.1). The operation token stays in
//! Rust: the UI passes back only the operation ID and the decision.
//!
//! The local draft preview returns a formatted payment claim. It cannot
//! produce a prepared operation or approve a request.
//! A later call that takes an operation ID back from the UI checks it again
//! in Rust: an ID that is not exactly 32 bytes, or that is not the ID of a
//! prepared operation, is a rejection.
//!
//! The `Debug` output of a record that holds terms does not contain them
//! (`docs/ARCHITECTURE.md` §15.6). The generated Swift and Kotlin types print
//! each field, so the applications MUST NOT log these records.

use core::fmt;
use std::time::SystemTime;

use pact_protocol::{PaymentDetails as CorePaymentDetails, ReviewTerms as CoreReviewTerms};

use crate::error::PactError;

/// A request that is ready for the review of the user.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct PreparedApproval {
    /// The identifier of the prepared operation.
    pub operation_id: PreparedOperationId,
    /// The local name of the contact who asks.
    pub requester: String,
    /// The local name of the device of the contact who asks. The contact
    /// header shows it (`docs/DESIGN.md` §4).
    pub requester_device: String,
    /// The trust state of the contact who asks. The contact header shows it
    /// (`docs/DESIGN.md` §3.2, §4).
    pub requester_trust: TrustState,
    /// The terms of the intent.
    pub terms: ReviewTerms,
    /// The freshness profile of the request.
    pub freshness: FreshnessProfile,
    /// The deadline of the request on the wall clock.
    pub expires_at: SystemTime,
    /// How current the key data of the requester is.
    pub key_data: KeyDataStatus,
    /// The permitted decisions, in the order of the decision bar. The list
    /// is not empty.
    pub permitted_decisions: Vec<Decision>,
    /// The number of system authorization prompts of a decision: 1 or 2.
    pub authorization_prompts: u8,
    /// True if the user committed an approval before. It selects the full or
    /// the short transferability text (`docs/DESIGN.md` §5.2.1).
    pub first_approval_committed: bool,
    /// True if the pinned policy requires a trusted confirmation proof
    /// before the response (`docs/ARCHITECTURE.md` §14.4).
    pub trusted_confirmation_required: bool,
}

/// The identifier of a prepared operation: 32 bytes.
#[derive(Clone, Debug, PartialEq, Eq, Hash, uniffi::Record)]
pub struct PreparedOperationId {
    /// The exact bytes of the identifier.
    pub bytes: Vec<u8>,
}

/// The terms of the intent, by intent type (`docs/ARCHITECTURE.md` §7.1).
#[derive(Clone, PartialEq, Eq, uniffi::Enum)]
pub enum ReviewTerms {
    /// A response of a trusted device to a fresh request. It has no terms.
    ContactCheck,
    /// A confirmation that the responder requested this transfer.
    ClaimConfirmation {
        /// The terms of the payment request.
        claim: PaymentClaim,
    },
    /// A confirmation that a value is the number or the account of the
    /// responder. An approval changes no contact.
    DetailsConfirmation {
        /// The value that the requester asks about.
        detail: ContactDetail,
    },
    /// The opinion of the responder on a transfer. An approval is no
    /// permission to pay.
    PaymentOpinion {
        /// The terms of the transfer.
        claim: PaymentClaim,
        /// Who asks for the money, in the words of the requester. Pact cannot
        /// check it.
        claimed_requester: String,
    },
}

/// A value of the responder, as text that the Rust core formatted.
#[derive(Clone, PartialEq, Eq, uniffi::Enum)]
pub enum ContactDetail {
    /// A phone number in international form.
    PhoneNumber {
        /// The exact number.
        number: String,
    },
    /// A bank account number or an IBAN.
    BankAccount {
        /// The full value in groups of four characters
        /// (`docs/DESIGN.md` §2.2).
        grouped: String,
    },
}

/// The terms of a payment request, as text that the Rust core formatted.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct PaymentClaim {
    /// The amount with its currency code, for example `500.00 GEL` with a
    /// no-break space.
    pub amount: String,
    /// The ISO 4217 code of the currency, for example `GEL`.
    pub currency_code: String,
    /// The name of the payee.
    pub payee_name: String,
    /// The full payment details of the payee.
    pub payment_details: PaymentDetails,
    /// The exact purpose of the payment.
    pub purpose: String,
}

/// The payment details of a payee, by type.
#[derive(Clone, PartialEq, Eq, uniffi::Enum)]
pub enum PaymentDetails {
    /// A bank account number or an IBAN.
    BankAccount {
        /// The full value in groups of four characters
        /// (`docs/DESIGN.md` §2.2).
        grouped: String,
    },
}

/// A decision of the addressee.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum Decision {
    /// The addressee approves the exact terms.
    Approve,
    /// The addressee declines the request.
    Decline,
}

/// The freshness profile of a request (`docs/ARCHITECTURE.md` §9.3).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum FreshnessProfile {
    /// The users are in contact at the same time.
    Interactive,
    /// The response can take hours.
    Deferred,
}

/// How current the key data of the requester is.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum KeyDataStatus {
    /// The key data is current.
    Current,
    /// The key data is not fully current: the review shows a warning.
    NotCurrent,
}

/// The trust state of a contact (`docs/ARCHITECTURE.md` §5.5). The UI maps
/// each state to the role, the label, and the symbol of `docs/DESIGN.md`
/// §3.2. It takes no decision from the state.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrustState {
    /// The binding of the contact to a person is not verified.
    Unverified,
    /// The selected pairing procedure is complete.
    Verified,
    /// New keys or permissions are proposed.
    ChangePending,
    /// It is not confirmed that the available state is current.
    Stale,
    /// The local policy temporarily prohibits use.
    Suspended,
    /// A valid revocation event is known.
    Revoked,
    /// New keys are in verification after loss of access.
    RecoveryPending,
}

impl From<pact_protocol::TrustState> for TrustState {
    fn from(state: pact_protocol::TrustState) -> Self {
        match state {
            pact_protocol::TrustState::Unverified => Self::Unverified,
            pact_protocol::TrustState::Verified => Self::Verified,
            pact_protocol::TrustState::ChangePending => Self::ChangePending,
            pact_protocol::TrustState::Stale => Self::Stale,
            pact_protocol::TrustState::Suspended => Self::Suspended,
            pact_protocol::TrustState::Revoked => Self::Revoked,
            pact_protocol::TrustState::RecoveryPending => Self::RecoveryPending,
        }
    }
}

impl fmt::Debug for PreparedApproval {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("PreparedApproval(..)")
    }
}

impl fmt::Debug for ReviewTerms {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::ContactCheck => f.write_str("ContactCheck"),
            Self::ClaimConfirmation { claim } => {
                write!(f, "ClaimConfirmation {{ claim: {claim:?} }}")
            }
            Self::DetailsConfirmation { detail } => {
                write!(f, "DetailsConfirmation {{ detail: {detail:?} }}")
            }
            Self::PaymentOpinion { .. } => f.write_str("PaymentOpinion(..)"),
        }
    }
}

impl fmt::Debug for PaymentClaim {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("PaymentClaim(..)")
    }
}

impl fmt::Debug for ContactDetail {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::PhoneNumber { .. } => f.write_str("PhoneNumber(..)"),
            Self::BankAccount { .. } => f.write_str("BankAccount(..)"),
        }
    }
}

impl fmt::Debug for PaymentDetails {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::BankAccount { .. } => f.write_str("BankAccount(..)"),
        }
    }
}

impl From<pact_protocol::Decision> for Decision {
    fn from(decision: pact_protocol::Decision) -> Self {
        match decision {
            pact_protocol::Decision::Approve => Self::Approve,
            pact_protocol::Decision::Decline => Self::Decline,
        }
    }
}

impl TryFrom<&pact_protocol::PreparedApproval> for PreparedApproval {
    type Error = PactError;

    fn try_from(approval: &pact_protocol::PreparedApproval) -> Result<Self, Self::Error> {
        let review = approval.review();
        let expires_at = SystemTime::UNIX_EPOCH
            .checked_add(review.expires_at.since_unix_epoch())
            .ok_or(PactError::MalformedInput)?;
        Ok(Self {
            operation_id: PreparedOperationId {
                bytes: approval.operation_id().as_bytes().to_vec(),
            },
            requester: review.requester.as_str().to_owned(),
            requester_device: review.requester_device.as_str().to_owned(),
            requester_trust: review.requester_trust.into(),
            terms: terms(&review.terms)?,
            freshness: match review.freshness {
                pact_protocol::FreshnessProfile::Interactive => FreshnessProfile::Interactive,
                pact_protocol::FreshnessProfile::Deferred => FreshnessProfile::Deferred,
            },
            expires_at,
            key_data: match review.key_data {
                pact_protocol::KeyDataStatus::Current => KeyDataStatus::Current,
                pact_protocol::KeyDataStatus::NotCurrent => KeyDataStatus::NotCurrent,
            },
            permitted_decisions: review.decisions.iter().map(Decision::from).collect(),
            authorization_prompts: review.authorization_prompts.get(),
            first_approval_committed: review.first_approval_committed,
            trusted_confirmation_required: review.trusted_confirmation_required,
        })
    }
}

fn terms(terms: &CoreReviewTerms) -> Result<ReviewTerms, PactError> {
    Ok(match terms {
        CoreReviewTerms::ContactCheck => ReviewTerms::ContactCheck,
        CoreReviewTerms::ClaimConfirmation(claim) => ReviewTerms::ClaimConfirmation {
            claim: claim.into(),
        },
        CoreReviewTerms::DetailsConfirmation(detail) => ReviewTerms::DetailsConfirmation {
            detail: detail.into(),
        },
        CoreReviewTerms::PaymentOpinion(opinion) => ReviewTerms::PaymentOpinion {
            claim: (&opinion.claim).into(),
            claimed_requester: opinion.claimed_requester.as_str().to_owned(),
        },
        CoreReviewTerms::ActionApproval(_)
        | CoreReviewTerms::DeviceAdmission(_)
        | CoreReviewTerms::DeviceRevocation(_)
        | CoreReviewTerms::CallCheck(_) => return Err(PactError::UnsupportedCapability),
    })
}

impl From<&pact_protocol::ContactDetail> for ContactDetail {
    fn from(detail: &pact_protocol::ContactDetail) -> Self {
        match detail {
            pact_protocol::ContactDetail::PhoneNumber(number) => Self::PhoneNumber {
                number: number.as_str().to_owned(),
            },
            pact_protocol::ContactDetail::BankAccount(account) => Self::BankAccount {
                grouped: account.grouped(),
            },
        }
    }
}

impl From<&pact_protocol::PaymentClaim> for PaymentClaim {
    fn from(claim: &pact_protocol::PaymentClaim) -> Self {
        let CorePaymentDetails::BankAccount(account) = &claim.payment_details;
        Self {
            amount: claim.amount_text(),
            currency_code: claim.amount.currency().code().to_owned(),
            payee_name: claim.payee_name.as_str().to_owned(),
            payment_details: PaymentDetails::BankAccount {
                grouped: account.grouped(),
            },
            purpose: claim.purpose.as_str().to_owned(),
        }
    }
}

#[cfg(test)]
mod tests;
