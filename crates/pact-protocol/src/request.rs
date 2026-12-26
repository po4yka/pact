// SPDX-License-Identifier: MPL-2.0

//! The payload of an approval request (`docs/ARCHITECTURE.md` §7.2) and its
//! candidate field registry (`protocol/schemas/approval-request.md`).
//!
//! The decoder reads the plaintext after capsule decryption and after the
//! verification of both signatures. It does not decrypt and does not verify
//! signatures. It checks the total size before it decodes, reads each field
//! of the closed schema in key order, and encodes the result again to
//! confirm that the input is the single permitted encoding
//! (`docs/CRYPTOGRAPHY.md` §5.1).

use core::time::Duration;

use pact_codec::{Reader, Writer};
use pact_types::{
    Challenge, DeviceEpoch, DeviceId, ErrorCategory, MemberReference, PolicyHash, PolicyVersion,
    RelationshipId, RequestId, ResponderSetHash, UtcTime,
};

use crate::money::{Amount, Currency, FormattingRules};
use crate::payment::{BankAccount, PaymentDetails};
use crate::review::{Decision, FreshnessProfile, PaymentClaim, PermittedDecisions};
use crate::text::CriticalText;

const PROTOCOL_VERSION: u64 = 1;
const INTENT_SCHEMA_VERSION: u64 = 1;
pub(crate) const SIGNATURE_PROFILE: u64 = 1;
const ENCRYPTION_PROFILE: u64 = 2;
const STATEMENT_REQUESTED_TRANSFER: u64 = 1;
const BENEFICIARY_BANK_ACCOUNT: u64 = 1;
const FORMATTING_RULES_V1: u64 = 1;
const CURRENCY_CODE_LEN: usize = 3;

const REQUEST_FIELDS: u64 = 19;
const CLAIM_FIELDS: u64 = 8;
const OPINION_FIELDS: u64 = 6;
const LABEL_MAX_LEN: usize = 128;
const BENEFICIARY_FIELDS: u64 = 3;

const CONTACT_CHECK: u64 = 1;
const CLAIM_CONFIRMATION: u64 = 2;
const ACTION_APPROVAL: u64 = 3;
const DEVICE_ADMISSION: u64 = 4;
const DEVICE_REVOCATION: u64 = 5;
const RECOVERY_APPROVAL: u64 = 6;
const CALL_CHECK: u64 = 7;
const PAYMENT_OPINION: u64 = 9;

const CHANNEL_VOICE: u64 = 1;
const CHANNEL_VIDEO: u64 = 2;

/// Profiles pinned by fields 18 and 19 of the original request.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct RequiredProfiles {
    pub(crate) signature: u64,
    pub(crate) encryption: u64,
}

impl RequiredProfiles {
    /// The only pair that the current request schema permits.
    pub const V1: Self = Self {
        signature: SIGNATURE_PROFILE,
        encryption: ENCRYPTION_PROFILE,
    };
}

/// The payload of an approval request.
///
/// The schema bounds each text field, so an encoded structured intent stays
/// below the limit of 16 KiB (`docs/CRYPTOGRAPHY.md` §5.3).
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ApprovalRequest {
    /// The random identifier of the request.
    pub request_id: RequestId,
    /// The random challenge of the request.
    pub challenge: Challenge,
    /// The device of the initiator.
    pub initiator_device_id: DeviceId,
    /// The epoch of the device of the initiator.
    pub initiator_device_epoch: DeviceEpoch,
    /// The member who is to respond.
    pub intended_responder: MemberReference,
    /// The hash of the devices that can respond.
    pub permitted_responder_set_hash: ResponderSetHash,
    /// The relationship of the initiator and the addressee.
    pub relationship_id: RelationshipId,
    /// The intent and its terms.
    pub intent: Intent,
    /// The decisions that the addressee can select.
    pub allowed_decisions: PermittedDecisions,
    /// The time of the request. It has whole seconds only.
    pub issued_at: UtcTime,
    /// The deadline of the request. It has whole seconds only and is later
    /// than `issued_at`.
    pub expires_at: UtcTime,
    /// The freshness profile of the request.
    pub freshness: FreshnessProfile,
    /// The version of the request policy.
    pub request_policy_version: PolicyVersion,
    /// The hash of the request policy.
    pub request_policy_hash: PolicyHash,
    /// Signature and capsule profiles required for the reply.
    pub required_profiles: RequiredProfiles,
}

