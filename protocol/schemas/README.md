<!-- SPDX-License-Identifier: MPL-2.0 -->

# Schemas

These candidate registries use [deterministic CBOR](../../docs/CRYPTOGRAPHY.md#51-deterministic-serialization). The wire format can change until [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol).

| Schema | Rust implementation |
| --- | --- |
| [Approval request](approval-request.md) | [Request codec](../../crates/pact-protocol/src/request.rs) for contact checks, payment claims, family actions, device proposals, call checks, details confirmations and payment opinions |
| [Approval response](approval-response.md) | [Signing](../../crates/pact-protocol/src/decision.rs) and [verification against the original request](../../crates/pact-protocol/src/signed/response.rs) |
| [Signed object](signed-object.md) | [Signed requests](../../crates/pact-protocol/src/signed.rs) and [route binding](../../crates/pact-protocol/src/signed/binding.rs). The registry also identifies the separate device management procedures |
| [Key bundle](key-bundle.md) | [Codec, key checks and hashes](../../crates/pact-trust/src/bundle.rs) |
| [Pairing](pairing.md) | [Commitment and offer](../../crates/pact-protocol/src/pairing/offer.rs), [signed messages](../../crates/pact-protocol/src/pairing/exchange.rs) and [checks against stored contacts](../../crates/pact-protocol/src/pairing/contacts.rs) |
| [Remote pairing](remote-pairing.md) | [Commitment text, file and end of an exchange](../../crates/pact-protocol/src/pairing/remote.rs), with the codec and the checks of the pairing. A draft: no release code stores its state |
| [Device admission](admission.md) | [Transcript, messages and evidence](../../crates/pact-protocol/src/admission.rs). [Vectors](../vectors/README.md) fix the bytes |
| [Trust](trust.md) | [State, policies and responder set](../../crates/pact-trust/src/state.rs), [events](../../crates/pact-trust/src/event.rs), [self-revocation](../../crates/pact-trust/src/self_revocation.rs) and the [trust store](../../crates/pact-protocol/src/trust.rs). [Vectors](../vectors/README.md) fix the bytes |

No release application uses the code for the key bundle, the pairing and the trust items. The trial uses it with [its own labels](../../crates/pact-trust/src/domain.rs). The trust events and the device links of the trial have [other content](trust.md#difference-from-the-current-code).

See the [capsule format](../../docs/CAPSULE-FORMAT.md) for the encrypted envelope. A device proposal records consent. The [device link](../../docs/adr/0041-verified-device-links.md) and [self-revocation](../../docs/adr/0039-persistent-requests.md#self-revocation) procedures have separate checks.
