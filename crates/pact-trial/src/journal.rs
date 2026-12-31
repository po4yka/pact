// SPDX-License-Identifier: MPL-2.0

//! Bounded local records for a candidate exchange. The platform authenticates the snapshot.

use crate::{
    TrialContact, TrialDecision,
    TrialError::{Rejected, Stale, Unavailable},
    TrialIntentKind, TrialPayment, TrialReview, TrialReviewTerms,
    deferred::Window,
    error::Result,
    identity::Card,
    meeting::{Met, Pending},
    pairing::Pairing,
};
use pact_codec::{Reader, Writer};
use pact_protocol::{
    CriticalText, Intent,
    binding::{AddressedRequest, LocalTime},
};
use pact_trust::{Reading, TERMS_MILLIS};
use zeroize::Zeroizing;

mod biometric;
mod codec;

pub(crate) use biometric::Biometric;
use biometric::signing_keys;

/// The native store protects one snapshot with device-bound keys outside backups.
/// A failed read must never be treated as first use.
#[uniffi::export(callback_interface)]
pub trait TrialStore: Send + Sync {
    /// Returns the authenticated state or empty bytes only on first use.
    ///
    /// # Errors
    ///
    /// Fails on a missing key, corruption or lock.
    fn load(&self) -> Result<Vec<u8>>;
    /// Replaces the expected snapshot atomically and durably.
    ///
    /// # Errors
    ///
    /// Fails on concurrent modification, lock or storage failure.
    fn commit(&self, expected: Vec<u8>, next: Vec<u8>) -> Result<()>;
    /// Returns the local boot identifier or a process identifier when unavailable.
    ///
    /// # Errors
    ///
    /// Fails if there is no reliable identifier.
    fn boot_id(&self) -> Result<String>;
}

/// The local state of one authenticated request.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum TrialStatus {
    /// Waiting for a response.
    Pending,
    /// Waiting for a local decision.
    Reviewing,
    /// The device approved the terms.
    Approved,
    /// The device declined the terms.
    Declined,
    /// Local cancellation.
    Cancelled,
    /// The deadline or boot check failed.
    Expired,
    /// The device is no longer trusted.
    Revoked,
    /// No usable decision was verified.
    Invalid,
}

impl TrialStatus {
    pub(crate) const fn open(self) -> bool {
        matches!(self, Self::Pending | Self::Reviewing)
    }
}

impl From<TrialDecision> for TrialStatus {
    fn from(value: TrialDecision) -> Self {
        match value {
            TrialDecision::Approve => Self::Approved,
            TrialDecision::Decline => Self::Declined,
        }
    }
}

/// Local history. Older rows keep the intent kind without its full terms.
#[derive(Clone, uniffi::Record)]
pub struct TrialHistory {
    /// Local lookup only. This value never authorizes a decision or leaves the device.
    pub history_ref: Option<Vec<u8>>,
    /// The original remote check, when available in the local journal.
    pub remote: Option<crate::TrialRemoteVerification>,
    /// The original relationship.
    pub relationship_id: Vec<u8>,
    /// The device name from the verified card.
    pub device_name: String,
    /// True for a request from the peer.
    pub incoming: bool,
    /// Local time when this device first handled the request.
    pub created_millis: u64,
    /// The committed local outcome.
    pub status: TrialStatus,
    /// The full terms, if still available.
    pub payment: Option<TrialPayment>,
    /// Whether the request concerned a payment.
    pub is_payment: bool,
    /// The same verified device fingerprint as in the contact list, even after revocation.
    pub device_id: String,
    /// The signed intent type. A local block has no signed request.
    pub kind: TrialIntentKind,
    /// Retained terms for a family action or a device proposal.
    pub extra: Option<TrialReviewTerms>,
}

/// The authenticated state to show when the user selects a contact.
#[derive(uniffi::Record)]
pub struct TrialResume {
    /// The selected contact.
    pub contact: TrialContact,
    /// An outbound request still needs a reply, even if its route has retired.
    pub pending: bool,
    /// The original request bytes, only while the sender can transfer them.
    pub outgoing: Option<Vec<u8>>,
    /// A fresh review token for a request that still needs a decision.
    pub review: Option<TrialReview>,
    /// The exact committed bytes of a response.
    pub reply: Option<Vec<u8>>,
}

