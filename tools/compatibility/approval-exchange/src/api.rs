// SPDX-License-Identifier: MPL-2.0

use pact_types::ErrorCategory;
use std::sync::{
    Arc, Mutex, Once,
    atomic::{AtomicBool, AtomicU64, Ordering},
};

use crate::session::Session;

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Error)]
pub enum ExchangeError {
    Rejected,
    Stale,
    Unavailable,
    Cancelled,
    AuthorizationTimeout,
    Storage,
    InternalFailure,
    OutcomeUnknown,
}

impl std::fmt::Display for ExchangeError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{self:?}")
    }
}

impl std::error::Error for ExchangeError {}

impl From<uniffi::UnexpectedUniFFICallbackError> for ExchangeError {
    fn from(_: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::Unavailable
    }
}

impl From<ErrorCategory> for ExchangeError {
    fn from(error: ErrorCategory) -> Self {
        match error {
            ErrorCategory::OutcomeUnknown => Self::OutcomeUnknown,
            ErrorCategory::StaleState => Self::Stale,
            ErrorCategory::UnsupportedCapability => Self::Unavailable,
            ErrorCategory::Cancelled | ErrorCategory::Locked => Self::Cancelled,
            ErrorCategory::StorageFailure => Self::Storage,
            ErrorCategory::InternalFailure => Self::InternalFailure,
            _ => Self::Rejected,
        }
    }
}

/// A presentation preference for the local review. It never changes signed bytes.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum ExchangeLanguage {
    English,
    Russian,
}

impl ExchangeLanguage {
    pub(crate) fn choose<'a>(self, english: &'a str, russian: &'a str) -> &'a str {
        match self {
            Self::English => english,
            Self::Russian => russian,
        }
    }
}

pub(crate) type Result<T> = std::result::Result<T, ExchangeError>;

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum ContactDecision {
    Approved,
    Declined,
}

/// Separate local facts. Only a verified, committed reply produces this record.
#[derive(Debug, PartialEq, Eq, uniffi::Record)]
pub struct ContactResult {
    pub decision: ContactDecision,
    pub device_id: String,
    pub trusted_display: bool,
}

#[derive(uniffi::Record)]
pub struct PublicKeys {
    pub classic: Vec<u8>,
    pub quantum: Vec<u8>,
}

#[derive(uniffi::Record)]
pub struct ExchangeClock {
    pub elapsed_millis: u64,
    pub utc_millis: u64,
}

pub(crate) struct Signatures {
    pub classic: Vec<u8>,
    pub quantum: Vec<u8>,
}

/// Counts authorizations for this signing operation, not OS dialogs or vault access.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Record)]
pub struct Authorization {
    pub position: u8,
    pub total: u8,
}

impl Authorization {
    pub(crate) const fn new(position: u8, total: u8) -> Self {
        Self { position, total }
    }
}

#[uniffi::export(callback_interface)]
pub trait ExchangeNative: Send + Sync {
    fn keys(&self) -> Result<PublicKeys>;
    fn management_keys(&self) -> Result<PublicKeys>;
    fn sign_management_classic(&self, message: Vec<u8>, progress: Authorization)
    -> Result<Vec<u8>>;
    fn sign_management_quantum(&self, message: Vec<u8>, progress: Authorization)
    -> Result<Vec<u8>>;
    fn sign_classic(&self, message: Vec<u8>, progress: Authorization) -> Result<Vec<u8>>;
    fn sign_quantum(&self, message: Vec<u8>, progress: Authorization) -> Result<Vec<u8>>;
    fn clock(&self) -> Result<ExchangeClock>;
    fn enroll(&self, challenge: Vec<u8>) -> Result<Vec<Vec<u8>>>;
    fn confirm(&self, prompt: String, extra: Vec<u8>, progress: Authorization) -> Result<Vec<u8>>;
    fn sign_confirmation(&self) -> Result<Vec<u8>>;
}

#[derive(uniffi::Object)]
pub struct Exchange {
    native: Box<dyn ExchangeNative>,
    pub(crate) vault: Arc<pact_vault::Vault>,
    pub(crate) language: ExchangeLanguage,
    closed: AtomicBool,
    pub(crate) admission_serial: AtomicU64,
    pub(crate) admission_flight: Mutex<Option<([u8; 64], u64)>>,
    pub(crate) admission_card: Mutex<Option<[u8; 64]>>,
    session: Mutex<Option<Box<Session>>>,
}

pub(crate) fn guard<T>(f: impl FnOnce() -> Result<T>) -> Result<T> {
    static INSTALL: Once = Once::new();
    use std::panic::{AssertUnwindSafe, catch_unwind};
    let run = || {
        if !cfg!(test) {
            INSTALL.call_once(|| std::panic::set_hook(Box::new(|_| {})));
        }
        f()
    };
    match catch_unwind(AssertUnwindSafe(run)) {
        Ok(result) => result,
        Err(payload) => {
            if let Err(second) = catch_unwind(AssertUnwindSafe(|| drop(payload))) {
                let _kept = std::mem::ManuallyDrop::new(second);
            }
            Err(ExchangeError::InternalFailure)
        }
    }
}

impl Exchange {
    pub(crate) fn foreground(
        native: Box<dyn ExchangeNative>,
        directory: String,
        vault: Arc<pact_vault::Vault>,
    ) -> Result<Self> {
        Ok(Self {
            session: Mutex::new(Some(Box::new(Session::new(directory)?))),
            native,
            vault,
            language: ExchangeLanguage::English,
            closed: AtomicBool::new(false),
            admission_card: Mutex::new(None),
            admission_serial: AtomicU64::new(0),
            admission_flight: Mutex::new(None),
        })
    }

