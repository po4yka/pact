// SPDX-License-Identifier: MPL-2.0

//! Candidate trial path of ADR-038 for the main flows.
//!
//! This crate is a candidate of ADR-038 and is for debug and trial builds
//! only. A release build of `pact-ffi` does not contain it: the Cargo feature
//! `trial` of `pact-ffi` is not a default feature, and
//! `tools/check_release_features.py` fails when the release graph has this
//! crate or `hpke`.
//!
//! The crate copies the contact check of the Stage B crate
//! (`tools/compatibility/approval-exchange`) with the capsules. The pairing in
//! person follows ADR-049. It adds the confirmation of a payment claim. The other Stage B
//! tests cover quorum, second-device admission, attestation, and recipient
//! key rotation. A candidate store is separate from release data.
//!
//! The `UniFFI` namespace is `pact_trial`. Each exported name has the prefix
//! `Trial`.

#![deny(missing_docs)]

mod action;
mod archive;
mod capsule;
mod circle;
pub use circle::{TrialCircleMember, TrialCircleStatus, TrialTrustUpdate};
mod deferred;
mod delivery;
mod details;
pub use details::{TrialContactDetail, TrialPaymentOpinion, trial_terms_preview};
mod devices;
mod emergency;
pub use emergency::{TrialEmergency, trial_read_emergency};
mod error;
mod exchange;
mod identity;
mod introduction;
pub use introduction::TrialIntroduction;
mod journal;
mod meeting;
pub use meeting::{
    TrialKeyNote, TrialPairing, TrialPairingChoice, TrialPairingStage, TrialPermission,
};
mod persistent;
mod recovery;
pub use recovery::{TrialRecoveryKind, TrialRecoveryTask};
mod removal;
pub use removal::{TrialRemoval, TrialSavedDevice};
mod remote;
pub use remote::{TrialRemoteAction, TrialRemoteVerification, TrialRemoteView, TrialRequestAccess};
mod revocation;
mod rotation;
pub use journal::{TrialHistory, TrialResume, TrialStatus, TrialStore};
pub use revocation::{TrialManagement, TrialRevocationTarget};
pub use rotation::{TrialDeviceRotation, TrialRotation, TrialRotationPhase};
mod model;
mod name;
mod native;
mod notification;
mod operation;
mod pair;
mod pairing;
mod payment;
mod qr;
mod session;
mod signer;
mod snapshot;
pub use snapshot::{TrialSavedContact, TrialSnapshot};
mod transfer;
mod trust;
pub use transfer::{
    TrialFile, TrialRadioProgress, trial_file, trial_radio_append, trial_radio_frame,
    trial_radio_key, trial_radio_open, trial_radio_seal, trial_radio_service, trial_read_file,
};
pub use trust::{TrialTrustEvent, TrialTrustHistory};

pub use action::{TrialAction, TrialActionKind, TrialDeviceTarget, trial_action_preview};
pub use archive::{
    TrialArchive, TrialRecoveredContact, TrialRecovery, TrialReplacement, trial_check_archive,
};
pub use devices::TrialDeviceLink;
pub use error::TrialError;
pub use exchange::{TrialContact, TrialExchange, TrialIntent, TrialPeerKey};
pub use model::{
    TrialBiometricKey, TrialContactLink, TrialDecision, TrialFactStatus, TrialFactSubject,
    TrialFreshnessProfile, TrialIntentKind, TrialKeyDataStatus, TrialResult, TrialResultFact,
    TrialReview, TrialReviewTerms, TrialTrustState,
};
pub use name::trial_device_name;
pub use native::{TrialClock, TrialNative, TrialPublicKeys, TrialStep};
pub use notification::TrialNotificationInvitation;
pub use payment::{TrialPayment, trial_payment_preview};
#[cfg(fuzzing)]
#[doc(hidden)]
pub use qr::fuzz_part_text;
pub use qr::{TrialQrDecoder, TrialQrEncoder, TrialQrKind, TrialQrProgress};

uniffi::setup_scaffolding!("pact_trial");

#[cfg(test)]
mod name_tests;
#[cfg(test)]
mod tests;
