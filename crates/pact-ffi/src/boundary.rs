// SPDX-License-Identifier: MPL-2.0

//! The panic boundary of the FFI (`docs/ARCHITECTURE.md` §15.6).

use std::mem;
use std::panic::{self, UnwindSafe};

use crate::error::PactError;

/// Runs `operation` and converts a panic to [`PactError::InternalFailure`].
///
/// Each exported call uses this function, so the caller always gets a typed
/// result. After a panic, the operation has no result: the caller cannot
/// continue as if the operation succeeded.
///
/// The boundary does not read the panic payload, because the payload can
/// contain request data. It also does not drop the payload, because a
/// destructor of a payload can panic again.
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
            mem::forget(payload);
            Err(PactError::InternalFailure)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_result_passes_through_the_boundary() {
        assert_eq!(guard(|| Ok(7)), Ok(7));
        assert_eq!(
            guard(|| Err::<(), _>(PactError::Locked)),
            Err(PactError::Locked)
        );
    }

    #[test]
    fn a_panic_becomes_an_internal_failure() {
        let result = guard(|| -> Result<(), PactError> { panic!("test panic") });
        assert_eq!(result, Err(PactError::InternalFailure));
    }

    #[test]
    fn a_panic_with_a_payload_that_is_not_a_string_becomes_an_internal_failure() {
        let result = guard(|| -> Result<(), PactError> { panic::panic_any(42_u32) });
        assert_eq!(result, Err(PactError::InternalFailure));
    }

    #[test]
    fn the_boundary_works_again_after_a_panic() {
        let _ = guard(|| -> Result<(), PactError> { panic!("test panic") });
        assert_eq!(guard(|| Ok("next")), Ok("next"));
    }
}
