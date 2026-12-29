// SPDX-License-Identifier: MPL-2.0

//! The result of a response as separate facts
//! (`docs/ARCHITECTURE.md` §16.5, `docs/DESIGN.md` §5.3).
//!
//! [`crate::response::ReplyPins::verify_result`] makes a [`ResponseResult`].
//! The facts keep the order of §16.5. Each fact has one status. A check
//! after a failed check is not checked. The model does not reduce the facts
//! to one mark.
//!
//! The result is a model for the UI. It is not committed: an exported call
//! shows it only after the durable commit of the operation
//! (`docs/ARCHITECTURE.md` §9.2, item 5).

use core::time::Duration;

use crate::Decision;
use crate::binding::{AddressedRequest, LocalTime, ResponseBinding};
use crate::request::Intent;
use crate::response::ApprovalKey;
use crate::review::{FreshnessProfile, KeyDataStatus};

/// The status of one fact of a result.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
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
    /// The peer states the fact, and Rust cannot check it. The screen MUST show
    /// it as neutral and not as a success.
    Stated,
}

/// How this device verified the link to the contact
/// (`docs/ARCHITECTURE.md` §5.5).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ContactLink {
    /// The keys were verified in person.
    VerifiedInPerson,
    /// The link is not verified in person.
    NotVerified,
}

/// The intent type of the request (`docs/ARCHITECTURE.md` §7.1).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum IntentKind {
    /// `contact_check`.
    ContactCheck,
    /// `claim_confirmation`.
    ClaimConfirmation,
    /// Consent for one action in the stated scope.
    ActionApproval,
    /// Consent to admit a specific bundle.
    DeviceAdmission,
    /// Consent to revoke a specific device and its bundle.
    DeviceRevocation,
    /// `call_check`. An approval does not identify the person in the call.
    CallCheck,
    /// `details_confirmation`. An approval changes no contact.
    DetailsConfirmation,
    /// `payment_opinion`. An approval says only that the responder does not
    /// object. The screen MUST show it as neutral: it is not a success and not
    /// a permission to pay.
    PaymentOpinion,
}

/// One fact of a result, in the order of `docs/ARCHITECTURE.md` §16.5.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Fact {
    /// The link to the contact.
    ContactLink(ContactLink),
    /// The response is from the permitted device of the contact: both
    /// signatures of its pinned bundle are valid.
    ResponseOwner,
    /// The meaning: the decision for the intent of the request. The decision
    /// is absent when Rust did not accept the binding.
    Meaning {
        /// The intent type of the request.
        intent: IntentKind,
        /// The signed decision.
        decision: Option<Decision>,
    },
    /// The freshness of the response.
    Freshness {
        /// The freshness profile of the request.
        profile: FreshnessProfile,
        /// The delay between the request and the response on the wall clock.
        /// Only the deferred profile has it, because its freshness depends
        /// on the clock of this device.
        delay: Option<Duration>,
    },
    /// How current the key data of the contact is.
    KeyData(KeyDataStatus),
    /// The key that signed an approval. The fact is present only if this
    /// relationship stores a biometric key. It shows which key signed and not
    /// how the other device protects the key (ADR-054).
    Authorization(ApprovalKey),
    /// An additional proof of a trusted display was verified. The fact is
    /// present only after this verification.
    TrustedDisplay,
}

/// A fact and its status.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ResultFact {
    /// The fact.
    pub fact: Fact,
    /// The status of the fact.
    pub status: FactStatus,
}

/// The local facts of a result that the response does not contain.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ResultContext {
    /// The link to the contact, from the contact store.
    pub contact: ContactLink,
    /// How current the key data of the contact is.
    pub key_data: KeyDataStatus,
    /// Whether the user expects the stored biometric key of the contact. The
    /// user can end this expectation, and then an approval with the ordinary
    /// key gives no fact.
    pub expects_biometric_key: bool,
}

/// The check of a response that failed first. The order of the variants is
/// the order of the checks.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub(crate) enum Check {
    /// The size and the two signatures of the response. A failure gives no
    /// result, because nothing authenticated the response.
    Signatures,
    /// The deadline of the local request.
    Deadline,
    /// The binding of the response to the request, the route, the trust
    /// head, the policy, and the confirmation proof.
    Binding,
}

/// The result of a response as separate facts.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct ResponseResult {
    facts: Vec<ResultFact>,
    accepted: Option<Decision>,
}

