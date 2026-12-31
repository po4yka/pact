// SPDX-License-Identifier: MPL-2.0

//! The review and the result records of the trial path. They copy the shape
//! of the records of `pact-ffi` (ADR-037) and have the prefix `Trial`.

use crate::{
    TrialPayment,
    error::{Result, TrialError, TrialError::Rejected},
};
use pact_protocol::{self as protocol, response::ApprovalKey};
use std::{fmt, time::SystemTime};

/// Candidate of ADR-038, for debug and trial builds only. A request that is
/// ready for the review of the user.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialReview {
    /// Local lookup only. This value never authorizes a decision or leaves the device.
    pub history_ref: Option<Vec<u8>>,
    /// The identifier of the prepared operation (32 bytes).
    pub operation_id: Vec<u8>,
    /// Full fingerprint of the verified device that sent the request.
    pub requester_fingerprint: String,
    /// The name of the device of the contact who asks: the device name from
    /// its offer, which the pairing confirmed.
    pub requester_device: String,
    /// The trust state of the contact who asks. A review exists only after a
    /// pairing in person in this session, so it is `Verified`.
    pub requester_trust: TrialTrustState,
    /// The terms of the intent.
    pub terms: TrialReviewTerms,
    /// The freshness profile of the request.
    pub freshness: TrialFreshnessProfile,
    /// The deadline of the request on the wall clock.
    pub expires_at: SystemTime,
    /// How current the key data of the requester is.
    pub key_data: TrialKeyDataStatus,
    /// The permitted decisions, in the order of the decision bar.
    pub permitted_decisions: Vec<TrialDecision>,
    /// The number of system authorization prompts of a decision: 1 or 2.
    pub authorization_prompts: u8,
    /// True if the user committed an approval before.
    pub first_approval_committed: bool,
    /// True if the pinned policy requires a trusted confirmation proof.
    pub trusted_confirmation_required: bool,
    /// Which key an approval uses, when the contact stored a biometric key of
    /// this phone (ADR-054).
    pub biometric_key: TrialBiometricKey,
}

/// Candidate of ADR-038, for debug and trial builds only. The key of an
/// approval of this request (ADR-054).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialBiometricKey {
    /// The contact stored no biometric key, so the ordinary key signs.
    NotUsed,
    /// An approval signs with the biometric key.
    Ready,
    /// The phone has no biometric key that can sign. An approval needs the
    /// separate action with the ordinary key, as for the two variants below.
    Missing,
    /// The phone has another biometric key than the contact stored.
    Replaced,
    /// The phone cannot read its biometric key, so the reason is not known.
    Unreadable,
}

impl fmt::Debug for TrialReview {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TrialReview(..)")
    }
}

/// Candidate of ADR-038, for debug and trial builds only. The trust state of
/// a contact (`docs/ARCHITECTURE.md` §5.5). The UI maps it as
/// `docs/DESIGN.md` §3.2 says.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialTrustState {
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
    /// A linked phone introduced the devices without an in-person comparison.
    Introduced,
    /// The devices completed the remote contact check only.
    Remote,
}

impl From<protocol::TrustState> for TrialTrustState {
    fn from(state: protocol::TrustState) -> Self {
        match state {
            protocol::TrustState::Unverified => Self::Unverified,
            protocol::TrustState::Verified => Self::Verified,
            protocol::TrustState::ChangePending => Self::ChangePending,
            protocol::TrustState::Stale => Self::Stale,
            protocol::TrustState::Suspended => Self::Suspended,
            protocol::TrustState::Revoked => Self::Revoked,
            protocol::TrustState::RecoveryPending => Self::RecoveryPending,
        }
    }
}

