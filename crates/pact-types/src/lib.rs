// SPDX-License-Identifier: MPL-2.0

//! Identifiers, bounded types, and validated models (`docs/ARCHITECTURE.md`
//! §4.4).
//!
//! Each identifier is a distinct type, so the compiler rejects a request ID
//! in the place of a device ID (`docs/ARCHITECTURE.md` §4.4):
//!
//! ```compile_fail,E0308
//! use pact_types::{DeviceId, RequestId};
//!
//! let request = RequestId::from_bytes([0; 32]);
//! let device: DeviceId = request;
//! ```
//!
//! The byte lengths and the integer widths in this crate follow the candidate
//! structures of the specification. They are not a frozen wire format.

#![forbid(unsafe_code)]
#![deny(missing_docs)]

mod error;
mod id;
mod operation;
mod profile;
mod route;
mod time;
pub use route::{CapsuleBinding, Direction, Endpoint, Route};

pub use error::{ErrorCategory, LengthError};
pub use id::{
    CancellationGeneration, Challenge, DeviceEpoch, DeviceId, KeyBundleHash, KeyHandle,
    MemberReference, OperationId, PairingId, PayloadHash, PolicyHash, PolicyVersion,
    RelationshipId, RequestHash, RequestId, ResponderSetHash, RoutingReference, SessionGeneration,
    TrustStateHash, TrustStateVersion,
};
pub use operation::{KeyPurpose, OperationToken};
pub use profile::{ProfileId, ProfilePurpose, ProfileStatus};
pub use time::{MonotonicTime, UtcTime};