impl ResponseResult {
    pub(crate) fn new(
        request: &AddressedRequest,
        now: LocalTime,
        context: ResultContext,
        outcome: Result<(&ResponseBinding<'_>, Option<ApprovalKey>), Check>,
    ) -> Self {
        let signed = &request.get().request;
        let failed = outcome.err();
        let (binding, key) = outcome.map_or((None, None), |(binding, key)| (Some(binding), key));
        let decision = binding.map(|accepted| accepted.decision);
        let intent = match signed.intent {
            Intent::ContactCheck => IntentKind::ContactCheck,
            Intent::ClaimConfirmation(_) => IntentKind::ClaimConfirmation,
            Intent::ActionApproval(_) => IntentKind::ActionApproval,
            Intent::DeviceAdmission(_) => IntentKind::DeviceAdmission,
            Intent::DeviceRevocation(_) => IntentKind::DeviceRevocation,
            Intent::CallCheck(_) => IntentKind::CallCheck,
            Intent::DetailsConfirmation(_) => IntentKind::DetailsConfirmation,
            Intent::PaymentOpinion(_) => IntentKind::PaymentOpinion,
        };
        let mut facts = vec![
            local(
                Fact::ContactLink(context.contact),
                context.contact == ContactLink::VerifiedInPerson,
            ),
            checked(Fact::ResponseOwner, failed, Check::Signatures),
            checked(Fact::Meaning { intent, decision }, failed, Check::Binding),
            freshness(request, now, failed),
            local(
                Fact::KeyData(context.key_data),
                context.key_data == KeyDataStatus::Current,
            ),
        ];
        if decision == Some(Decision::Approve) {
            facts.extend(authorization(key, context.expects_biometric_key));
        }
        if binding.is_some_and(|accepted| accepted.confirmation.is_some()) {
            facts.push(ResultFact {
                fact: Fact::TrustedDisplay,
                status: FactStatus::Confirmed,
            });
        }
        Self {
            facts,
            accepted: decision,
        }
    }

    /// Returns the facts in the order of `docs/ARCHITECTURE.md` §16.5.
    #[must_use]
    pub fn facts(&self) -> &[ResultFact] {
        &self.facts
    }

    /// Returns the position of the fact that the result screen repeats
    /// before the list: the failed fact, or else the first fact that needs
    /// attention (`docs/DESIGN.md` §5.3).
    #[must_use]
    pub fn headline(&self) -> Option<usize> {
        self.position(FactStatus::Failed)
            .or_else(|| self.position(FactStatus::NeedsAttention))
    }

    /// Returns the signed decision if Rust accepted the response, and
    /// nothing if a check rejected it.
    #[must_use]
    pub const fn accepted(&self) -> Option<Decision> {
        self.accepted
    }

    fn position(&self, status: FactStatus) -> Option<usize> {
        self.facts.iter().position(|fact| fact.status == status)
    }
}

/// The key that signed an approval, if the relationship stores a biometric key.
fn authorization(key: Option<ApprovalKey>, expected: bool) -> Option<ResultFact> {
    let key = key?;
    let status = match key {
        ApprovalKey::Biometric => FactStatus::Stated,
        ApprovalKey::Ordinary if expected => FactStatus::NeedsAttention,
        ApprovalKey::Ordinary => return None,
    };
    Some(ResultFact {
        fact: Fact::Authorization(key),
        status,
    })
}

fn status(failed: Option<Check>, check: Check) -> FactStatus {
    match failed {
        Some(first) if first == check => FactStatus::Failed,
        Some(first) if first < check => FactStatus::NotChecked,
        _ => FactStatus::Confirmed,
    }
}

fn checked(fact: Fact, failed: Option<Check>, check: Check) -> ResultFact {
    ResultFact {
        fact,
        status: status(failed, check),
    }
}

fn local(fact: Fact, confirmed: bool) -> ResultFact {
    ResultFact {
        fact,
        status: if confirmed {
            FactStatus::Confirmed
        } else {
            FactStatus::NeedsAttention
        },
    }
}

fn freshness(request: &AddressedRequest, now: LocalTime, failed: Option<Check>) -> ResultFact {
    let signed = &request.get().request;
    let delay = match signed.freshness {
        FreshnessProfile::Interactive => None,
        FreshnessProfile::Deferred => Some(
            now.utc
                .since_unix_epoch()
                .saturating_sub(signed.issued_at.since_unix_epoch()),
        ),
    };
    let status = match (status(failed, Check::Deadline), delay) {
        (FactStatus::Confirmed, Some(_)) => FactStatus::NeedsAttention,
        (other, _) => other,
    };
    ResultFact {
        fact: Fact::Freshness {
            profile: signed.freshness,
            delay,
        },
        status,
    }
}
