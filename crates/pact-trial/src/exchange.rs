// SPDX-License-Identifier: MPL-2.0

//! The exchange object of the trial path.

use crate::{
    TrialPayment,
    error::{
        Result,
        TrialError::{Cancelled, InternalFailure, Rejected, Stale, Unavailable},
    },
    model::{TrialDecision, TrialResult, TrialReview},
    name,
    native::TrialNative,
    session::{Session, operation_id},
};
use pact_crypto::vault::SystemEntropy;
use pact_protocol::{AuthorizationPrompts, CriticalText};
use std::{
    fmt,
    panic::{AssertUnwindSafe, catch_unwind},
    sync::{
        Arc, Mutex,
        atomic::{AtomicBool, AtomicU64, Ordering},
    },
};

/// Candidate of ADR-038, for debug and trial builds only. The intent of a
/// request. A payment claim needs the terms in `request_payment`.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialIntent {
    /// A check that a trusted device answers.
    ContactCheck,
    /// A confirmation that the responder requested a transfer.
    ClaimConfirmation,
}

/// Candidate of ADR-038, for debug and trial builds only. A full comparison
/// code of a pairing as groups of eight hexadecimal digits. The platform
/// shows "comparison `position` of `total`", the numbered groups, and the
/// device name of the peer. The `Debug` output does not contain the name.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialComparison {
    /// The position of the code: 1 for the offer, 2 for the introduction.
    pub position: u8,
    /// The number of codes of a pairing: 2.
    pub total: u8,
    /// The groups in their order. The first group has the number 1.
    pub groups: Vec<String>,
    /// The device name of the peer from its offer. Both comparison codes
    /// cover it, so a changed name gives different codes.
    pub device_name: String,
}

/// Candidate of ADR-038, for debug and trial builds only. A paired contact.
/// The `Debug` output does not contain
/// the device name.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrialContact {
    /// The remote verification channel or witness. Absent for an in-person pair.
    pub remote: Option<crate::TrialRemoteVerification>,
    /// The device identifier of the peer as groups of four bytes.
    pub device_id: String,
    /// The device name of the peer, which the pairing confirmed: at most 64
    /// UTF-8 bytes in the normal form of `trial_device_name`.
    pub device_name: String,
    /// The identifier of the relationship (32 bytes).
    pub relationship_id: Vec<u8>,
    /// The peer trust version. It starts at 1 and can advance for linked devices.
    pub trust_version: u64,
    /// The hash of the trust head of the peer (64 bytes).
    pub trust_hash: Vec<u8>,
    /// A local label. Never part of a signed card or a peer identity.
    pub local_alias: Option<String>,
}

impl fmt::Debug for TrialComparison {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TrialComparison")
            .field("position", &self.position)
            .field("total", &self.total)
            .field("groups", &self.groups)
            .finish_non_exhaustive()
    }
}

impl fmt::Debug for TrialContact {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TrialContact")
            .field("device_id", &self.device_id)
            .field("relationship_id", &self.relationship_id)
            .field("trust_version", &self.trust_version)
            .field("trust_hash", &self.trust_hash)
            .finish_non_exhaustive()
    }
}

/// Candidate of ADR-038, for debug and trial builds only. The pairing
/// session of two devices. Each error inside a call closes the exchange, and
/// the platform makes a new one. A call that fails before it reaches the
/// session closes nothing: an intent that the trial path does not run, a
/// decision that differs from a committed one, and a device name of an offer
/// that has no valid normal form. `lock` closes the exchange and
/// drops the session and the contact.
#[derive(uniffi::Object)]
pub struct TrialExchange {
    pub(crate) store: Option<Box<dyn crate::TrialStore>>,
    native: Box<dyn TrialNative>,
    pub(crate) publication: Mutex<()>,
    pub(crate) closed: Arc<AtomicBool>,
    pub(crate) session: Mutex<Option<Box<Session>>>,
    contact: Mutex<Option<TrialContact>>,
    pub(crate) prompts: AuthorizationPrompts,
    pub(crate) boot: [u8; 32],
    pub(crate) generation: AtomicU64,
    pub(crate) cancellation: AtomicU64,
}

/// Runs the operation and converts a panic to an error. A panic never
/// crosses the ABI.
pub(crate) fn guard<T>(f: impl FnOnce() -> Result<T>) -> Result<T> {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(result) => result,
        Err(payload) => {
            if let Err(second) = catch_unwind(AssertUnwindSafe(|| drop(payload))) {
                let _kept = std::mem::ManuallyDrop::new(second);
            }
            Err(InternalFailure)
        }
    }
}