/// An intent that the parser supports (`docs/ARCHITECTURE.md` §7.1).
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Intent {
    /// A response of a trusted device to a fresh request. It has no terms.
    ContactCheck,
    /// "I requested this transfer". It is not a payment.
    ClaimConfirmation(ClaimIntent),
    /// Consent for one action in the stated scope.
    ActionApproval(crate::FamilyAction),
    /// Consent to admit a specific bundle.
    DeviceAdmission(crate::DeviceTarget),
    /// Consent to revoke a specific device and its bundle.
    DeviceRevocation(crate::DeviceTarget),
    /// "I am in a call of this kind with the requester". It does not identify
    /// the person in the call. Interactive only.
    CallCheck(CallChannel),
    /// "I read these terms and do not object to this transfer". It is an
    /// opinion and gives no permission.
    PaymentOpinion(PaymentOpinion),
}

/// The kind of the call of a `call_check`.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum CallChannel {
    /// A voice call.
    Voice,
    /// A video call.
    Video,
}

impl Intent {
    /// The number of the intent type, in a request and in a relationship policy.
    #[must_use]
    pub const fn type_value(&self) -> u64 {
        match self {
            Self::ContactCheck => CONTACT_CHECK,
            Self::ClaimConfirmation(_) => CLAIM_CONFIRMATION,
            Self::ActionApproval(_) => ACTION_APPROVAL,
            Self::DeviceAdmission(_) => DEVICE_ADMISSION,
            Self::DeviceRevocation(_) => DEVICE_REVOCATION,
            Self::CallCheck(_) => CALL_CHECK,
            Self::PaymentOpinion(_) => PAYMENT_OPINION,
        }
    }
}

/// The terms of a claim confirmation.
///
/// The speaker of the claim is the intended responder of the request, so the
/// type does not store it again.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ClaimIntent {
    /// The member who pays: the initiator of the request.
    pub payer: MemberReference,
    /// The terms of the payment request.
    pub claim: PaymentClaim,
}

/// The terms of a `payment_opinion`: a transfer that somebody asks the
/// requester to make.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct PaymentOpinion {
    /// The terms of the transfer.
    pub claim: PaymentClaim,
    /// Who asks for the money, in the words of the requester. It has at most
    /// 128 bytes without an initial or final whitespace. Pact cannot check
    /// it.
    pub claimed_requester: CriticalText,
}

impl ApprovalRequest {
    /// The maximum size of an encoded request in bytes: the largest body
    /// that fits in a signed object (`docs/CRYPTOGRAPHY.md` §5.3).
    pub const MAX_LEN: usize = crate::SignedRequest::MAX_BODY_LEN;

    /// Decodes the payload of a request.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::UnsupportedCapability`] for an intent type
    /// that the parser does not implement, or for a currency without a minor
    /// unit, and [`ErrorCategory::MalformedInput`] for each other violation
    /// of the schema: the size, a key, a type, a length, a value outside its
    /// table, a nonminimal or noncanonical encoding, or trailing bytes.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut reader = Reader::new(bytes);
        let request = read_request(&mut reader)?;
        reader.finish()?;
        if request.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(request)
    }

    /// Encodes the payload in its single permitted encoding.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] if a time has a fraction of
    /// a second, the deadline is not later than the time of the request, or a
    /// call check has the deferred profile, and
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let issued_at = seconds(self.issued_at)?;
        let expires_at = seconds(self.expires_at)?;
        if expires_at <= issued_at {
            return Err(ErrorCategory::MalformedInput);
        }
        if matches!(self.intent, Intent::CallCheck(_))
            && self.freshness == FreshnessProfile::Deferred
        {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut w = Writer::default();
        w.map(REQUEST_FIELDS)?;
        key(&mut w, 1)?.uint(PROTOCOL_VERSION)?;
        key(&mut w, 2)?.bytes(self.request_id.as_bytes())?;
        key(&mut w, 3)?.bytes(self.challenge.as_bytes())?;
        key(&mut w, 4)?.bytes(self.initiator_device_id.as_bytes())?;
        key(&mut w, 5)?.uint(self.initiator_device_epoch.get())?;
        key(&mut w, 6)?.bytes(self.intended_responder.as_bytes())?;
        key(&mut w, 7)?.bytes(self.permitted_responder_set_hash.as_bytes())?;
        key(&mut w, 8)?.bytes(self.relationship_id.as_bytes())?;
        key(&mut w, 9)?.uint(self.intent.type_value())?;
        key(&mut w, 10)?.uint(INTENT_SCHEMA_VERSION)?;
        w.uint(11)?;
        write_intent(&mut w, &self.intent, self.intended_responder)?;
        w.uint(12)?;
        let decisions: Vec<Decision> = self.allowed_decisions.iter().collect();
        w.array(u64::try_from(decisions.len()).map_err(|_| ErrorCategory::InternalFailure)?)?;
        for decision in decisions {
            w.uint(match decision {
                Decision::Approve => 1,
                Decision::Decline => 2,
            })?;
        }
        key(&mut w, 13)?.uint(issued_at)?;
        key(&mut w, 14)?.uint(expires_at)?;
        key(&mut w, 15)?.uint(match self.freshness {
            FreshnessProfile::Interactive => 1,
            FreshnessProfile::Deferred => 2,
        })?;
        key(&mut w, 16)?.uint(self.request_policy_version.get())?;
        key(&mut w, 17)?.bytes(self.request_policy_hash.as_bytes())?;
        key(&mut w, 18)?.uint(self.required_profiles.signature)?;
        key(&mut w, 19)?.uint(self.required_profiles.encryption)?;
        Ok(w.finish())
    }
}

