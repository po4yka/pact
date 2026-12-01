// SPDX-License-Identifier: MPL-2.0

//! The panic boundary of the FFI (`docs/ARCHITECTURE.md` §15.6).

use std::io::{self, Write};
use std::mem::ManuallyDrop;
use std::panic::{self, AssertUnwindSafe, Location, PanicHookInfo, UnwindSafe};
use std::sync::Once;

use crate::error::PactError;

/// The one-time installation of the panic hook of the process.
static PANIC_HOOK_INSTALLATION: Once = Once::new();

/// Runs `operation` and converts a panic to [`PactError::InternalFailure`].
///
/// Each exported call uses this function, so the caller always gets a typed
/// result. After a panic, the operation has no result: the caller cannot
/// continue as if the operation succeeded.
///
/// Before it runs `operation`, the boundary calls [`install_panic_hook`].
/// Thus the panic hook of Pact is in place before the body of the first
/// exported call runs. In a release build, a panic writes only the source
/// file and the line of the panic to the standard error stream. In a debug
/// build, the current hook of the process stays in place. The generated
/// `UniFFI` code converts the arguments before this function and the return
/// value after it, outside the boundary (`docs/ARCHITECTURE.md` §15.6).
///
/// The boundary does not read the panic payload, because the payload can
/// contain request data. It drops the payload inside a second unwind guard,
/// because the destructor of a payload can panic again. If it does, the
/// boundary keeps the second payload and never drops it, so no panic can
/// leave this function. That second payload is leaked; it exists only after
/// two panics in a row.
///
/// The boundary needs `panic = "unwind"`, which the workspace sets for the
/// release profile.
pub(crate) fn guard<T>(
    operation: impl FnOnce() -> Result<T, PactError> + UnwindSafe,
) -> Result<T, PactError> {
    let run = move || {
        install_panic_hook();
        operation()
    };
    match panic::catch_unwind(run) {
        Ok(result) => result,
        Err(payload) => {
            if let Err(second_payload) =
                panic::catch_unwind(AssertUnwindSafe(move || drop(payload)))
            {
                // A destructor of this payload can panic too. The payload is
                // kept and never dropped, so no panic leaves the boundary.
                let _kept = ManuallyDrop::new(second_payload);
            }
            Err(PactError::InternalFailure)
        }
    }
}

/// Installs the panic hook of Pact, once for each process.
///
/// A release build (`not(debug_assertions)`) replaces the panic hook of the
/// process with [`report_panic`]. A debug build keeps the current hook of the
/// process, which is the default hook of the standard library unless the host
/// set a different one, so that a developer sees the panic message and the
/// backtrace. [`hook_of_this_build`] makes this selection.
///
/// The panic hook is one global value of the process. The installation
/// replaces the hook that the host application or another Rust library in the
/// same process set before, and that hook does not run again. After the
/// installation, a panic in each Rust library of the process writes only the
/// location line. Pact installs its hook only one time: if other code sets a
/// hook later, that hook replaces the hook of Pact.
///
/// When several threads make the first call at the same time, one thread
/// installs the hook. The other threads wait until the installation is
/// complete, so no thread continues before the hook is in place.
pub(crate) fn install_panic_hook() {
    install_once(&PANIC_HOOK_INSTALLATION, || {
        if let Some(hook) = hook_of_this_build() {
            panic::set_hook(Box::new(hook));
        }
    });
}

/// The panic hook that this build installs: [`report_panic`] in a release
/// build, and no hook in a debug build.
fn hook_of_this_build() -> Option<fn(&PanicHookInfo<'_>)> {
    if cfg!(debug_assertions) {
        None
    } else {
        Some(report_panic)
    }
}

/// Runs `install` at most one time for `installation`, also when several
/// threads call this function at the same time.
fn install_once(installation: &Once, install: impl FnOnce()) {
    installation.call_once(install);
}

/// The panic hook of a release build.
///
/// It writes one line with the source file and the line of the panic to the
/// standard error stream. It does not read the payload and it writes no
/// backtrace, because the panic message can contain request data.
///
/// It writes through [`Write`], not through a print macro. The lints forbid
/// the print macros (`docs/STATIC-ANALYSIS.md` §3.3); this line is the only
/// output of the core on the standard error stream.
///
/// The hook takes the lock of the standard error stream, so the line does
/// not mix with output of other threads. The same thread can take this lock
/// again: if the thread panics in the middle of its own output to the stream,
/// the line appears inside that output. If a different thread holds the lock
/// and waits for a resource of the panicking thread, the hook waits too. Each
/// write to the stream through the standard library takes this lock, so an
/// unlocked handle has the same behavior. The core writes nothing else to the
/// stream, so only other code in the process can hold the lock.
fn report_panic(info: &PanicHookInfo<'_>) {
    // A panic hook cannot report a failed write, so the error is ignored.
    let _ignored = write_panic_report(&mut io::stderr().lock(), info);
}

/// Writes the report of the panic hook for `info` to `out`.
///
/// This is the body of [`report_panic`] with an output that a test can
/// read. It uses the location of `info` only.
fn write_panic_report(out: &mut impl Write, info: &PanicHookInfo<'_>) -> io::Result<()> {
    write_panic_line(out, info.location())
}

/// Writes the line of the panic hook for `location`.
///
/// The function gets the location only, never the payload. The text is
/// fixed. The file and the line are constants of the binary.
fn write_panic_line(out: &mut impl Write, location: Option<&Location<'_>>) -> io::Result<()> {
    match location {
        Some(location) => writeln!(
            out,
            "pact: panic at {}:{}",
            location.file(),
            location.line()
        ),
        None => writeln!(out, "pact: panic at an unknown location"),
    }
}

#[cfg(test)]
mod tests;
