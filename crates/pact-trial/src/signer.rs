// SPDX-License-Identifier: MPL-2.0

//! The native signer of a decision: the adapter between the native callback
//! of the trial path and `pact_protocol::decision::ResponseSigner`.

use crate::{
    capsule::raw_signature,
    error::{Result, TrialError},
    exchange::TrialExchange,
    native::TrialStep,
    pair::POLICY_VERSION,
};
use pact_protocol::{
    binding::LocalTime,
    decision::{AuthorizationStep, ResponseSigner, SessionState, SignatureKey},
    response::ApprovalKey,
};
use pact_types::{
    CancellationGeneration, DeviceEpoch, ErrorCategory, MonotonicTime, OperationToken,
    SessionGeneration, UtcTime,
};
use std::{sync::atomic::Ordering, time::Duration};

/// Reads the clock of the device and adds the boot value of the session.
pub(crate) fn local_time(e: &TrialExchange) -> Result<LocalTime> {
    let clock = e.callback(|n| n.clock())?;
    Ok(LocalTime {
        elapsed: MonotonicTime::from_origin(Duration::from_millis(clock.elapsed_millis)),
        utc: UtcTime::from_unix_epoch(Duration::from_millis(clock.utc_millis)),
        boot: Some(e.boot),
    })
}

impl From<TrialError> for ErrorCategory {
    fn from(error: TrialError) -> Self {
        match error {
            TrialError::Rejected => Self::MalformedInput,
            TrialError::Stale | TrialError::NotOpen { .. } => Self::StaleState,
            TrialError::Unavailable => Self::UnsupportedCapability,
            TrialError::Cancelled => Self::Cancelled,
            TrialError::InternalFailure => Self::InternalFailure,
            TrialError::OutcomeUnknown => Self::OutcomeUnknown,
        }
    }
}

impl From<AuthorizationStep> for TrialStep {
    fn from(step: AuthorizationStep) -> Self {
        Self {
            position: step.position,
            total: step.total,
        }
    }
}

/// The signer of one decision. It holds the values of the session that the
/// token of the operation must have.
pub(crate) struct NativeSigner<'a> {
    exchange: &'a TrialExchange,
    epoch: DeviceEpoch,
    original: &'a [u8],
    previous: Option<&'a crate::rotation::State>,
}

impl<'a> NativeSigner<'a> {
    pub(crate) const fn new(
        exchange: &'a TrialExchange,
        epoch: DeviceEpoch,
        original: &'a [u8],
        previous: Option<&'a crate::rotation::State>,
    ) -> Self {
        Self {
            exchange,
            epoch,
            original,
            previous,
        }
    }
}

impl ResponseSigner for NativeSigner<'_> {
    fn now(&mut self) -> std::result::Result<LocalTime, ErrorCategory> {
        self.exchange.check_snapshot(self.original)?;
        let now = local_time(self.exchange)?;
        if let Some(route) = self.previous
            && !route.permits_previous(crate::journal::reading(now)?)
        {
            return Err(ErrorCategory::StaleState);
        }
        Ok(now)
    }

    fn session(&mut self) -> std::result::Result<SessionState, ErrorCategory> {
        Ok(SessionState {
            session_generation: SessionGeneration::new(
                self.exchange.generation.load(Ordering::Acquire),
            ),
            device_epoch: self.epoch,
            policy_version: POLICY_VERSION,
            cancellation_generation: CancellationGeneration::new(
                self.exchange.cancellation.load(Ordering::Acquire),
            ),
        })
    }

    fn confirm(
        &mut self,
        _text: &str,
        _extra: &[u8],
    ) -> std::result::Result<Vec<u8>, ErrorCategory> {
        Err(ErrorCategory::UnsupportedCapability)
    }

    fn sign_confirmation(&mut self) -> std::result::Result<Vec<u8>, ErrorCategory> {
        Err(ErrorCategory::UnsupportedCapability)
    }

    fn sign(
        &mut self,
        bundle: ApprovalKey,
        key: SignatureKey,
        _token: &OperationToken,
        message: &[u8],
        step: AuthorizationStep,
    ) -> std::result::Result<Vec<u8>, ErrorCategory> {
        let step = TrialStep::from(step);
        let message = message.to_vec();
        let signature = self.exchange.callback(|n| match (bundle, key) {
            (ApprovalKey::Ordinary, SignatureKey::Classic) => n.sign_classic(message, step),
            (ApprovalKey::Ordinary, SignatureKey::Quantum) => n.sign_quantum(message, step),
            (ApprovalKey::Biometric, SignatureKey::Classic) => {
                n.sign_biometric_classic(message, step)
            }
            (ApprovalKey::Biometric, SignatureKey::Quantum) => {
                n.sign_biometric_quantum(message, step)
            }
        })?;
        match key {
            SignatureKey::Classic => Ok(raw_signature(&signature)?.to_vec()),
            SignatureKey::Quantum => Ok(signature),
        }
    }
}