    pub(crate) fn save(
        &self,
        journal: &crate::journal::Journal,
        id: u8,
        packet: &[u8],
    ) -> Result<()> {
        let _commit = self
            .session
            .lock()
            .map_err(|_| ExchangeError::InternalFailure)?;
        self.check()?;
        journal.save(id, packet)
    }

    pub(crate) fn callback<T>(
        &self,
        f: impl FnOnce(&dyn ExchangeNative) -> Result<T>,
    ) -> Result<T> {
        self.observed_callback(f).map(|(result, _)| result)
    }

    pub(crate) fn observed_callback<T>(
        &self,
        f: impl FnOnce(&dyn ExchangeNative) -> Result<T>,
    ) -> Result<(T, Option<crate::admission::Snapshot>)> {
        self.check()?;
        let start = self.check_admission_flight()?.map(|s| s.boot.millis);
        let result = f(self.native.as_ref());
        self.check()?;
        let mut snapshot = self.check_admission_flight()?;
        if let (Some(first), Some(last)) = (start, &mut snapshot) {
            last.before = first;
        }
        self.check()?;
        Ok((result?, snapshot))
    }

    pub(crate) fn check(&self) -> Result<()> {
        if self.closed.load(Ordering::Acquire) || self.vault.trial_retired() {
            Err(ExchangeError::Cancelled)
        } else {
            Ok(())
        }
    }

    pub(crate) fn run<T>(&self, operation: impl FnOnce(&mut Session) -> Result<T>) -> Result<T> {
        self.run_session(|s| {
            if s.quorum.is_some() {
                return Err(ExchangeError::Stale);
            }
            operation(s)
        })
    }

    pub(crate) fn run_session<T>(
        &self,
        operation: impl FnOnce(&mut Session) -> Result<T>,
    ) -> Result<T> {
        guard(|| {
            self.check()?;
            let mut session = self
                .session
                .lock()
                .map_err(|_| ExchangeError::Rejected)?
                .take()
                .ok_or(ExchangeError::Stale)?;
            let result = operation(&mut session);
            let mut state = self.session.lock().map_err(|_| ExchangeError::Rejected)?;
            if matches!(result, Err(ExchangeError::OutcomeUnknown)) {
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
impl Exchange {
    #[uniffi::constructor]
    pub fn new(
        native: Box<dyn ExchangeNative>,
        directory: String,
        vault: Arc<pact_ffi::VaultController>,
        language: ExchangeLanguage,
    ) -> Result<Self> {
        guard(|| {
            let mut session = Self::foreground(native, directory, vault.foreground())?;
            session.language = language;
            Ok(session)
        })
    }

    pub fn lock(&self) {
        self.closed.store(true, Ordering::Release);
        let _ = guard(|| {
            self.vault.lock()?;
            self.session
                .lock()
                .map_err(|_| ExchangeError::Rejected)?
                .take();
            Ok(())
        });
    }

    pub fn offer(&self) -> Result<Vec<u8>> {
        self.run(|s| s.offer(self))
    }
    pub fn compare(&self, peer: Vec<u8>) -> Result<String> {
        self.run(|s| s.compare(&peer))
    }
    pub fn introduce(&self) -> Result<Vec<u8>> {
        self.run(|s| s.introduce(self))
    }
    pub fn inspect(&self, introduction: Vec<u8>) -> Result<String> {
        self.run(|s| s.inspect(self, &introduction))
    }
    pub fn trust(
        &self,
        app_digest: Vec<u8>,
        status: Vec<u8>,
        fetched_at: u64,
        max_age: u64,
    ) -> Result<()> {
        self.run(|s| s.trust(self, app_digest, status, fetched_at, max_age))
    }
    pub fn pair(&self) -> Result<()> {
        self.run(|s| s.pair(self))
    }
    pub fn deadline_seconds(&self) -> Result<u64> {
        self.run(|s| s.deadline_seconds())
    }
    pub fn handoff(&self, packet: Vec<u8>) -> Result<()> {
        self.run(|s| s.handoff(self, &packet))
    }
    pub fn request(&self) -> Result<Vec<u8>> {
        self.run(|s| s.request(self))
    }
    pub fn review(&self, capsule: Vec<u8>) -> Result<String> {
        self.run(|s| s.review(self, &capsule))
    }
    pub fn reply(&self, approve: bool) -> Result<Vec<u8>> {
        self.run(|s| s.reply(self, approve))
    }
    pub fn rotate_key(&self) -> Result<Vec<u8>> {
        self.run(|s| s.rotate_key(self))
    }
    pub fn challenge_key(&self, packet: Vec<u8>) -> Result<Vec<u8>> {
        self.run(|s| s.challenge_key(self, &packet))
    }
    pub fn prove_key(&self, packet: Vec<u8>) -> Result<Vec<u8>> {
        self.run(|s| s.prove_key(self, &packet))
    }
    pub fn accept_key(&self, packet: Vec<u8>) -> Result<()> {
        self.run(|s| s.accept_key(self, &packet))
    }
    pub fn handoff_update(&self, packet: Vec<u8>) -> Result<()> {
        self.run(|s| s.handoff_update(&packet))
    }
    pub fn resend_reply(&self) -> Result<Vec<u8>> {
        self.run(|s| s.resend_reply(self))
    }
    pub fn accept(&self, capsule: Vec<u8>) -> Result<ContactResult> {
        self.run(|s| s.accept(self, &capsule))
    }
}