impl TrialHistory {
    fn from_intent(
        intent: &Intent,
    ) -> Result<(
        TrialIntentKind,
        Option<TrialPayment>,
        Option<TrialReviewTerms>,
    )> {
        Ok(match intent {
            Intent::ContactCheck => (TrialIntentKind::ContactCheck, None, None),
            Intent::ClaimConfirmation(c) => (
                TrialIntentKind::ClaimConfirmation,
                Some(TrialPayment::from(&c.claim)),
                None,
            ),
            Intent::ActionApproval(action) => (
                TrialIntentKind::ActionApproval,
                None,
                Some(TrialReviewTerms::ActionApproval {
                    action: action.into(),
                }),
            ),
            Intent::DeviceAdmission(device) => (
                TrialIntentKind::DeviceAdmission,
                None,
                Some(TrialReviewTerms::DeviceAdmission {
                    device: (*device).into(),
                }),
            ),
            Intent::DeviceRevocation(device) => (
                TrialIntentKind::DeviceRevocation,
                None,
                Some(TrialReviewTerms::DeviceRevocation {
                    device: (*device).into(),
                }),
            ),
            Intent::DetailsConfirmation(detail) => (
                TrialIntentKind::DetailsConfirmation,
                None,
                Some(TrialReviewTerms::DetailsConfirmation {
                    detail: detail.into(),
                }),
            ),
            Intent::PaymentOpinion(opinion) => (
                TrialIntentKind::PaymentOpinion,
                None,
                Some(TrialReviewTerms::PaymentOpinion {
                    opinion: opinion.into(),
                }),
            ),
            Intent::CallCheck(_) => return Err(Rejected),
        })
    }

    /// Replaces the stored draft form of the terms with the display form.
    pub(crate) fn display_terms(&mut self) -> Result<()> {
        if let Some(payment) = &self.payment {
            self.payment = Some(TrialPayment::display(&payment.claim()?));
        }
        self.extra = self
            .extra
            .take()
            .map(TrialReviewTerms::displayed)
            .transpose()?;
        Ok(())
    }

    pub(crate) fn expire_terms(&mut self, now: u64) -> bool {
        if self.created_millis == 0
            || now
                .checked_sub(self.created_millis)
                .is_none_or(|age| age >= TERMS_MILLIS)
        {
            return self.payment.take().is_some() | self.extra.take().is_some();
        }
        false
    }
}

pub(crate) type Secret = Zeroizing<Vec<u8>>;
pub(crate) type Id = [u8; 32];
pub(crate) const LIMIT: usize = 4 * 1024 * 1024;
const MAX_PINS: u64 = 64;
const MAX_ROWS: u64 = 4096;
const MAX_SEEN: u64 = 32768;
/// A full list stops new pairings in person: the phone cannot forget a value.
const MAX_USED: u64 = 4096;

pub(crate) struct Profile {
    pub(crate) card: Vec<u8>,
    pub(crate) seed: Zeroizing<Id>,
}

pub(crate) struct Pin {
    pub(crate) remote: Option<crate::TrialRemoteVerification>,
    /// The wait of a remote contact. A contact without it has contact checks
    /// only.
    pub(crate) wait: Option<crate::remote::Wait>,
    pub(crate) previous: Option<(Id, crate::TrialRemoteVerification)>,
    /// The values of the pairing in person. A remote or introduced contact has none.
    pub(crate) met: Option<Met>,
    pub(crate) device: pact_types::DeviceId,
    pub(crate) id: Id,
    pub(crate) peer: Vec<u8>,
    pub(crate) head: [u8; 64],
    pub(crate) sent: Secret,
    pub(crate) received: Secret,
    pub(crate) revoked: bool,
    pub(crate) evidence: Vec<u8>,
    pub(crate) rotation: crate::rotation::State,
    pub(crate) live: Option<Live>,
    pub(crate) biometric: Biometric,
}

