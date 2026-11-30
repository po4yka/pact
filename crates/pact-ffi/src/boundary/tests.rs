// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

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

/// A payload whose destructor panics.
struct PanickingDrop;

impl Drop for PanickingDrop {
    fn drop(&mut self) {
        panic!("panic in the destructor of a panic payload");
    }
}

#[test]
fn a_payload_whose_destructor_panics_is_still_an_internal_failure() {
    let result = guard(|| -> Result<(), PactError> { panic::panic_any(PanickingDrop) });
    assert_eq!(result, Err(PactError::InternalFailure));
}

/// A payload whose destructor panics with a payload whose destructor panics.
struct PanicsWithPanickingPayload;

impl Drop for PanicsWithPanickingPayload {
    fn drop(&mut self) {
        panic::panic_any(PanickingDrop);
    }
}

#[test]
fn two_panicking_payload_destructors_do_not_leave_the_boundary() {
    let result =
        guard(|| -> Result<(), PactError> { panic::panic_any(PanicsWithPanickingPayload) });
    assert_eq!(result, Err(PactError::InternalFailure));
}