fn read_request(r: &mut Reader<'_>) -> Result<ApprovalRequest, ErrorCategory> {
    r.map(REQUEST_FIELDS)?;
    field(r, 1)?.require(PROTOCOL_VERSION)?;
    let request_id = RequestId::from_bytes(field(r, 2)?.fixed()?);
    let challenge = Challenge::from_bytes(field(r, 3)?.fixed()?);
    let initiator_device_id = DeviceId::from_bytes(field(r, 4)?.fixed()?);
    let initiator_device_epoch = DeviceEpoch::new(field(r, 5)?.uint()?);
    let intended_responder = MemberReference::from_bytes(field(r, 6)?.fixed()?);
    let permitted_responder_set_hash = ResponderSetHash::from_bytes(field(r, 7)?.fixed()?);
    let relationship_id = RelationshipId::from_bytes(field(r, 8)?.fixed()?);
    let intent_type = field(r, 9)?.uint()?;
    field(r, 10)?.require(INTENT_SCHEMA_VERSION)?;
    r.require(11)?;
    let intent = read_intent(r, intent_type, intended_responder)?;
    r.require(12)?;
    let allowed_decisions = read_decisions(r)?;
    let issued_at = field(r, 13)?.uint()?;
    let expires_at = field(r, 14)?.uint()?;
    if expires_at <= issued_at {
        return Err(ErrorCategory::MalformedInput);
    }
    r.require(15)?;
    let freshness = match r.uint()? {
        1 => FreshnessProfile::Interactive,
        2 => FreshnessProfile::Deferred,
        _ => return Err(ErrorCategory::MalformedInput),
    };
    let request_policy_version = PolicyVersion::new(field(r, 16)?.uint()?);
    let request_policy_hash = PolicyHash::from_bytes(field(r, 17)?.fixed()?);
    field(r, 18)?.require(SIGNATURE_PROFILE)?;
    field(r, 19)?.require(ENCRYPTION_PROFILE)?;
    Ok(ApprovalRequest {
        request_id,
        challenge,
        initiator_device_id,
        initiator_device_epoch,
        intended_responder,
        permitted_responder_set_hash,
        relationship_id,
        intent,
        allowed_decisions,
        issued_at: UtcTime::from_unix_epoch(Duration::from_secs(issued_at)),
        expires_at: UtcTime::from_unix_epoch(Duration::from_secs(expires_at)),
        freshness,
        request_policy_version,
        request_policy_hash,
        required_profiles: RequiredProfiles::V1,
    })
}