impl TrialExchange {
    /// Calls the native side. The call fails when the exchange closed before
    /// or during the callback.
    pub(crate) fn callback<T>(&self, f: impl FnOnce(&dyn TrialNative) -> Result<T>) -> Result<T> {
        self.check()?;
        let result = f(self.native.as_ref());
        self.check()?;
        result
    }

    pub(crate) fn check(&self) -> Result<()> {
        if self.closed.load(Ordering::Acquire) {
            Err(Cancelled)
        } else {
            Ok(())
        }
    }

    /// Closes the exchange and drops the contact.
    fn close(&self) {
        self.closed.store(true, Ordering::Release);
        if let Ok(mut contact) = self.contact.lock() {
            *contact = None;
        }
    }

    /// Runs one operation on the session. Each error closes the exchange. A
    /// lock after a durable commit gives `OutcomeUnknown`. An earlier lock
    /// gives `Cancelled`.
    pub(crate) fn run<T>(&self, operation: impl FnOnce(&mut Session) -> Result<T>) -> Result<T> {
        let mut committed = false;
        guard(|| {
            self.check()?;
            let mut session = self
                .session
                .lock()
                .map_err(|_| InternalFailure)?
                .take()
                .ok_or(Stale)?;
            let result = guard(|| self.transact(&mut session, &mut committed, operation));
            let mut state = self.session.lock().map_err(|_| InternalFailure)?;
            if result.is_err() {
                self.close();
                return result;
            }
            self.check()?;
            *self.contact.lock().map_err(|_| InternalFailure)? = session.contact();
            *state = Some(session);
            result
        })
        .map_err(|error| {
            if committed {
                crate::TrialError::OutcomeUnknown
            } else {
                error
            }
        })
    }

    /// True when a committed decision differs from this call. The call is
    /// stale, and it does not touch the session.
    fn conflicts(&self, id: &[u8], decision: TrialDecision) -> Result<bool> {
        let Ok(id) = operation_id(id) else {
            return Ok(false);
        };
        let state = self.session.lock().map_err(|_| InternalFailure)?;
        Ok(state
            .as_ref()
            .is_some_and(|session| session.conflicts(id, decision.into())))
    }
}

#[uniffi::export]
impl TrialExchange {
    /// Makes a session with the native side of the device.
    /// `authorization_prompts` is the number of system prompts of a
    /// decision: 1 or 2.
    ///
    /// # Errors
    ///
    /// `Rejected` for a count other than 1 or 2. `InternalFailure` when the
    /// system gives no random bytes.
    #[uniffi::constructor]
    pub fn new(native: Box<dyn TrialNative>, authorization_prompts: u8) -> Result<Self> {
        Ok(Self {
            store: None,
            native,
            publication: Mutex::new(()),
            closed: Arc::new(AtomicBool::new(false)),
            session: Mutex::new(Some(Box::default())),
            contact: Mutex::new(None),
            prompts: AuthorizationPrompts::new(authorization_prompts)?,
            boot: SystemEntropy::public_bytes()?,
            generation: AtomicU64::new(1),
            cancellation: AtomicU64::new(0),
        })
    }

    /// Locks the app: the session ends. The exchange closes, and it drops
    /// the session and the contact. A call after the lock gives `Cancelled`.
    /// A call that already committed its change gives `OutcomeUnknown`.
    pub fn lock(&self) {
        let _publication = self
            .publication
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        self.generation.fetch_add(1, Ordering::AcqRel);
        self.closed.store(true, Ordering::Release);
        let _ = guard(|| {
            let mut state = self.session.lock().map_err(|_| InternalFailure)?;
            state.take();
            *self.contact.lock().map_err(|_| InternalFailure)? = None;
            Ok(())
        });
    }

    /// Signs a request for the peer.
    ///
    /// # Errors
    ///
    /// `Unavailable` for a payment claim without its terms: this
    /// error does not close the exchange. `Stale` when an operation is open
    /// or the pair is not confirmed.
    pub fn request(&self, intent: TrialIntent) -> Result<Vec<u8>> {
        match intent {
            TrialIntent::ContactCheck => {
                self.run(|s| s.request(self, &crate::TrialReviewTerms::ContactCheck))
            }
            TrialIntent::ClaimConfirmation => Err(Unavailable),
        }
    }

