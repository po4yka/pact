// SPDX-License-Identifier: MPL-2.0

//! The panic boundary of the FFI (`docs/ARCHITECTURE.md` §15.6).

use std::panic::{self, AssertUnwindSafe, UnwindSafe};

use crate::error::PactError;

/// Runs `operation` and converts a panic to [`PactError::InternalFailure`].
///
/// Each exported call uses this function, so the caller always gets a typed
/// result. After a panic, the operation has no result: the caller cannot
/// continue as if the operation succeeded.
///
/// The boundary does not read the panic payload, because the payload can
/// contain request data. It drops the payload inside a second unwind guard,
/// because the destructor of a payload can panic again. A panic of that
/// destructor goes to the panic guard of the `UniFFI` scaffolding, which
/// reports an internal error to Swift and Kotlin.
///
/// The boundary does not control the panic hook. The default hook of the
/// standard library writes the panic message to the standard error stream
/// before this function returns.
///
/// The boundary needs `panic = "unwind"`, which the workspace sets for the
/// release profile.
// TODO(npochaev): install a panic hook that writes no panic message, before
// an exported call handles request data (`docs/ARCHITECTURE.md` §15.6).
pub(crate) fn guard<T>(
    operation: impl FnOnce() -> Result<T, PactError> + UnwindSafe,
) -> Result<T, PactError> {
    match panic::catch_unwind(operation) {
        Ok(result) => result,
        Err(payload) => {
            if let Err(second_payload) =
                panic::catch_unwind(AssertUnwindSafe(move || drop(payload)))
            {
                drop(second_payload);
            }
            Err(PactError::InternalFailure)
        }
    }
}

#[cfg(test)]
mod tests;
