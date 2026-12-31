// SPDX-License-Identifier: MPL-2.0

//! Family actions and device proposals. A decision cannot change the trusted set.

use crate::{
    TrialError::{Rejected, Stale},
    TrialExchange, TrialReviewTerms,
    error::Result,
    exchange::guard,
    identity::Card,
    journal::Journal,
    pairing::fingerprint,
};
use pact_protocol::{ActionKind, ClaimIntent, CriticalText, DeviceTarget, FamilyAction, Intent};
use pact_types::{DeviceId, KeyBundleHash, MemberReference};
use std::fmt;

/// The requester asks for permission to do this action.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialActionKind {
    /// Collect the named child.
    CollectChild,
    /// Hand over the keys to the named person.
    HandOverKeys,
}

/// A draft or a verified family action.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialAction {
    /// The action of the requester.
    pub kind: TrialActionKind,
    /// The name of the child or the person who receives the keys.
    pub subject: String,
    /// The location of the action.
    pub place: String,
    /// The proposed UTC minute in the form YYYY-MM-DD HH:MM.
    pub at_utc: String,
}

/// Public fingerprints of the device in a proposal.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialDeviceTarget {
    /// The device identifier in groups of four bytes.
    pub device_id: String,
    /// The full hash of the public bundle in groups of four bytes.
    pub bundle_hash: String,
}

impl fmt::Debug for TrialAction {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TrialAction(..)")
    }
}

impl fmt::Debug for TrialDeviceTarget {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("TrialDeviceTarget(..)")
    }
}

impl From<&FamilyAction> for TrialAction {
    fn from(action: &FamilyAction) -> Self {
        Self {
            kind: match action.kind {
                ActionKind::CollectChild => TrialActionKind::CollectChild,
                ActionKind::HandOverKeys => TrialActionKind::HandOverKeys,
            },
            subject: action.subject.as_str().to_owned(),
            place: action.place.as_str().to_owned(),
            at_utc: action.at_utc.clone(),
        }
    }
}

impl TrialAction {
    pub(crate) fn checked(&self) -> Result<FamilyAction> {
        if self.subject.len() > 128 || self.place.len() > 128 || self.at_utc.len() != 16 {
            return Err(Rejected);
        }
        let action = FamilyAction {
            kind: match self.kind {
                TrialActionKind::CollectChild => ActionKind::CollectChild,
                TrialActionKind::HandOverKeys => ActionKind::HandOverKeys,
            },
            subject: CriticalText::new(self.subject.clone())?,
            place: CriticalText::new(self.place.clone())?,
            at_utc: self.at_utc.clone(),
        };
        action.validate()?;
        Ok(action)
    }
}

impl From<DeviceTarget> for TrialDeviceTarget {
    fn from(target: DeviceTarget) -> Self {
        Self {
            device_id: fingerprint(target.device.as_bytes()),
            bundle_hash: fingerprint(target.bundle.as_bytes()),
        }
    }
}

fn bytes<const N: usize>(text: &str) -> Result<[u8; N]> {
    if text.len() > 143 {
        return Err(Rejected);
    }
    let compact = text.replace(' ', "");
    let mut bytes = [0; N];
    for (out, pair) in bytes.iter_mut().zip(compact.as_bytes().as_chunks::<2>().0) {
        *out = u8::from_str_radix(std::str::from_utf8(pair).map_err(|_| Rejected)?, 16)
            .map_err(|_| Rejected)?;
    }
    if fingerprint(&bytes) != text {
        return Err(Rejected);
    }
    Ok(bytes)
}

impl TrialDeviceTarget {
    pub(crate) fn target(&self) -> Result<DeviceTarget> {
        Ok(DeviceTarget {
            device: DeviceId::from_bytes(bytes(&self.device_id)?),
            bundle: KeyBundleHash::from_bytes(bytes(&self.bundle_hash)?),
        })
    }

    fn paired(&self, journal: &Journal) -> Result<DeviceTarget> {
        let target = self.target()?;
        let pin = journal
            .pins
            .iter()
            .find(|p| !p.revoked && p.remote.is_none() && p.device == target.device)
            .ok_or(Stale)?;
        if Card::read(&pin.peer)?.bundle()? != target.bundle {
            return Err(Rejected);
        }
        Ok(target)
    }
}

impl TrialReviewTerms {
    pub(crate) fn intent(&self, payer: MemberReference, journal: &Journal) -> Result<Intent> {
        Ok(match self {
            Self::ContactCheck => Intent::ContactCheck,
            Self::ClaimConfirmation { payment } => Intent::ClaimConfirmation(ClaimIntent {
                payer,
                claim: payment.claim()?,
            }),
            Self::ActionApproval { action } => Intent::ActionApproval(action.checked()?),
            Self::DeviceAdmission { device } => Intent::DeviceAdmission(device.paired(journal)?),
            Self::DeviceRevocation { device } => Intent::DeviceRevocation(device.paired(journal)?),
            Self::DetailsConfirmation { detail } => Intent::DetailsConfirmation(detail.checked()?),
            Self::PaymentOpinion { opinion } => Intent::PaymentOpinion(opinion.checked()?),
        })
    }
}

/// Returns the exact terms that the devices will show.
///
/// # Errors
///
/// Rejects an unknown scope or invalid UTC minute.
#[uniffi::export]
pub fn trial_action_preview(action: TrialAction) -> Result<TrialAction> {
    guard(move || {
        action.checked()?;
        Ok(action)
    })
}

#[uniffi::export]
impl TrialExchange {
    /// Reads the complete fingerprints of an active paired device for a proposal.
    ///
    /// # Errors
    ///
    /// Rejects an unknown or revoked device or a closed session.
    pub fn device_target(&self, relationship_id: Vec<u8>) -> Result<TrialDeviceTarget> {
        self.run(move |s| {
            let pin = s.journal.active(&relationship_id)?;
            if pin.remote.is_some() {
                return Err(Rejected);
            }
            let card = Card::read(&pin.peer)?;
            Ok(DeviceTarget {
                device: card.device,
                bundle: card.bundle()?,
            }
            .into())
        })
    }

    /// Requests consent for a family action or a device proposal.
    ///
    /// # Errors
    ///
    /// Rejects invalid terms before a signature prompt. A device must still match its pin.
    pub fn request_action(&self, terms: TrialReviewTerms) -> Result<Vec<u8>> {
        guard(move || {
            self.check()?;
            match &terms {
                TrialReviewTerms::ActionApproval { action } => {
                    action.checked()?;
                }
                TrialReviewTerms::DeviceAdmission { device }
                | TrialReviewTerms::DeviceRevocation { device } => {
                    device.target()?;
                }
                TrialReviewTerms::ContactCheck
                | TrialReviewTerms::ClaimConfirmation { .. }
                | TrialReviewTerms::DetailsConfirmation { .. }
                | TrialReviewTerms::PaymentOpinion { .. } => {
                    return Err(Rejected);
                }
            }
            self.run(|s| s.request(self, &terms))
        })
    }
}
