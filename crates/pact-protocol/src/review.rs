// SPDX-License-Identifier: MPL-2.0

//! The immutable review model of an incoming request
//! (`docs/ARCHITECTURE.md` §7.6, §15.5; `docs/DESIGN.md` §5.2).

use pact_types::{ErrorCategory, OperationId, OperationToken, UtcTime};

use crate::money::{Amount, FormattingRules};
use crate::payment::PaymentDetails;
use crate::text::CriticalText;

/// A decision of the addressee (`docs/ARCHITECTURE.md` §7.2, §7.8).
///
/// A decline is a separate signed decision. It is never an approval.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Decision {
    /// The addressee approves the exact terms.
    Approve,
    /// The addressee declines the request.
    Decline,
}

/// The decisions that a request permits (`allowed_decisions` of
/// `docs/ARCHITECTURE.md` §7.2): a set that is not empty.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct PermittedDecisions {
    approve: bool,
    decline: bool,
}

impl PermittedDecisions {
    /// Makes the set from the decisions of a request.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] for an empty list or a list
    /// with a decision more than once.
    pub fn new(decisions: &[Decision]) -> Result<Self, ErrorCategory> {
        let mut set = Self {
            approve: false,
            decline: false,
        };
        for decision in decisions {
            let slot = match decision {
                Decision::Approve => &mut set.approve,
                Decision::Decline => &mut set.decline,
            };
            if *slot {
                return Err(ErrorCategory::MalformedInput);
            }
            *slot = true;
        }
        if set.approve || set.decline {
            Ok(set)
        } else {
            Err(ErrorCategory::MalformedInput)
        }
    }

    /// Returns true if the set has the decision.
    #[must_use]
    pub const fn contains(self, decision: Decision) -> bool {
        match decision {
            Decision::Approve => self.approve,
            Decision::Decline => self.decline,
        }
    }

    /// Returns the decisions of the set in a fixed order: approve, then
    /// decline.
    pub fn iter(self) -> impl Iterator<Item = Decision> {
        [Decision::Approve, Decision::Decline]
            .into_iter()
            .filter(move |decision| self.contains(*decision))
    }
}

/// The freshness profile of a request (`docs/ARCHITECTURE.md` §9.3).
///
/// Both intent types of this model permit both profiles.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum FreshnessProfile {
    /// The users are in contact at the same time, and the wait period is
    /// short.
    Interactive,
    /// The response can take hours, and freshness depends on the wall clock.
    Deferred,
}

/// How current the key data of the requester is
/// (`docs/ARCHITECTURE.md` §15.5, `docs/DESIGN.md` §5.2 item 4).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum KeyDataStatus {
    /// The key data is current.
    Current,
    /// The key data is not fully current, and the review shows a warning.
    NotCurrent,
}

/// The number of system authorization prompts of a decision
/// (`docs/DESIGN.md` §5.2.3, rule 1).
///
/// The count is 1 or 2: one prompt for each key of the hybrid signature at
/// most. The device spike measures the count on each platform.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct AuthorizationPrompts(u8);

impl AuthorizationPrompts {
    /// The maximum count.
    pub const MAX: u8 = 2;

    /// Wraps a count from 1 to [`AuthorizationPrompts::MAX`].
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] for 0 or a count over the
    /// maximum.
    pub const fn new(count: u8) -> Result<Self, ErrorCategory> {
        if count == 0 || count > Self::MAX {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self(count))
    }

    /// Returns the count.
    #[must_use]
    pub const fn get(self) -> u8 {
        self.0
    }
}

/// The terms of a `claim_confirmation` for a payment request
/// (`docs/ARCHITECTURE.md` §7.3): the requester asks the addressee to confirm
/// that the requester asked for this payment. A confirmation is not a
/// payment.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct PaymentClaim {
    /// The amount and the currency.
    pub amount: Amount,
    /// The formatting rules that the intent carries.
    pub rules: FormattingRules,
    /// The name of the payee.
    pub payee_name: CriticalText,
    /// The full payment details of the payee.
    pub payment_details: PaymentDetails,
    /// The exact purpose of the payment.
    pub purpose: CriticalText,
}

impl PaymentClaim {
    /// Returns the text of the amount by the rules of the intent.
    #[must_use]
    pub fn amount_text(&self) -> String {
        self.amount.format(self.rules)
    }
}

/// The terms of the intent, by intent type (`docs/ARCHITECTURE.md` §7.1).
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub enum ReviewTerms {
    /// `contact_check`: a response of a trusted device to a fresh request. It
    /// has no terms.
    ContactCheck,
    /// `claim_confirmation` of a payment request.
    ClaimConfirmation(PaymentClaim),
}

/// The facts that the review screen shows (`docs/ARCHITECTURE.md` §15.5).
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct Review {
    /// The local name of the contact who asks.
    pub requester: CriticalText,
    /// The terms of the intent.
    pub terms: ReviewTerms,
    /// The freshness profile of the request.
    pub freshness: FreshnessProfile,
    /// The deadline of the request on the wall clock.
    pub expires_at: UtcTime,
    /// How current the key data of the requester is.
    pub key_data: KeyDataStatus,
    /// The decisions that the request permits.
    pub decisions: PermittedDecisions,
    /// The number of system prompts of a decision.
    pub authorization_prompts: AuthorizationPrompts,
    /// True if the user committed an approval before. It selects the full or
    /// the short transferability text (`docs/DESIGN.md` §5.2.1).
    pub first_approval_committed: bool,
}

/// A request that is ready for the review of the user
/// (`docs/ARCHITECTURE.md` §15.5).
///
/// The model is immutable. Its token binds it to the request hash. The UI
/// shows the review and passes back only the operation ID and the selected
/// decision ([`PreparedApproval::select`]).
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct PreparedApproval {
    token: OperationToken,
    review: Review,
}

impl PreparedApproval {
    /// Binds the review to the token of its operation. The
    /// `immutable_payload_hash` of the token is the request hash.
    #[must_use]
    pub const fn new(token: OperationToken, review: Review) -> Self {
        Self { token, review }
    }

    /// Returns the identifier of the prepared operation.
    #[must_use]
    pub const fn operation_id(&self) -> OperationId {
        self.token.operation_id
    }

    /// Returns the token of the operation.
    #[must_use]
    pub const fn token(&self) -> &OperationToken {
        &self.token
    }

    /// Returns the facts of the review.
    #[must_use]
    pub const fn review(&self) -> &Review {
        &self.review
    }

    /// Checks the selection of the user: the decision MUST be a permitted
    /// decision of this operation (`docs/ARCHITECTURE.md` §15.1).
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::StaleState`] for the identifier of a different
    /// operation, and [`ErrorCategory::MalformedInput`] for a decision that
    /// the request does not permit.
    pub fn select(
        &self,
        operation_id: OperationId,
        decision: Decision,
    ) -> Result<Decision, ErrorCategory> {
        if operation_id != self.token.operation_id {
            return Err(ErrorCategory::StaleState);
        }
        if !self.review.decisions.contains(decision) {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(decision)
    }
}

#[cfg(test)]
mod tests;
