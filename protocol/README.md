<!-- SPDX-License-Identifier: MPL-2.0 -->

# Protocol

The protocol is a candidate. [Stage A](../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol) remains open. [ADR-049](../docs/adr/0049-protocol-freeze.md) records the accepted decisions, the open conditions and the steps. Use test data only. See the [implementation status](../docs/IMPLEMENTATION-STATUS.md) for the differences between the main applications and the separate Stage B tests.

| Directory | Current contents and scope |
| --- | --- |
| [Schemas](schemas/README.md) | Candidate field registries for approvals, signed objects, key bundles, pairing, device admission and trust |
| [Profiles](profiles/README.md) | Candidate definitions of `Pact-Sign-1` and `Pact-Seal-2`. None is frozen |
| [Vectors](vectors/README.md) | Candidate bytes that Go and Rust produce or check independently, and the missing cases |
| [Threat model](threat-model/README.md) | Threats, mechanisms, evidence and gaps of the candidate |
| [Models](models/README.md) | Tamarin model of the pairing, the remote pairing and the device admission, with the results and the open properties |

The [Rust registry](../crates/pact-types/src/profile.rs) lists all three profiles. The [release policy](../docs/adr/0040-release-payment-preview.md) blocks production exchange even when the core implements a profile for local use.

## Shared behavior cases

The [test crate](../crates/pact-test-vectors/src/lib.rs) and the native tests use the same UTF-8 files. Preserve empty fields, spaces and nonbreaking spaces. Run the [Rust tests](../crates/pact-test-vectors/tests/compatibility.rs) with `cargo test -p pact-test-vectors --locked`.

| Cases | iOS | Android |
| --- | --- | --- |
| [Payments](../crates/pact-test-vectors/vectors/payments.txt) | [Payment and deadline tests](../apps/ios/Packages/PactRequests/Tests/PactRequestsTests/CompatibilityTests.swift) | [App instrumented test](../apps/android/app/src/androidTest/kotlin/dev/po4yka/pact/PaymentCompatibilityTest.kt) |
| [Deadlines](../crates/pact-test-vectors/vectors/deadlines.txt) | [Payment and deadline tests](../apps/ios/Packages/PactRequests/Tests/PactRequestsTests/CompatibilityTests.swift) | [Request unit test](../apps/android/feature/request/src/test/kotlin/dev/po4yka/pact/feature/request/DeadlineCompatibilityTest.kt) |
| [Operation lifecycle](../crates/pact-test-vectors/vectors/lifecycle.txt) | [FFI tests](../apps/ios/Packages/PactCoreFFI/Tests/PactCoreFFITests/OperationCompatibilityTests.swift) | [FFI instrumented test](../apps/android/core/ffi/src/androidTest/kotlin/dev/po4yka/pact/core/ffi/OperationCompatibilityTest.kt) |

These cases cover application behavior. Stage A still requires the [cross-platform protocol suite](../docs/CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors). The [reference capsule](../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule) and [trial QR parts](../crates/pact-trial/vectors/trial_qr_offer_parts.json) are separate examples. They do not establish compatibility between trial builds or release profiles.
