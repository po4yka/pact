// SPDX-License-Identifier: MPL-2.0

// This package is the home of the native adapters of the iOS application:
// Secure Enclave, Keychain, `LAContext`, lifecycle, clock, Core Bluetooth, and
// files (docs/PLATFORM-STACK.md §4.2, §4.7). The adapters will implement the
// native provider interfaces of docs/ARCHITECTURE.md §15.2.
//
// The package has no code yet. The provider interfaces are Rust traits in
// `crates/pact-crypto`, and `pact-ffi` does not export them to Swift. An
// adapter is added together with the export of its interface.
//
// Rule for each adapter: a provider that cannot work on the device is not
// replaced by a weaker one. It reports the unsupported capability
// (AGENTS.md, invariant 3).