fn read_intent(
    r: &mut Reader<'_>,
    intent_type: u64,
    responder: MemberReference,
) -> Result<Intent, ErrorCategory> {
    match intent_type {
        CONTACT_CHECK => {
            r.map(0)?;
            Ok(Intent::ContactCheck)
        }
        CLAIM_CONFIRMATION => read_claim(r, responder).map(Intent::ClaimConfirmation),
        ACTION_APPROVAL => crate::FamilyAction::read(r).map(Intent::ActionApproval),
        DEVICE_ADMISSION => crate::DeviceTarget::read(r).map(Intent::DeviceAdmission),
        DEVICE_REVOCATION => crate::DeviceTarget::read(r).map(Intent::DeviceRevocation),
        RECOVERY_APPROVAL => Err(ErrorCategory::UnsupportedCapability),
        CALL_CHECK => read_call_check(r),
        PAYMENT_OPINION => read_opinion(r).map(Intent::PaymentOpinion),
        _ => Err(ErrorCategory::MalformedInput),
    }
}

fn read_call_check(r: &mut Reader<'_>) -> Result<Intent, ErrorCategory> {
    r.map(1)?;
    let channel = match field(r, 1)?.uint()? {
        CHANNEL_VOICE => CallChannel::Voice,
        CHANNEL_VIDEO => CallChannel::Video,
        _ => return Err(ErrorCategory::MalformedInput),
    };
    Ok(Intent::CallCheck(channel))
}

fn read_claim(
    r: &mut Reader<'_>,
    responder: MemberReference,
) -> Result<ClaimIntent, ErrorCategory> {
    r.map(CLAIM_FIELDS)?;
    r.require(1)?;
    if MemberReference::from_bytes(r.fixed()?) != responder {
        return Err(ErrorCategory::MalformedInput);
    }
    field(r, 2)?.require(STATEMENT_REQUESTED_TRANSFER)?;
    let payer = MemberReference::from_bytes(field(r, 3)?.fixed()?);
    let amount_minor = field(r, 4)?.uint()?;
    let currency_code = field(r, 5)?.text(CURRENCY_CODE_LEN)?;
    let beneficiary = read_beneficiary(field(r, 6)?)?;
    let purpose = CriticalText::new(field(r, 7)?.text(CriticalText::MAX_LEN)?.to_owned())?;
    field(r, 8)?.require(FORMATTING_RULES_V1)?;
    Ok(ClaimIntent {
        payer,
        claim: payment_terms(amount_minor, currency_code, beneficiary, purpose)?,
    })
}

fn read_opinion(r: &mut Reader<'_>) -> Result<PaymentOpinion, ErrorCategory> {
    r.map(OPINION_FIELDS)?;
    let amount_minor = field(r, 1)?.uint()?;
    let currency_code = field(r, 2)?.text(CURRENCY_CODE_LEN)?;
    let beneficiary = read_beneficiary(field(r, 3)?)?;
    let purpose = CriticalText::new(field(r, 4)?.text(CriticalText::MAX_LEN)?.to_owned())?;
    let claimed_requester = CriticalText::new(field(r, 5)?.text(LABEL_MAX_LEN)?.to_owned())?;
    field(r, 6)?.require(FORMATTING_RULES_V1)?;
    Ok(PaymentOpinion {
        claim: payment_terms(amount_minor, currency_code, beneficiary, purpose)?,
        claimed_requester,
    })
}

fn read_beneficiary(r: &mut Reader<'_>) -> Result<(BankAccount, CriticalText), ErrorCategory> {
    r.map(BENEFICIARY_FIELDS)?;
    field(r, 1)?.require(BENEFICIARY_BANK_ACCOUNT)?;
    let account = BankAccount::new(field(r, 2)?.text(BankAccount::MAX_LEN)?.to_owned())?;
    let payee_name = CriticalText::new(field(r, 3)?.text(CriticalText::MAX_LEN)?.to_owned())?;
    Ok((account, payee_name))
}

fn payment_terms(
    amount_minor: u64,
    currency_code: &str,
    (account, payee_name): (BankAccount, CriticalText),
    purpose: CriticalText,
) -> Result<PaymentClaim, ErrorCategory> {
    let rules = FormattingRules::V1;
    let currency = Currency::from_code(currency_code, rules)?;
    Ok(PaymentClaim {
        amount: Amount::new(amount_minor, currency)?,
        rules,
        payee_name,
        payment_details: PaymentDetails::BankAccount(account),
        purpose,
    })
}

