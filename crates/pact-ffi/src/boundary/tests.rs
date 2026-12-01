// SPDX-License-Identifier: MPL-2.0

//! Unit tests of the parent module.

use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Barrier, Mutex, PoisonError};
use std::thread;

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

/// Text that stands for request data in a panic payload.
const REQUEST_TEXT: &str = "request data 4f3c9a";

#[test]
fn the_panic_line_has_the_file_and_the_line_of_the_location() {
    let location = Location::caller();
    let mut out = Vec::new();
    write_panic_line(&mut out, Some(location)).unwrap();
    assert_eq!(
        String::from_utf8(out).unwrap(),
        format!("pact: panic at {}:{}\n", file!(), location.line())
    );
}

#[test]
fn the_panic_line_without_a_location_is_fixed() {
    let mut out = Vec::new();
    write_panic_line(&mut out, None).unwrap();
    assert_eq!(
        String::from_utf8(out).unwrap(),
        "pact: panic at an unknown location\n"
    );
}

/// Serializes the tests that replace the panic hook of the test process.
static TEST_HOOK_LOCK: Mutex<()> = Mutex::new(());

/// The panic line and the reported location of one captured panic.
struct CapturedPanic {
    line: String,
    file: String,
    line_number: u32,
}

/// Runs `raise` with a test hook and returns what the hook captured.
///
/// The test hook writes the line of [`write_panic_line`] for the location of
/// the real [`PanicHookInfo`], as [`report_panic`] does, but into a buffer.
/// It ignores the panics of other test threads.
fn capture_panic(raise: impl FnOnce() + UnwindSafe) -> CapturedPanic {
    let _serial = TEST_HOOK_LOCK
        .lock()
        .unwrap_or_else(PoisonError::into_inner);
    // A first call of `guard` in a parallel test must not replace the test
    // hook in a release test build.
    install_panic_hook();
    let captured: Arc<Mutex<Option<CapturedPanic>>> = Arc::new(Mutex::new(None));
    let sink = Arc::clone(&captured);
    let test_thread = thread::current().id();
    let previous = panic::take_hook();
    panic::set_hook(Box::new(move |info| {
        if thread::current().id() != test_thread {
            return;
        }
        let mut line = Vec::new();
        if write_panic_line(&mut line, info.location()).is_err() {
            return;
        }
        let capture = CapturedPanic {
            line: String::from_utf8_lossy(&line).into_owned(),
            file: info
                .location()
                .map_or_else(String::new, |l| l.file().to_owned()),
            line_number: info.location().map_or(0, Location::line),
        };
        *sink.lock().unwrap_or_else(PoisonError::into_inner) = Some(capture);
    }));
    let result = panic::catch_unwind(raise);
    panic::set_hook(previous);
    assert!(result.is_err());
    let capture = captured
        .lock()
        .unwrap_or_else(PoisonError::into_inner)
        .take();
    capture.unwrap()
}

/// Checks the line of a panic with request data in its payload.
fn assert_location_without_payload(capture: &CapturedPanic) {
    assert_eq!(capture.file, file!());
    assert_eq!(
        capture.line,
        format!("pact: panic at {}:{}\n", file!(), capture.line_number)
    );
    assert!(!capture.line.contains(REQUEST_TEXT));
    assert!(!capture.line.contains("4f3c9a"));
}

#[test]
fn the_panic_line_of_a_str_payload_has_no_payload_text() {
    let capture = capture_panic(|| panic::panic_any(REQUEST_TEXT));
    assert_location_without_payload(&capture);
}

#[test]
fn the_panic_line_of_a_string_payload_has_no_payload_text() {
    let capture = capture_panic(|| panic::panic_any(REQUEST_TEXT.to_owned()));
    assert_location_without_payload(&capture);
}

#[test]
fn the_panic_line_of_a_formatted_message_has_no_payload_text() {
    let capture = capture_panic(|| panic!("failed on {REQUEST_TEXT}"));
    assert_location_without_payload(&capture);
}

#[test]
fn the_installation_runs_once_when_threads_race() {
    const THREADS: usize = 8;
    let installation = Once::new();
    let runs = AtomicUsize::new(0);
    let start = Barrier::new(THREADS);
    thread::scope(|scope| {
        for _ in 0..THREADS {
            scope.spawn(|| {
                start.wait();
                install_once(&installation, || {
                    runs.fetch_add(1, Ordering::Relaxed);
                });
            });
        }
    });
    // The end of the scope joins each thread, so the count is final.
    assert_eq!(runs.load(Ordering::Relaxed), 1);
    install_once(&installation, || {
        runs.fetch_add(1, Ordering::Relaxed);
    });
    assert_eq!(runs.load(Ordering::Relaxed), 1);
}

#[test]
fn the_boundary_installs_the_panic_hook() {
    assert_eq!(guard(|| Ok(())), Ok(()));
    assert!(PANIC_HOOK_INSTALLATION.is_completed());
}

#[test]
fn a_panic_after_the_installation_is_still_an_internal_failure() {
    install_panic_hook();
    install_panic_hook();
    let result = guard(|| -> Result<(), PactError> { panic::panic_any(REQUEST_TEXT.to_owned()) });
    assert_eq!(result, Err(PactError::InternalFailure));
}
