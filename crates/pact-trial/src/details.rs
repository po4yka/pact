// SPDX-License-Identifier: MPL-2.0

//! The request types of ADR-053 that the trial offers: the confirmation of new
//! details and the second opinion on a payment.

use crate::{
    TrialError::Rejected, TrialExchange, TrialPayment, TrialReviewTerms, error::Result,
    exchange::guard,
};
use pact_protocol::{BankAccount, ContactDetail, CriticalText, PaymentOpinion, PhoneNumber};
use std::fmt;

/// The longest name of the party that asks for the money, in bytes.
pub(crate) const REQUESTER_LEN: usize = 128;

/// The value that the requester asks the contact to confirm as their own. An
/// approval changes no contact and saves no number.
#[derive(Clone, PartialEq, Eq, uniffi::Enum)]
pub enum TrialContactDetail {
    /// `+` and 1 to 15 digits.
    PhoneNumber {
        /// The exact number.
        number: String,
    },
    /// A bank account number or an IBAN.
    BankAccount {
        /// The exact value. Only a display value has spaces between groups.
        account: String,
    },
}

/// A transfer that somebody asks the requester to make.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialPaymentOpinion {
    /// The terms of the transfer.
    pub payment: TrialPayment,
    /// Who asks for the money, in the words of the requester. Pact cannot
    /// check it.
    pub claimed_requester: String,
}

impl fmt::Debug for TrialContactDetail {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TrialContactDetail(..)")
    }
}

impl fmt::Debug for TrialPaymentOpinion {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TrialPaymentOpinion(..)")
    }
}

impl TrialContactDetail {
    pub(crate) fn checked(&self) -> Result<ContactDetail> {
        Ok(match self {
            Self::PhoneNumber { number } if number.len() <= PhoneNumber::MAX_LEN => {
                ContactDetail::PhoneNumber(PhoneNumber::new(number.clone())?)
            }
            Self::BankAccount { account } if account.len() <= BankAccount::MAX_LEN => {
                ContactDetail::BankAccount(BankAccount::new(account.clone())?)
            }
            _ => return Err(Rejected),
        })
    }

    pub(crate) fn display(detail: &ContactDetail) -> Self {
        match detail {
            ContactDetail::BankAccount(account) => Self::BankAccount {
                account: account.grouped(),
            },
            ContactDetail::PhoneNumber(_) => detail.into(),
        }
    }
}

impl From<&ContactDetail> for TrialContactDetail {
    fn from(detail: &ContactDetail) -> Self {
        match detail {
            ContactDetail::PhoneNumber(number) => Self::PhoneNumber {
                number: number.as_str().to_owned(),
            },
            ContactDetail::BankAccount(account) => Self::BankAccount {
                account: account.as_str().to_owned(),
            },
        }
    }
}

impl TrialPaymentOpinion {
    pub(crate) fn checked(&self) -> Result<PaymentOpinion> {
        let requester = &self.claimed_requester;
        if requester.len() > REQUESTER_LEN || requester.trim() != requester {
            return Err(Rejected);
        }
        Ok(PaymentOpinion {
            claim: self.payment.claim()?,
            claimed_requester: CriticalText::new(requester.clone())?,
        })
    }

    pub(crate) fn display(opinion: &PaymentOpinion) -> Self {
        Self {
            payment: TrialPayment::display(&opinion.claim),
            claimed_requester: opinion.claimed_requester.as_str().to_owned(),
        }
    }
}

impl From<&PaymentOpinion> for TrialPaymentOpinion {
    fn from(opinion: &PaymentOpinion) -> Self {
        Self {
            payment: (&opinion.claim).into(),
            claimed_requester: opinion.claimed_requester.as_str().to_owned(),
        }
    }
}

impl TrialReviewTerms {
    /// Turns the draft form of the terms into the form that a screen shows.
    pub(crate) fn displayed(self) -> Result<Self> {
        Ok(match self {
            Self::DetailsConfirmation { detail } => Self::DetailsConfirmation {
                detail: TrialContactDetail::display(&detail.checked()?),
            },
            Self::PaymentOpinion { opinion } => Self::PaymentOpinion {
                opinion: TrialPaymentOpinion::display(&opinion.checked()?),
            },
            other => other,
        })
    }

    /// Accepts only the terms of new details and of an opinion on a payment.
    fn check_draft(&self) -> Result<()> {
        match self {
            Self::DetailsConfirmation { detail } => detail.checked().map(drop),
            Self::PaymentOpinion { opinion } => opinion.checked().map(drop),
            _ => Err(Rejected),
        }
    }
}

/// Validates the draft of new details or of an opinion on a payment and returns
/// the text that the contact will see.
///
/// # Errors
///
/// Rejects invalid values and other request types.
#[uniffi::export]
pub fn trial_terms_preview(terms: TrialReviewTerms) -> Result<TrialReviewTerms> {
    guard(move || {
        terms.check_draft()?;
        terms.displayed()
    })
}

#[uniffi::export]
impl TrialExchange {
    /// Asks a contact to confirm new details or to give an opinion on a
    /// payment. A deferred request has a deadline of 24 hours.
    ///
    /// # Errors
    ///
    /// Rejects invalid values and other request types before the first prompt.
    /// The same session remains available for a corrected draft. `NotOpen` for
    /// a remote contact in its wait. Other errors match `request` and
    /// `request_deferred`.
    pub fn request_terms(&self, terms: TrialReviewTerms, deferred: bool) -> Result<Vec<u8>> {
        guard(move || {
            self.check()?;
            terms.check_draft()?;
            if deferred {
                self.deferred(&terms)
            } else {
                self.run(|s| s.request(self, &terms))
            }
        })
    }
}
