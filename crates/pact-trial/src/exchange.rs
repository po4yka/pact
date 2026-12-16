// SPDX-License-Identifier: MPL-2.0

//! The exchange object of the trial path.

use crate::{
    error::{
        Result,
        TrialError::{Cancelled, InternalFailure, OutcomeUnknown, Stale, Unavailable},
    },
    model::{TrialDecision, TrialResult, TrialReview},
    native::TrialNative,
    session::Session,
};
use pact_crypto::vault::SystemEntropy;
use pact_protocol::{
    AuthorizationPrompts,
    comparison::{ComparisonCode, ComparisonStep},
};
use std::{
    panic::{AssertUnwindSafe, catch_unwind},
    sync::{
        Mutex,
        atomic::{AtomicBool, AtomicU64, Ordering},
    },
};

/// Candidate of ADR-038, for debug and trial builds only. The intent of a
/// request. The trial path runs the contact check only.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum TrialIntent {
    /// A check that a trusted device answers.
    ContactCheck,
    /// A confirmation that the requester asked for a payment. The trial path
    /// does not run it.
    ClaimConfirmation,
}

/// Candidate of ADR-038, for debug and trial builds only. A full comparison
/// code of a pairing as groups of eight hexadecimal digits. The platform
/// shows "comparison `position` of `total`" and the numbered groups.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialComparison {
    /// The position of the code: 1 for the offer, 2 for the introduction.
    pub position: u8,
    /// The number of codes of a pairing: 2.
    pub total: u8,
    /// The groups in their order. The first group has the number 1.
    pub groups: Vec<String>,
}

impl From<&ComparisonCode> for TrialComparison {
    fn from(code: &ComparisonCode) -> Self {
        Self {
            position: code.step().position(),
            total: ComparisonStep::TOTAL,
            groups: code.groups().to_vec(),
        }
    }
}

/// Candidate of ADR-038, for debug and trial builds only. A paired contact.
/// The session keeps it in memory only.
#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct TrialContact {
    /// The device identifier of the peer as groups of four bytes.
    pub device_id: String,
    /// The identifier of the relationship (32 bytes).
    pub relationship_id: Vec<u8>,
    /// The version of the trust head of the peer: 1 in the trial path.
    pub trust_version: u64,
    /// The hash of the trust head of the peer (64 bytes).
    pub trust_hash: Vec<u8>,
}

/// Candidate of ADR-038, for debug and trial builds only. The pairing
/// session of two devices. An error other than a callback failure closes the
/// exchange, and the platform makes a new one.
#[derive(uniffi::Object)]
pub struct TrialExchange {
    native: Box<dyn TrialNative>,
    closed: AtomicBool,
    session: Mutex<Option<Box<Session>>>,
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

    fn check(&self) -> Result<()> {
        if self.closed.load(Ordering::Acquire) {
            Err(Cancelled)
        } else {
            Ok(())
        }
    }

    pub(crate) fn run<T>(&self, operation: impl FnOnce(&mut Session) -> Result<T>) -> Result<T> {
        guard(|| {
            self.check()?;
            let mut session = self
                .session
                .lock()
                .map_err(|_| InternalFailure)?
                .take()
                .ok_or(Stale)?;
            let result = operation(&mut session);
            let mut state = self.session.lock().map_err(|_| InternalFailure)?;
            if matches!(result, Err(OutcomeUnknown)) {
                self.closed.store(true, Ordering::Release);
                return result;
            }
            self.check()?;
            if result.is_ok() {
                *state = Some(session);
            } else {
                self.closed.store(true, Ordering::Release);
            }
            result
        })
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
            native,
            closed: AtomicBool::new(false),
            session: Mutex::new(Some(Box::default())),
            prompts: AuthorizationPrompts::new(authorization_prompts)?,
            boot: SystemEntropy::public_bytes()?,
            generation: AtomicU64::new(1),
            cancellation: AtomicU64::new(0),
        })
    }

    /// Locks the session. Each prepared operation of the old session is
    /// stale. The exchange stays open.
    pub fn lock(&self) {
        self.generation.fetch_add(1, Ordering::AcqRel);
    }

    /// Signs a request for the peer.
    ///
    /// # Errors
    ///
    /// `Unavailable` for an intent that the trial path does not run. `Stale`
    /// when an operation exists or the pair is not confirmed.
    pub fn request(&self, intent: TrialIntent) -> Result<Vec<u8>> {
        match intent {
            TrialIntent::ContactCheck => self.run(|s| s.request(self)),
            TrialIntent::ClaimConfirmation => Err(Unavailable),
        }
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
    /// `Rejected` for an identifier that is not 32 bytes. `Stale` for another
    /// operation or decision, a lock, or a passed deadline. `Cancelled` when
    /// the user cancels.
    #[expect(
        clippy::needless_pass_by_value,
        reason = "UniFFI passes an owned value"
    )]
    pub fn decide(&self, operation_id: Vec<u8>, decision: TrialDecision) -> Result<Vec<u8>> {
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

    /// Makes the offer of this device: the bytes that the peer reads.
    ///
    /// # Errors
    ///
    /// `Stale` after the first offer. `Unavailable` when the native side fails.
    pub fn offer(&self) -> Result<Vec<u8>> {
        self.run(|s| s.offer(self))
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

    /// Returns the paired contact, or nothing before `pair` succeeded.
    ///
    /// # Errors
    ///
    /// `InternalFailure` when the state is not usable.
    pub fn contact(&self) -> Result<Option<TrialContact>> {
        guard(|| {
            let state = self.session.lock().map_err(|_| InternalFailure)?;
            Ok(state.as_ref().and_then(|s| s.contact()))
        })
    }
}