    /// Signs a request to confirm the exact payment terms.
    ///
    /// # Errors
    ///
    /// Rejects invalid terms before the first prompt. The same session
    /// remains available for a corrected draft. Other errors match `request`.
    pub fn request_payment(&self, payment: TrialPayment) -> Result<Vec<u8>> {
        guard(|| {
            self.check()?;
            payment.claim()?;
            self.run(|s| {
                s.request(
                    self,
                    &crate::TrialReviewTerms::ClaimConfirmation { payment },
                )
            })
        })
    }

    /// Opens a request of the peer and returns the review.
    ///
    /// # Errors
    ///
    /// `Rejected` for a capsule that does not open or a request that does
    /// not fit. `Stale` out of order or after the deadline.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn review(&self, capsule: Vec<u8>) -> Result<TrialReview> {
        self.run(|s| s.review(self, &capsule))
    }

    /// Signs the decision of the user and returns the reply for the peer.
    /// The call commits the reply before it returns it. The same call again
    /// returns the same reply.
    ///
    /// # Errors
    ///
    /// `Stale` for a decision that differs from the committed one: this
    /// error does not close the exchange, and the same call as before still
    /// returns the committed reply. `Rejected` for an identifier that is not
    /// 32 bytes. `Stale` for another operation or a passed deadline.
    /// `Cancelled` when the user cancels or the app locks before the commit.
    /// `OutcomeUnknown` when the reply was stored but the final check failed.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn decide(&self, operation_id: Vec<u8>, decision: TrialDecision) -> Result<Vec<u8>> {
        if self.conflicts(&operation_id, decision)? {
            return Err(Stale);
        }
        self.run(|s| s.decide(self, &operation_id, decision))
    }

    /// Opens the reply of the peer and returns the result.
    ///
    /// # Errors
    ///
    /// `Rejected` for a reply that does not open, that is a replay, or that
    /// has no valid signature. `Stale` out of order.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn accept(&self, reply: Vec<u8>) -> Result<TrialResult> {
        self.run(|s| s.accept(self, &reply))
    }

    /// Makes the offer of this device: the bytes that the peer reads. The
    /// offer carries `device_name` in the normal form of
    /// `trial_device_name`, and the peer shows it.
    ///
    /// # Errors
    ///
    /// `Cancelled` after the exchange closed. `Rejected` when no valid name
    /// remains after the normalization: this error does not close the
    /// exchange. `Stale` after the first offer.
    /// `Unavailable` when the native side fails.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn offer(&self, device_name: String) -> Result<Vec<u8>> {
        self.check()?;
        let name = name::normalize(&device_name)
            .and_then(|text| CriticalText::new(text).ok())
            .ok_or(Rejected)?;
        self.run(|s| s.offer(self, &name))
    }

    /// Reads the offer of the peer. Returns comparison 1 of 2.
    ///
    /// # Errors
    ///
    /// `Rejected` for an offer that is not valid or that is the own offer. `Stale` for a second offer.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn compare(&self, peer: Vec<u8>) -> Result<TrialComparison> {
        self.run(|s| s.compare(&peer))
    }

    /// Makes the introduction for the peer, after the first comparison.
    ///
    /// # Errors
    ///
    /// `Stale` before the first comparison or after the first introduction.
    pub fn introduce(&self) -> Result<Vec<u8>> {
        self.run(Session::introduce)
    }

    /// Reads the introduction of the peer. Returns comparison 2 of 2.
    ///
    /// # Errors
    ///
    /// `Rejected` for an introduction that does not open or does not fit. `Stale` out of order.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn inspect(&self, introduction: Vec<u8>) -> Result<TrialComparison> {
        self.run(|s| s.inspect(&introduction))
    }

    /// Confirms the pair after the user accepted both comparisons.
    ///
    /// # Errors
    ///
    /// `Stale` before the second comparison or after the pair.
    pub fn pair(&self) -> Result<()> {
        self.run(Session::pair)
    }

    /// Returns the paired contact, or nothing before `pair` succeeded and
    /// after the exchange closed. It stays correct while an operation runs.
    ///
    /// # Errors
    ///
    /// `InternalFailure` when the state is not usable.
    pub fn contact(&self) -> Result<Option<TrialContact>> {
        guard(|| Ok(self.contact.lock().map_err(|_| InternalFailure)?.clone()))
    }
}
