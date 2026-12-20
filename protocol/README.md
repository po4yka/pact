<!-- SPDX-License-Identifier: MPL-2.0 -->

# Protocol

The protocol is a candidate. [Stage A](../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol) remains open. Use test data only. See the [implementation status](../docs/IMPLEMENTATION-STATUS.md) for the differences between the main applications and the separate Stage B tests.

| Directory | Current contents and scope |
| --- | --- |
| [Schemas](schemas/README.md) | Candidate field registries for approval requests, approval responses and signed objects |
| [Profiles](profiles/README.md) | Profile names and the link to the candidate capsule format. No frozen definitions |
| [Vectors](vectors/README.md) | Scope of the planned common test suite. Current tests keep their examples outside this directory |
| [Threat model](threat-model/README.md) | Link to the product threat model. The analysis of the frozen protocol is pending |

The [Rust registry](../crates/pact-types/src/profile.rs) lists all three profiles. The [release policy](../docs/adr/0040-release-payment-preview.md) blocks production exchange even when the core implements a profile for local use.

The [shared vector crate](../crates/pact-test-vectors/src/lib.rs) contains [payment and deadline cases](../crates/pact-test-vectors/vectors) for Rust, Swift and Kotlin. Stage A still requires the [cross-platform suite](../docs/CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors). Current examples include the [reference capsule](../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule) and the [trial QR parts](../crates/pact-trial/vectors/trial_qr_offer_parts.json). These examples do not establish compatibility between trial builds or release profiles.
