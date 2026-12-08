<!-- SPDX-License-Identifier: MPL-2.0 -->

# Vectors

This directory will contain the cross-platform test vectors of `docs/CRYPTOGRAPHY.md` §15, in positive and negative form. The Rust core, the iOS application, and the Android application read the same files. `crates/pact-test-vectors` gives them to the Rust tests.

It has no vector yet, because no profile is frozen. A change of protocol, codec, or cryptographic code includes positive and negative vectors (`docs/INVARIANTS.md`, Checks).