impl Pin {
    /// Whether the relationship is, or was, one of this contact.
    pub(crate) fn owns(&self, id: &[u8]) -> bool {
        let earlier = self.met.iter().flat_map(|met| &met.former);
        self.id == id
            || self.previous.as_ref().is_some_and(|(old, _)| old == id)
            || earlier.into_iter().any(|old| old.id == id)
    }
}

pub(crate) struct Live {
    pub(crate) window: Window,
    pub(crate) content: Secret,
    pub(crate) packet: Vec<u8>,
    pub(crate) status: TrialStatus,
}

#[derive(Default)]
pub(crate) struct Journal {
    /// A pre-policy snapshot can already occupy the new event reserve.
    pub(crate) legacy_excess: usize,
    /// The contacts come from an earlier pairing. [`crate::archive::retire`] keeps the history.
    pub(crate) outdated: bool,
    /// The pairing in person that is not finished, or its last code.
    pub(crate) meeting: Option<Pending>,
    pub(crate) device_keys: crate::rotation::DeviceKeys,
    pub(crate) profile: Option<Profile>,
    pub(crate) remote: Secret,
    pub(crate) pins: Vec<Pin>,
    pub(crate) aliases: std::collections::BTreeMap<Id, String>,
    pub(crate) links: Vec<crate::devices::Link>,
    pub(crate) restored: Secret,
    pub(crate) introductions: crate::introduction::Introductions,
    pub(crate) circle: std::collections::BTreeSet<Id>,
    pub(crate) rows: Vec<TrialHistory>,
    pub(crate) seen: std::collections::BTreeSet<(Id, Id)>,
    /// Each relationship that a pairing in person made as initiator or
    /// accepted as responder. It stays after the pairing failed or ended, and
    /// after the contact was removed (pairing registry, Transcript).
    pub(crate) used: std::collections::BTreeSet<Id>,
    pub(crate) approved: bool,
    pub(crate) original: Secret,
}

pub(crate) fn reading(time: LocalTime) -> Result<Reading> {
    Ok(Reading {
        utc: u64::try_from(time.utc.since_unix_epoch().as_millis()).map_err(|_| Rejected)?,
        elapsed: u64::try_from(time.elapsed.since_origin().as_millis()).map_err(|_| Rejected)?,
        boot: time.boot.ok_or(Stale)?,
    })
}

impl Journal {
    pub(crate) fn active(&self, id: &[u8]) -> Result<&Pin> {
        self.pins
            .iter()
            .find(|p| p.id == id && !p.revoked)
            .ok_or(Stale)
    }

    pub(crate) fn add(&mut self, pairing: &Pairing) -> Result<()> {
        let mut pin = pairing.record()?;
        self.prepare_new_route(&mut pin)?;
        let peer = Card::read(&pin.peer)?;
        let keys = signing_keys(&peer, pin.biometric.peer.as_ref())?;
        for saved in &self.pins {
            let old = Card::read(&saved.peer)?;
            let stored = signing_keys(&old, saved.biometric.peer.as_ref())?;
            let repeats = keys
                .iter()
                .any(|key| stored.iter().any(|old| key.shares(old)));
            if saved.id == pin.id
                || peer.device == old.device
                || peer.shares_signing_key(&old)
                || repeats
            {
                return Err(Rejected);
            }
        }
        if self.pins.len() >= 64 {
            return Err(Unavailable);
        }
        self.pins.push(pin);
        Ok(())
    }