/// Reads 1 or 2 decisions in strictly ascending order, so the set has one
/// encoding.
fn read_decisions(r: &mut Reader<'_>) -> Result<PermittedDecisions, ErrorCategory> {
    let length = r.array_up_to(2)?;
    let mut decisions = Vec::new();
    let mut previous = 0;
    for _ in 0..length {
        let value = r.uint()?;
        if value <= previous {
            return Err(ErrorCategory::MalformedInput);
        }
        previous = value;
        decisions.push(match value {
            1 => Decision::Approve,
            2 => Decision::Decline,
            _ => return Err(ErrorCategory::MalformedInput),
        });
    }
    PermittedDecisions::new(&decisions)
}

fn write_intent(
    w: &mut Writer,
    intent: &Intent,
    responder: MemberReference,
) -> Result<(), ErrorCategory> {
    match intent {
        Intent::ContactCheck => w.map(0),
        Intent::ClaimConfirmation(claim) => write_claim(w, claim, responder),
        Intent::ActionApproval(action) => action.write(w),
        Intent::DeviceAdmission(device) | Intent::DeviceRevocation(device) => device.write(w),
        Intent::PaymentOpinion(opinion) => write_opinion(w, opinion),
        Intent::CallCheck(channel) => {
            w.map(1)?;
            key(w, 1)?.uint(match channel {
                CallChannel::Voice => CHANNEL_VOICE,
                CallChannel::Video => CHANNEL_VIDEO,
            })
        }
    }
}

fn write_claim(
    w: &mut Writer,
    terms: &ClaimIntent,
    responder: MemberReference,
) -> Result<(), ErrorCategory> {
    let ClaimIntent { payer, claim } = terms;
    let FormattingRules::V1 = claim.rules;
    w.map(CLAIM_FIELDS)?;
    key(w, 1)?.bytes(responder.as_bytes())?;
    key(w, 2)?.uint(STATEMENT_REQUESTED_TRANSFER)?;
    key(w, 3)?.bytes(payer.as_bytes())?;
    key(w, 4)?.uint(claim.amount.minor())?;
    key(w, 5)?.text(claim.amount.currency().code())?;
    w.uint(6)?;
    write_beneficiary(w, claim)?;
    key(w, 7)?.text(claim.purpose.as_str())?;
    key(w, 8)?.uint(FORMATTING_RULES_V1)
}

fn write_opinion(w: &mut Writer, opinion: &PaymentOpinion) -> Result<(), ErrorCategory> {
    let PaymentOpinion {
        claim,
        claimed_requester,
    } = opinion;
    let FormattingRules::V1 = claim.rules;
    if !crate::action::valid_label(claimed_requester) {
        return Err(ErrorCategory::MalformedInput);
    }
    w.map(OPINION_FIELDS)?;
    key(w, 1)?.uint(claim.amount.minor())?;
    key(w, 2)?.text(claim.amount.currency().code())?;
    w.uint(3)?;
    write_beneficiary(w, claim)?;
    key(w, 4)?.text(claim.purpose.as_str())?;
    key(w, 5)?.text(claimed_requester.as_str())?;
    key(w, 6)?.uint(FORMATTING_RULES_V1)
}

fn write_beneficiary(w: &mut Writer, claim: &PaymentClaim) -> Result<(), ErrorCategory> {
    let PaymentDetails::BankAccount(account) = &claim.payment_details;
    w.map(BENEFICIARY_FIELDS)?;
    key(w, 1)?.uint(BENEFICIARY_BANK_ACCOUNT)?;
    key(w, 2)?.text(account.as_str())?;
    key(w, 3)?.text(claim.payee_name.as_str())
}

/// Requires the key of the next field and returns the reader for its value.
fn field<'r, 'a>(r: &'r mut Reader<'a>, key: u64) -> Result<&'r mut Reader<'a>, ErrorCategory> {
    r.require(key)?;
    Ok(r)
}

/// Writes the key of the next field and returns the writer for its value.
fn key(w: &mut Writer, key: u64) -> Result<&mut Writer, ErrorCategory> {
    w.uint(key)?;
    Ok(w)
}

fn seconds(time: UtcTime) -> Result<u64, ErrorCategory> {
    let elapsed = time.since_unix_epoch();
    if elapsed.subsec_nanos() == 0 {
        Ok(elapsed.as_secs())
    } else {
        Err(ErrorCategory::MalformedInput)
    }
}

#[cfg(test)]
pub(crate) mod tests;
