// SPDX-License-Identifier: MPL-2.0

//! The `UniFFI` binding generator.
//!
//! This binary has the same `uniffi` version as `pact-ffi`, so the generated
//! Swift and Kotlin code always agrees with the Rust scaffolding
//! (`docs/ARCHITECTURE.md` §15.3).

#![forbid(unsafe_code)]

fn main() {
    uniffi::uniffi_bindgen_main();
}