/// Candidate of ADR-038, for debug and trial builds only. The terms of the
/// intent as verified by the core.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialReviewTerms {
    /// A response of a trusted device to a fresh request. It has no terms.
    ContactCheck,
    /// A confirmation that the responder requested the transfer.
    ClaimConfirmation {
        /// The complete signed terms, formatted for display.
        payment: TrialPayment,
    },
    /// One scoped family action.
    ActionApproval {
        /// The verified action and its scope.
        action: crate::TrialAction,
    },
    /// Consent to admit one bundle.
    DeviceAdmission {
        /// The proposed device and its complete bundle hash.
        device: crate::TrialDeviceTarget,
    },
    /// Consent to revoke one device.
    DeviceRevocation {
        /// The proposed device and its complete bundle hash.
        device: crate::TrialDeviceTarget,
    },
    /// "This number or account is mine". It changes no contact.
    DetailsConfirmation {
        /// The value that the requester asks about.
        detail: crate::TrialContactDetail,
    },
    /// "I do not object to this transfer". It is an opinion and gives no
    /// permission.
    PaymentOpinion {
        /// The transfer and who asks for the money.
        opinion: crate::TrialPaymentOpinion,
    },
}

/// Candidate of ADR-038, for debug and trial builds only. A decision of the
/// addressee.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialDecision {
    /// The addressee approves the exact terms.
    Approve,
    /// The addressee declines the request.
    Decline,
}

/// Candidate of ADR-038, for debug and trial builds only. The freshness
/// profile of a request.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialFreshnessProfile {
    /// The users are in contact at the same time.
    Interactive,
    /// The response can take hours.
    Deferred,
}

/// Candidate of ADR-038, for debug and trial builds only. How current the key
/// data of the contact is.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialKeyDataStatus {
    /// The key data is current.
    Current,
    /// The key data is not fully current.
    NotCurrent,
}

/// Candidate of ADR-038, for debug and trial builds only. The result of a
/// response.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialResult {
    /// The facts in the order of ADR-037.
    pub facts: Vec<TrialResultFact>,
    /// The position in `facts` of the fact that the screen repeats first. It
    /// is absent when each fact is confirmed.
    pub headline: Option<u32>,
    /// The signed decision if Rust accepted the response.
    pub decision: Option<TrialDecision>,
}

/// Candidate of ADR-038, for debug and trial builds only. One fact of a
/// result and its status.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Record)]
pub struct TrialResultFact {
    /// What the fact is about.
    pub subject: TrialFactSubject,
    /// The status of the fact.
    pub status: TrialFactStatus,
}

/// Candidate of ADR-038, for debug and trial builds only. What a fact of a
/// result is about.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialFactSubject {
    /// The link to the contact.
    ContactLink {
        /// How this device verified the link.
        link: TrialContactLink,
    },
    /// The response is from the permitted device of the contact.
    ResponseOwner,
    /// The decision for the intent of the request.
    Meaning {
        /// The intent type of the request.
        intent: TrialIntentKind,
        /// The signed decision. It is absent when Rust did not accept the
        /// binding of the response.
        decision: Option<TrialDecision>,
    },
    /// The freshness of the response.
    Freshness {
        /// The freshness profile of the request.
        profile: TrialFreshnessProfile,
        /// The delay in whole seconds. Only the deferred profile has it.
        delay_seconds: Option<u64>,
    },
    /// How current the key data of the contact is.
    KeyData {
        /// The status of the key data.
        status: TrialKeyDataStatus,
    },
    /// A proof of a trusted display was verified.
    TrustedDisplay,
    /// Which key signed an approval of a contact with a biometric key.
    Authorization {
        /// Whether the biometric key signed.
        biometric: bool,
    },
}

/// Candidate of ADR-038, for debug and trial builds only. The status of one
/// fact of a result.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialFactStatus {
    /// Rust checked the fact, and the check passed.
    Confirmed,
    /// The fact is true. The user must know it before the user trusts it.
    NeedsAttention,
    /// Rust checked the fact, and the check rejected the response.
    Failed,
    /// Rust did not check the fact, because an earlier check failed.
    NotChecked,
    /// Rust checked which key signed, not how the other phone protects it.
    Stated,
}

