<!-- SPDX-License-Identifier: MPL-2.0 -->

# Key bundle: candidate registry

This is a candidate for [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol). It gives an encoding to the logical structure of [CRYPTOGRAPHY.md §6](../../docs/CRYPTOGRAPHY.md#6-key-bundle). No release crate implements it. The trial uses a [different content](#difference-from-the-trial) under the same label.

Use the [encoding rules of the signed object](signed-object.md#encoding-rules). Each array has exactly the given elements in this order. `C(x)` is the deterministic encoding of `x`.

## DeviceKeyBundleCore

An array of 9 elements.

| Index | Field | Type | Rule |
| ---: | --- | --- | --- |
| 0 | `bundle_format_version` | unsigned integer | Exactly 1 |
| 1 | `device_id` | 32 bytes | `DeviceId`, from the system CSPRNG at setup |
| 2 | `device_epoch` | unsigned integer | `DeviceEpoch`, at least 1 |
| 3 | `device_signing_bundle` | array | A composite bundle with purpose 1 |
| 4 | `approval_signing_bundle` | array | A composite bundle with purpose 2 |
| 5 | `encryption_key` | array | `[2, key_version, public_key]`: `Pact-Seal-2`, an unsigned integer of at least 1, and the 1,216-byte X-Wing public key |
| 6 | `trusted_confirmation_key` | null or 65 bytes | The uncompressed P-256 key of [Protected Confirmation](../../docs/ARCHITECTURE.md#144-protected-confirmation), or null |
| 7 | `supported_protocol_profiles` | array of unsigned integers | Profile values in strictly ascending order. Version 1 is exactly `[1, 2]` |
| 8 | `authorization_policy_version` | unsigned integer | `PolicyVersion`, at least 1 |

A composite bundle is an array of 5 elements: `profile_id` (exactly 1), the 65-byte P-256 key, the 2,592-byte ML-DSA-87 key, `purpose`, and `key_version` (at least 1). [CRYPTOGRAPHY.md §7.2](../../docs/CRYPTOGRAPHY.md#72-encodings-of-keys-and-signatures) gives the key encodings.

A verifier MUST reject a core in which one P-256 key or one ML-DSA-87 key occurs twice. This includes the confirmation key.

`key_usage_constraints` of the logical structure has no element. The position and the `purpose` value already set the use of each key, and no other constraint has a definition. The owner accepted this ([decision 7](../../docs/adr/0049-protocol-freeze.md#decisions)).

## Hashes

```text
device_bundle_hash  = SHA512(C(["Pact/DeviceKeyBundle/1", DeviceKeyBundleCore]))
signing_bundle_hash = SHA512(C(["Pact/SigningBundle/1", device_bundle_hash, key_usage, CompositeSigningBundle]))
```

`key_usage` is equal to `purpose`. A signature with key usage 3 (possession) uses the approval bundle and its hash with usage 2.

## Difference from the trial

The [trial card](../../crates/pact-trial/src/identity.rs) has the device name and a nonce, and has no epoch, profile list or policy version. The trial puts `[card_hash, null]` in the position of the core. Thus a trial hash and a hash of this registry are different for the same keys, but both use the label `Pact/DeviceKeyBundle/1`. [Decision 1](../../docs/adr/0049-protocol-freeze.md#decisions) removes this shared label.

The [vectors](../vectors/README.md) `device key bundle`, `management signing bundle` and `approval signing bundle` give the exact bytes.
