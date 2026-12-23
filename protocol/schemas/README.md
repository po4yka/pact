<!-- SPDX-License-Identifier: MPL-2.0 -->

# Schemas

These candidate registries use [deterministic CBOR](../../docs/CRYPTOGRAPHY.md#51-deterministic-serialization). The wire format can change until [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol).

| Schema | Rust implementation |
| --- | --- |
| [Approval request](approval-request.md) | [Request codec](../../crates/pact-protocol/src/request.rs) for contact checks, payment claims, family actions and device proposals |
| [Approval response](approval-response.md) | [Signing](../../crates/pact-protocol/src/decision.rs) and [verification against the original request](../../crates/pact-protocol/src/signed/response.rs) |
| [Signed object](signed-object.md) | [Signed requests](../../crates/pact-protocol/src/signed.rs) and [route binding](../../crates/pact-protocol/src/signed/binding.rs). The registry also identifies the separate device management procedures |
| [Key bundle](key-bundle.md), [pairing](pairing.md), [device admission](admission.md), [trust](trust.md) | None. [Vectors](../vectors/README.md) fix the bytes, and the trial uses other content |

See the [capsule format](../../docs/CAPSULE-FORMAT.md) for the encrypted envelope. A device proposal records consent. The [device link](../../docs/adr/0041-verified-device-links.md) and [self-revocation](../../docs/adr/0039-persistent-requests.md#self-revocation) procedures have separate checks.