/// Candidate of ADR-038, for debug and trial builds only. How this device
/// verified the link to the contact.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialContactLink {
    /// The keys were verified in person.
    VerifiedInPerson,
    /// The link is not verified in person.
    NotVerified,
    /// A linked phone supplied the card. The two endpoints then confirmed their keys directly.
    Introduced,
}

/// Candidate of ADR-038, for debug and trial builds only. The intent type of
/// a request.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialIntentKind {
    /// A check that a trusted device answers.
    ContactCheck,
    /// A confirmation that the requester asked for a payment.
    ClaimConfirmation,
    /// Consent for a family action.
    ActionApproval,
    /// Consent for admission of a device.
    DeviceAdmission,
    /// Consent for revocation of a device.
    DeviceRevocation,
    /// A confirmation of a new phone number or bank account.
    DetailsConfirmation,
    /// An opinion on a transfer that somebody asks the requester to make.
    PaymentOpinion,
}

impl From<protocol::Decision> for TrialDecision {
    fn from(decision: protocol::Decision) -> Self {
        match decision {
            protocol::Decision::Approve => Self::Approve,
            protocol::Decision::Decline => Self::Decline,
        }
    }
}

impl From<TrialDecision> for protocol::Decision {
    fn from(decision: TrialDecision) -> Self {
        match decision {
            TrialDecision::Approve => Self::Approve,
            TrialDecision::Decline => Self::Decline,
        }
    }
}

impl From<protocol::FreshnessProfile> for TrialFreshnessProfile {
    fn from(profile: protocol::FreshnessProfile) -> Self {
        match profile {
            protocol::FreshnessProfile::Interactive => Self::Interactive,
            protocol::FreshnessProfile::Deferred => Self::Deferred,
        }
    }
}

impl From<protocol::KeyDataStatus> for TrialKeyDataStatus {
    fn from(status: protocol::KeyDataStatus) -> Self {
        match status {
            protocol::KeyDataStatus::Current => Self::Current,
            protocol::KeyDataStatus::NotCurrent => Self::NotCurrent,
        }
    }
}

impl TryFrom<protocol::FactStatus> for TrialFactStatus {
    type Error = TrialError;

    fn try_from(status: protocol::FactStatus) -> Result<Self> {
        Ok(match status {
            protocol::FactStatus::Confirmed => Self::Confirmed,
            protocol::FactStatus::NeedsAttention => Self::NeedsAttention,
            protocol::FactStatus::Failed => Self::Failed,
            protocol::FactStatus::NotChecked => Self::NotChecked,
            protocol::FactStatus::Stated => Self::Stated,
        })
    }
}

impl From<protocol::ContactLink> for TrialContactLink {
    fn from(link: protocol::ContactLink) -> Self {
        match link {
            protocol::ContactLink::VerifiedInPerson => Self::VerifiedInPerson,
            protocol::ContactLink::NotVerified => Self::NotVerified,
        }
    }
}

impl TryFrom<protocol::IntentKind> for TrialIntentKind {
    type Error = TrialError;

    fn try_from(kind: protocol::IntentKind) -> Result<Self> {
        Ok(match kind {
            protocol::IntentKind::ContactCheck => Self::ContactCheck,
            protocol::IntentKind::ClaimConfirmation => Self::ClaimConfirmation,
            protocol::IntentKind::ActionApproval => Self::ActionApproval,
            protocol::IntentKind::DeviceAdmission => Self::DeviceAdmission,
            protocol::IntentKind::DeviceRevocation => Self::DeviceRevocation,
            protocol::IntentKind::DetailsConfirmation => Self::DetailsConfirmation,
            protocol::IntentKind::PaymentOpinion => Self::PaymentOpinion,
            protocol::IntentKind::CallCheck => return Err(Rejected),
        })
    }
}

impl TryFrom<protocol::Fact> for TrialFactSubject {
    type Error = TrialError;

