// SPDX-License-Identifier: MPL-2.0

//! Local drafts and the admission rules for the release applications.

use crate::{PactError, PaymentClaim, ProfileDescriptor, boundary::guard};
use pact_types::{ProfileId, ProfileStatus};
use std::fmt;

/// User input for a local preview. These fields do not grant approval.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct PaymentDraft {
    /// Decimal amount in major units, without grouping.
    pub amount: String,
    /// The uppercase ISO 4217 code.
    pub currency: String,
    /// The exact name of the payee.
    pub beneficiary: String,
    /// A bank account without spaces.
    pub account: String,
    /// The exact purpose of the payment.
    pub purpose: String,
}

impl fmt::Debug for PaymentDraft {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("PaymentDraft(..)")
    }
}

/// The invalid field of a local payment draft. Contains no input values.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum PaymentField {
    /// Decimal amount.
    Amount,
    /// ISO 4217 code.
    Currency,
    /// Payee name.
    Beneficiary,
    /// Bank account.
    Account,
    /// Payment purpose.
    Purpose,
}

/// Checks the same draft as the payment preview. Returns no field on success.
///
/// # Errors
///
/// A core failure is separate from an invalid field.
#[uniffi::export]
pub fn invalid_payment_field(draft: PaymentDraft) -> Result<Option<PaymentField>, PactError> {
    use pact_protocol::PaymentField as Field;
    use pact_types::ErrorCategory::{MalformedInput, UnsupportedCapability};
    guard(move || {
        match pact_protocol::PaymentClaim::check_draft(
            &draft.amount,
            &draft.currency,
            &draft.beneficiary,
            &draft.account,
            &draft.purpose,
        ) {
            Ok(_) => Ok(None),
            Err((field, MalformedInput | UnsupportedCapability)) => Ok(Some(match field {
                Field::Amount => PaymentField::Amount,
                Field::Currency => PaymentField::Currency,
                Field::Beneficiary => PaymentField::Beneficiary,
                Field::Account => PaymentField::Account,
                Field::Purpose => PaymentField::Purpose,
            })),
            Err((_, error)) => Err(error.into()),
        }
    })
}

/// The release policy of this build. The trial feature cannot change it.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct ReleaseApprovalPolicy {
    /// Whether this core admits production exchanges.
    pub can_exchange: bool,
    /// The required profiles that still need review.
    pub blocking_profiles: Vec<ProfileDescriptor>,
    /// Maximum retention of full terms for a committed history entry, in days.
    pub terms_days: u32,
}

/// Checks the draft and formats the exact terms for display. This call
/// needs no contact or key. It stores nothing and signs nothing.
///
/// # Errors
///
/// Rejects a malformed draft or a currency with no applicable minor unit.
#[uniffi::export]
pub fn payment_preview(draft: PaymentDraft) -> Result<PaymentClaim, PactError> {
    guard(move || {
        let claim = pact_protocol::PaymentClaim::from_draft(
            &draft.amount,
            &draft.currency,
            &draft.beneficiary,
            &draft.account,
            &draft.purpose,
        )?;
        Ok((&claim).into())
    })
}

/// Returns the release policy from the compiled profile registry.
/// A local implementation of a candidate does not admit an exchange.
///
/// # Errors
///
/// Returns an internal failure if the retention period is out of range.
#[uniffi::export]
pub fn release_approval_policy() -> Result<ReleaseApprovalPolicy, PactError> {
    guard(|| {
        let mut blocking_profiles = Vec::new();
        for profile in ProfileId::ALL {
            match profile.status() {
                ProfileStatus::Candidate | ProfileStatus::ImplementedCandidate => {
                    blocking_profiles.push(profile.into());
                }
            }
        }
        Ok(ReleaseApprovalPolicy {
            can_exchange: blocking_profiles.is_empty(),
            blocking_profiles,
            terms_days: u32::try_from(pact_trust::TERMS_MILLIS / 86_400_000)
                .map_err(|_| PactError::InternalFailure)?,
        })
    })
}

#[cfg(test)]
mod tests;
