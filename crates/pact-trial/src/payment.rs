// SPDX-License-Identifier: MPL-2.0

//! Exact decimal input and presentation for a payment claim.

use crate::{
    error::{Result, TrialError::Rejected},
    exchange::guard,
};
use pact_protocol::{PaymentClaim, PaymentDetails};
use std::fmt;

/// A draft for a payment request, or the verified terms to show to the user.
/// A display value includes grouping and is never a draft.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialPayment {
    /// Major units in a draft. Display values include the currency code.
    pub amount: String,
    /// The three uppercase letters of the ISO 4217 code.
    pub currency: String,
    /// The exact name of the beneficiary.
    pub beneficiary: String,
    /// The account number. Only a display value has spaces between groups.
    pub account: String,
    /// The exact purpose of the transfer.
    pub purpose: String,
}

impl fmt::Debug for TrialPayment {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TrialPayment(..)")
    }
}

impl TrialPayment {
    pub(crate) fn claim(&self) -> Result<PaymentClaim> {
        PaymentClaim::from_draft(
            &self.amount,
            &self.currency,
            &self.beneficiary,
            &self.account,
            &self.purpose,
        )
        .map_err(|_| Rejected)
    }

    pub(crate) fn display(claim: &PaymentClaim) -> Self {
        let PaymentDetails::BankAccount(account) = &claim.payment_details;
        Self {
            amount: claim.amount_text(),
            currency: claim.amount.currency().code().to_owned(),
            beneficiary: claim.payee_name.as_str().to_owned(),
            account: account.grouped(),
            purpose: claim.purpose.as_str().to_owned(),
        }
    }
}

impl From<&PaymentClaim> for TrialPayment {
    fn from(claim: &PaymentClaim) -> Self {
        let currency = claim.amount.currency();
        let scale = usize::from(currency.minor_unit());
        let width = scale.saturating_add(1);
        let mut amount = format!("{:0width$}", claim.amount.minor());
        if scale > 0 {
            amount.insert(amount.len().saturating_sub(scale), '.');
        }
        let PaymentDetails::BankAccount(account) = &claim.payment_details;
        Self {
            amount,
            currency: currency.code().to_owned(),
            beneficiary: claim.payee_name.as_str().to_owned(),
            account: account.as_str().to_owned(),
            purpose: claim.purpose.as_str().to_owned(),
        }
    }
}

/// Validates a draft and returns the text that the peer will see.
///
/// # Errors
///
/// Rejects invalid terms and amounts that need rounding or exceed the wire limit.
#[uniffi::export]
pub fn trial_payment_preview(payment: TrialPayment) -> Result<TrialPayment> {
    guard(move || Ok(TrialPayment::display(&payment.claim()?)))
}

#[cfg(test)]
mod tests;
