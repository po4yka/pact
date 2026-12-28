// SPDX-License-Identifier: MPL-2.0

//! The intent types of a request and the map of each type
//! (`protocol/schemas/approval-request.md`).

use pact_codec::{Reader, Writer};
use pact_types::{ErrorCategory, MemberReference};

use super::{field, key};
use crate::details::{ContactDetail, PhoneNumber};
use crate::money::{Amount, Currency, FormattingRules};
use crate::payment::{BankAccount, PaymentDetails};
use crate::review::PaymentClaim;
use crate::text::CriticalText;

const STATEMENT_REQUESTED_TRANSFER: u64 = 1;
const BENEFICIARY_BANK_ACCOUNT: u64 = 1;
const FORMATTING_RULES_V1: u64 = 1;
const CURRENCY_CODE_LEN: usize = 3;

const CLAIM_FIELDS: u64 = 8;
const OPINION_FIELDS: u64 = 6;
const DETAILS_FIELDS: u64 = 2;
const LABEL_MAX_LEN: usize = 128;
const BENEFICIARY_FIELDS: u64 = 3;

const CONTACT_CHECK: u64 = 1;
const CLAIM_CONFIRMATION: u64 = 2;
const ACTION_APPROVAL: u64 = 3;
const DEVICE_ADMISSION: u64 = 4;
const DEVICE_REVOCATION: u64 = 5;
const RECOVERY_APPROVAL: u64 = 6;
const CALL_CHECK: u64 = 7;
const DETAILS_CONFIRMATION: u64 = 8;
const PAYMENT_OPINION: u64 = 9;

const CHANNEL_VOICE: u64 = 1;
const CHANNEL_VIDEO: u64 = 2;
const DETAIL_PHONE_NUMBER: u64 = 1;
const DETAIL_BANK_ACCOUNT: u64 = 2;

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
    /// "This number or account is mine".
    DetailsConfirmation(ContactDetail),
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
            Self::DetailsConfirmation(_) => DETAILS_CONFIRMATION,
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

pub(super) fn read_intent(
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
        DETAILS_CONFIRMATION => read_details(r).map(Intent::DetailsConfirmation),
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

fn read_details(r: &mut Reader<'_>) -> Result<ContactDetail, ErrorCategory> {
    r.map(DETAILS_FIELDS)?;
    let kind = field(r, 1)?.uint()?;
    r.require(2)?;
    match kind {
        DETAIL_PHONE_NUMBER => PhoneNumber::new(r.text(PhoneNumber::MAX_LEN)?.to_owned())
            .map(ContactDetail::PhoneNumber),
        DETAIL_BANK_ACCOUNT => BankAccount::new(r.text(BankAccount::MAX_LEN)?.to_owned())
            .map(ContactDetail::BankAccount),
        _ => Err(ErrorCategory::MalformedInput),
    }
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

pub(super) fn write_intent(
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
        Intent::DetailsConfirmation(detail) => write_details(w, detail),
        Intent::CallCheck(channel) => {
            w.map(1)?;
            key(w, 1)?.uint(match channel {
                CallChannel::Voice => CHANNEL_VOICE,
                CallChannel::Video => CHANNEL_VIDEO,
            })
        }
    }
}

fn write_details(w: &mut Writer, detail: &ContactDetail) -> Result<(), ErrorCategory> {
    let (kind, value) = match detail {
        ContactDetail::PhoneNumber(number) => (DETAIL_PHONE_NUMBER, number.as_str()),
        ContactDetail::BankAccount(account) => (DETAIL_BANK_ACCOUNT, account.as_str()),
    };
    w.map(DETAILS_FIELDS)?;
    key(w, 1)?.uint(kind)?;
    key(w, 2)?.text(value)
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
