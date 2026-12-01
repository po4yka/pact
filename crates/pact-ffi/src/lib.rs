// SPDX-License-Identifier: MPL-2.0

//! Narrow application interface and callbacks (`docs/ARCHITECTURE.md` §4.4,
//! §15).
//!
//! `UniFFI` generates the Swift and Kotlin bindings from this crate. The
//! exported surface has two calls at this time. The two applications use
//! [`core_info`] to prove the path from the UI to the Rust core.
//! [`probe_secure_storage`] checks a native [`SecureStorageProvider`], the
//! first native provider that crosses the FFI.
//!
//! Rules of the boundary (`docs/ARCHITECTURE.md` §15.6):
//!
//! - Each exported call returns `Result<_, PactError>`.
//! - A panic does not cross the ABI. Each exported call runs inside the
//!   panic boundary of this crate, which converts a panic to
//!   [`PactError::InternalFailure`].
//! - In a release build, the panic boundary installs a panic hook for the
//!   process at the start of the first exported call. The hook writes only
//!   the source file and the line of a panic, never the panic message.
//! - The exported surface has typed operations only. It has no call that
//!   signs arbitrary bytes (`docs/ARCHITECTURE.md` §15.1).

#![deny(missing_docs)]

mod boundary;
mod error;
mod info;
mod storage;

pub use error::PactError;
pub use info::{CoreInfo, ProfileDescriptor, ProfilePurpose, ProfileStatus, core_info};
pub use storage::{
    AccessPolicy, ProtectionLevel, SecretItem, SecureStorageProvider, probe_secure_storage,
};

uniffi::setup_scaffolding!();
