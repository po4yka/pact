// SPDX-License-Identifier: MPL-2.0

use super::{
    CriticalText, Reader, Rejected, Result, TrialHistory, TrialIntentKind, TrialPayment,
    TrialReviewTerms, Writer,
};
use crate::{TrialContactDetail, TrialPaymentOpinion, details::REQUESTER_LEN};
use pact_protocol::{BankAccount, DeviceTarget, FamilyAction, PhoneNumber};

fn read_payment(r: &mut Reader<'_>) -> Result<TrialPayment> {
    Ok(TrialPayment {
        amount: r.text(21)?.to_owned(),
        currency: r.text(3)?.to_owned(),
        beneficiary: r.text(CriticalText::MAX_LEN)?.to_owned(),
        account: r.text(BankAccount::MAX_LEN)?.to_owned(),
        purpose: r.text(CriticalText::MAX_LEN)?.to_owned(),
    })
}

fn write_payment(w: &mut Writer, draft: &TrialPayment) -> Result<()> {
    for text in [
        &draft.amount,
        &draft.currency,
        &draft.beneficiary,
        &draft.account,
        &draft.purpose,
    ] {
        w.text(text)?;
    }
    Ok(())
}

fn read_kind(r: &mut Reader<'_>) -> Result<TrialIntentKind> {
    Ok(match r.uint()? {
        0 => TrialIntentKind::ContactCheck,
        1 => TrialIntentKind::ClaimConfirmation,
        2 => TrialIntentKind::ActionApproval,
        3 => TrialIntentKind::DeviceAdmission,
        4 => TrialIntentKind::DeviceRevocation,
        5 => TrialIntentKind::DetailsConfirmation,
        6 => TrialIntentKind::PaymentOpinion,
        _ => return Err(Rejected),
    })
}

fn write_kind(w: &mut Writer, kind: TrialIntentKind) -> Result<()> {
    w.uint(match kind {
        TrialIntentKind::ContactCheck => 0,
        TrialIntentKind::ClaimConfirmation => 1,
        TrialIntentKind::ActionApproval => 2,
        TrialIntentKind::DeviceAdmission => 3,
        TrialIntentKind::DeviceRevocation => 4,
        TrialIntentKind::DetailsConfirmation => 5,
        TrialIntentKind::PaymentOpinion => 6,
    })?;
    Ok(())
}

fn write_detail(w: &mut Writer, detail: &TrialContactDetail) -> Result<()> {
    let (tag, value) = match detail {
        TrialContactDetail::PhoneNumber { number } => (1, number),
        TrialContactDetail::BankAccount { account } => (2, account),
    };
    w.array(2)?;
    w.uint(tag)?;
    w.text(value)?;
    Ok(())
}

fn read_detail(r: &mut Reader<'_>) -> Result<TrialReviewTerms> {
    let detail = match r.uint()? {
        1 => TrialContactDetail::PhoneNumber {
            number: r.text(PhoneNumber::MAX_LEN)?.to_owned(),
        },
        2 => TrialContactDetail::BankAccount {
            account: r.text(BankAccount::MAX_LEN)?.to_owned(),
        },
        _ => return Err(Rejected),
    };
    detail.checked()?;
    Ok(TrialReviewTerms::DetailsConfirmation { detail })
}

fn read_opinion(r: &mut Reader<'_>) -> Result<TrialReviewTerms> {
    let opinion = TrialPaymentOpinion {
        payment: read_payment(r)?,
        claimed_requester: r.text(REQUESTER_LEN)?.to_owned(),
    };
    opinion.checked()?;
    Ok(TrialReviewTerms::PaymentOpinion { opinion })
}

impl TrialHistory {
    pub(crate) fn read_terms(
        r: &mut Reader<'_>,
    ) -> Result<(
        TrialIntentKind,
        Option<TrialPayment>,
        Option<TrialReviewTerms>,
    )> {
        let kind = read_kind(r)?;
        let extra = match (kind, r.array_in(0..=6)?) {
            (_, 0) => return Ok((kind, None, None)),
            (TrialIntentKind::ClaimConfirmation, 5) => {
                let draft = read_payment(r)?;
                draft.claim()?;
                return Ok((kind, Some(draft), None));
            }
            (TrialIntentKind::ActionApproval, 1) => TrialReviewTerms::ActionApproval {
                action: (&FamilyAction::read(r)?).into(),
            },
            (TrialIntentKind::DeviceAdmission, 1) => TrialReviewTerms::DeviceAdmission {
                device: DeviceTarget::read(r)?.into(),
            },
            (TrialIntentKind::DeviceRevocation, 1) => TrialReviewTerms::DeviceRevocation {
                device: DeviceTarget::read(r)?.into(),
            },
            (TrialIntentKind::DetailsConfirmation, 2) => read_detail(r)?,
            (TrialIntentKind::PaymentOpinion, 6) => read_opinion(r)?,
            _ => return Err(Rejected),
        };
        Ok((kind, None, Some(extra)))
    }

    pub(crate) fn write_terms(&self, w: &mut Writer) -> Result<()> {
        write_kind(w, self.kind)?;
        match (self.kind, &self.payment, &self.extra) {
            (_, None, None) => w.array(0)?,
            (
                TrialIntentKind::ActionApproval,
                None,
                Some(TrialReviewTerms::ActionApproval { action }),
            ) => {
                w.array(1)?;
                action.checked()?.write(w)?;
            }
            (
                TrialIntentKind::DeviceAdmission,
                None,
                Some(TrialReviewTerms::DeviceAdmission { device }),
            )
            | (
                TrialIntentKind::DeviceRevocation,
                None,
                Some(TrialReviewTerms::DeviceRevocation { device }),
            ) => {
                w.array(1)?;
                device.target()?.write(w)?;
            }
            (TrialIntentKind::ClaimConfirmation, Some(draft), None) => {
                w.array(5)?;
                write_payment(w, draft)?;
            }
            (
                TrialIntentKind::DetailsConfirmation,
                None,
                Some(TrialReviewTerms::DetailsConfirmation { detail }),
            ) => write_detail(w, detail)?,
            (
                TrialIntentKind::PaymentOpinion,
                None,
                Some(TrialReviewTerms::PaymentOpinion { opinion }),
            ) => {
                w.array(6)?;
                write_payment(w, &opinion.payment)?;
                w.text(&opinion.claimed_requester)?;
            }
            _ => return Err(Rejected),
        }
        Ok(())
    }
}