    fn try_from(fact: protocol::Fact) -> Result<Self> {
        Ok(match fact {
            protocol::Fact::ContactLink(link) => Self::ContactLink { link: link.into() },
            protocol::Fact::ResponseOwner => Self::ResponseOwner,
            protocol::Fact::Meaning { intent, decision } => Self::Meaning {
                intent: intent.try_into()?,
                decision: decision.map(Into::into),
            },
            protocol::Fact::Freshness { profile, delay } => Self::Freshness {
                profile: profile.into(),
                delay_seconds: delay.map(|d| d.as_secs()),
            },
            protocol::Fact::KeyData(status) => Self::KeyData {
                status: status.into(),
            },
            protocol::Fact::TrustedDisplay => Self::TrustedDisplay,
            protocol::Fact::Authorization(key) => Self::Authorization {
                biometric: key == ApprovalKey::Biometric,
            },
        })
    }
}

impl TryFrom<&protocol::ResultFact> for TrialResultFact {
    type Error = TrialError;

    fn try_from(fact: &protocol::ResultFact) -> Result<Self> {
        Ok(Self {
            subject: fact.fact.try_into()?,
            status: fact.status.try_into()?,
        })
    }
}

impl TryFrom<&protocol::ResponseResult> for TrialResult {
    type Error = TrialError;

    fn try_from(result: &protocol::ResponseResult) -> Result<Self> {
        Ok(Self {
            facts: result
                .facts()
                .iter()
                .map(TryInto::try_into)
                .collect::<Result<_>>()?,
            headline: result.headline().and_then(|i| u32::try_from(i).ok()),
            decision: result.accepted().map(Into::into),
        })
    }
}

impl TryFrom<&protocol::PreparedApproval> for TrialReview {
    type Error = TrialError;

    fn try_from(approval: &protocol::PreparedApproval) -> Result<Self> {
        let review = approval.review();
        let expires_at = SystemTime::UNIX_EPOCH
            .checked_add(review.expires_at.since_unix_epoch())
            .ok_or(Rejected)?;
        let terms = match &review.terms {
            protocol::ReviewTerms::ContactCheck => TrialReviewTerms::ContactCheck,
            protocol::ReviewTerms::CallCheck(_) => return Err(Rejected),
            protocol::ReviewTerms::DetailsConfirmation(detail) => {
                TrialReviewTerms::DetailsConfirmation {
                    detail: crate::TrialContactDetail::display(detail),
                }
            }
            protocol::ReviewTerms::PaymentOpinion(opinion) => TrialReviewTerms::PaymentOpinion {
                opinion: crate::TrialPaymentOpinion::display(opinion),
            },
            protocol::ReviewTerms::ActionApproval(action) => TrialReviewTerms::ActionApproval {
                action: action.into(),
            },
            protocol::ReviewTerms::DeviceAdmission(device) => TrialReviewTerms::DeviceAdmission {
                device: (*device).into(),
            },
            protocol::ReviewTerms::DeviceRevocation(device) => TrialReviewTerms::DeviceRevocation {
                device: (*device).into(),
            },
            protocol::ReviewTerms::ClaimConfirmation(claim) => {
                TrialReviewTerms::ClaimConfirmation {
                    payment: TrialPayment::display(claim),
                }
            }
        };
        Ok(Self {
            history_ref: None,
            operation_id: approval.operation_id().as_bytes().to_vec(),
            requester_fingerprint: review.requester.as_str().to_owned(),
            requester_device: review.requester_device.as_str().to_owned(),
            requester_trust: review.requester_trust.into(),
            terms,
            freshness: review.freshness.into(),
            expires_at,
            key_data: review.key_data.into(),
            permitted_decisions: review.decisions.iter().map(Into::into).collect(),
            authorization_prompts: review.authorization_prompts.get(),
            first_approval_committed: review.first_approval_committed,
            trusted_confirmation_required: review.trusted_confirmation_required,
            biometric_key: TrialBiometricKey::NotUsed,
        })
    }
}
