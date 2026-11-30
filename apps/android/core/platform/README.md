<!-- SPDX-License-Identifier: MPL-2.0 -->

# `:core:platform`

This module is the home of the native adapters of the Android application: Keystore, the biometric prompt, Protected Confirmation, lifecycle, clock, Bluetooth LE, and files (`docs/PLATFORM-STACK.md` §3.7, §3.8). Its Hilt modules will provide the native providers of `docs/ARCHITECTURE.md` §15.2.

The module has no code yet. The provider interfaces are Rust traits in `crates/pact-crypto`, and `pact-ffi` does not export them to Kotlin. An adapter is added together with the export of its interface.

Rule for each adapter: a provider that cannot work on the device is not replaced by a weaker one. It reports the unsupported capability (`AGENTS.md`, invariant 3).