    pub(crate) fn track(
        &mut self,
        pairing: &Pairing,
        request: &AddressedRequest,
        time: LocalTime,
        content: &[u8],
        outgoing: Option<&[u8]>,
    ) -> Result<()> {
        let incoming = outgoing.is_none();
        let req = &request.get().request;
        let id = *req.relationship_id.as_bytes();
        let pin = self
            .pins
            .iter_mut()
            .find(|p| p.id == id && !p.revoked)
            .ok_or(Stale)?;
        if pin.live.as_ref().is_some_and(|v| v.status.open()) {
            return Err(Stale);
        }
        if !self.seen.insert((id, *req.request_id.as_bytes())) {
            return Err(Rejected);
        }
        let (kind, payment, extra) = TrialHistory::from_intent(&req.intent)?;
        let status = if incoming {
            TrialStatus::Reviewing
        } else {
            TrialStatus::Pending
        };
        let start = reading(time)?;
        pin.live = Some(Live {
            window: Window::new(start, req)?,
            content: Zeroizing::new(content.to_vec()),
            packet: outgoing.unwrap_or_default().to_vec(),
            status,
        });
        self.rows.push(TrialHistory {
            history_ref: incoming
                .then(pact_crypto::vault::SystemEntropy::public_bytes::<16>)
                .transpose()?
                .map(Vec::from),
            remote: pin.remote.clone(),
            relationship_id: id.to_vec(),
            device_name: pairing.peer_name()?.as_str().to_owned(),
            device_id: crate::pairing::fingerprint(pin.device.as_bytes()),
            incoming,
            created_millis: start.utc,
            status,
            kind,
            extra,
            is_payment: payment.is_some(),
            payment,
        });
        Ok(())
    }

    pub(crate) fn finish(
        &mut self,
        id: &[u8],
        status: TrialStatus,
        reply: Option<&[u8]>,
    ) -> Result<()> {
        let pin = self
            .pins
            .iter_mut()
            .find(|p| p.id == id && !p.revoked)
            .ok_or(Stale)?;
        let mut live = pin.live.take().filter(|v| v.status.open()).ok_or(Stale)?;
        self.rows
            .iter_mut()
            .rev()
            .find(|row| row.relationship_id == id && row.status == live.status)
            .ok_or(Rejected)?
            .status = status;
        if let Some(bytes) = reply {
            live.content = Zeroizing::default();
            live.packet = bytes.to_vec();
            live.status = status;
            pin.live = Some(live);
            self.approved |= status == TrialStatus::Approved;
        }
        Ok(())
    }

    pub(crate) fn expire(&mut self, now: Reading) {
        self.introductions.expire(now);
        for pin in &mut self.pins {
            if let (false, Some(check), Some(wait)) = (pin.revoked, &pin.remote, &mut pin.wait) {
                wait.advance(check.verified_millis, now);
            }
            if let Some(live) = &mut pin.live {
                if let Some(next) = live.window.advance(now) {
                    live.window = next;
                    continue;
                }
                pin.live = None;
                for row in &mut self.rows {
                    if row.relationship_id == pin.id && row.status.open() {
                        row.status = TrialStatus::Expired;
                    }
                }
            }
        }
        for row in &mut self.rows {
            row.expire_terms(now.utc);
        }
    }

    pub(crate) fn revoke(&mut self, id: &[u8], evidence: &[u8], now: Reading) -> Result<()> {
        self.forget_meeting(id);
        let pin = self
            .pins
            .iter_mut()
            .find(|p| p.id == id && !p.revoked)
            .ok_or(Stale)?;
        let device_name = Card::read(&pin.peer)?.name.as_str().to_owned();
        self.introductions.invalidate(id);
        pin.rotation = crate::rotation::State::default();
        if !self.remote.is_empty() && crate::remote::involves(&self.remote, &pin.peer, id)? {
            self.remote = Secret::default();
        }
        self.aliases.remove(&pin.id);
        pin.revoked = true;
        pin.evidence = evidence.to_vec();
        pin.live = None;
        for row in &mut self.rows {
            if row.relationship_id == id && row.status.open() {
                row.status = TrialStatus::Revoked;
            }
        }
        self.rows.push(TrialHistory {
            history_ref: None,
            remote: pin.remote.clone(),
            relationship_id: id.to_vec(),
            device_name,
            device_id: crate::pairing::fingerprint(pin.device.as_bytes()),
            incoming: !evidence.is_empty(),
            created_millis: now.utc,
            status: TrialStatus::Revoked,
            payment: None,
            kind: TrialIntentKind::ContactCheck,
            extra: None,
            is_payment: false,
        });
        Ok(())
    }
}
