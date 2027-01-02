<!-- SPDX-License-Identifier: MPL-2.0 -->

# Key bundle: candidate registry

This is a candidate for [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol). It gives an encoding to the logical structure of [CRYPTOGRAPHY.md §6](../../docs/CRYPTOGRAPHY.md#6-key-bundle). The crate `pact-trust` implements the encoding and the checks, and no release build makes a bundle yet. The trial uses a [different content](#difference-from-the-trial) under a separate label.

Use the [encoding rules of the signed object](signed-object.md#encoding-rules). Each array has exactly the given elements in this order. `C(x)` is the deterministic encoding of `x`.

## DeviceKeyBundleCore

An array of 9 elements.

| Index | Field | Type | Rule |
| ---: | --- | --- | --- |
| 0 | `bundle_format_version` | unsigned integer | Exactly 1 |
| 1 | `device_id` | 32 bytes | `DeviceId`, the hash of the public keys in fields 3 to 6. Section [Device ID](#device-id) gives the rule |
| 2 | `device_epoch` | unsigned integer | `DeviceEpoch`, at least 1 |
| 3 | `device_signing_bundle` | array | A composite bundle with purpose 1 |
| 4 | `approval_signing_bundle` | array | A composite bundle with purpose 2 |
| 5 | `encryption_key` | array | `[2, key_version, public_key]`: `Pact-Seal-2`, an unsigned integer of at least 1, and the 1,216-byte X-Wing public key |
| 6 | `trusted_confirmation_key` | null or 65 bytes | The uncompressed P-256 key of [Protected Confirmation](../../docs/ARCHITECTURE.md#144-protected-confirmation), or null |
| 7 | `supported_protocol_profiles` | array of unsigned integers | Profile values in strictly ascending order. Version 1 is exactly `[1, 2]` |
| 8 | `authorization_policy_version` | unsigned integer | `PolicyVersion`, at least 1 |

A composite bundle is an array of 5 elements: `profile_id` (exactly 1), the 65-byte P-256 key, the 2,592-byte ML-DSA-87 key, `purpose`, and `key_version` (at least 1). [CRYPTOGRAPHY.md §7.2](../../docs/CRYPTOGRAPHY.md#72-encodings-of-keys-and-signatures) gives the key encodings.

A verifier MUST reject a core in which one P-256 key or one ML-DSA-87 key occurs twice. This includes the confirmation key.

The bundle has no `key_usage_constraints` field. The position and the `purpose` value already set the use of each key, and no other constraint has a definition. The owner accepted this ([decision 7](../../docs/adr/0049-protocol-freeze.md#decisions)).

## Device ID

```text
device_id = first 32 bytes of SHA512(C(["Pact/DeviceId/1", device_signing_bundle, approval_signing_bundle, encryption_key, trusted_confirmation_key]))
```

The four items are fields 3 to 6 of the core, with the same encoding. A verifier MUST reject a core with a different `device_id`. Thus a person cannot put the device ID of another device in a bundle with other keys ([trace](../models/README.md#copy-of-a-device-id)). A device that changes one key also gets a new device ID, as [pairing](pairing.md#offer) already requires in version 1.

## Biometric bundle

A device can have one more composite bundle with purpose 4, the biometric bundle of [ADR-054](../../docs/adr/0054-biometric-approval-key.md). It is not a field of the core, so it does not change the device ID or `device_bundle_hash`. It belongs to one relationship, and the [pairing](pairing.md#offer) sets it. A verifier MUST reject a biometric bundle that repeats a key of the core.

The bundle ends with its device bundle. When a contact accepts a [revocation](trust.md#self-revocation) of `device_bundle_hash`, it also rejects each signature of the biometric bundle of that device.

## Hashes

```text
device_bundle_hash  = SHA512(C(["Pact/DeviceKeyBundle/1", DeviceKeyBundleCore]))
signing_bundle_hash = SHA512(C(["Pact/SigningBundle/1", device_bundle_hash, key_usage, CompositeSigningBundle]))
```

`key_usage` is equal to `purpose`. A signature with key usage 3 (possession) uses the approval bundle and its hash with usage 2. The hash of the biometric bundle has key usage 4, so one key cannot sign in the place of the other.

## Difference from the trial

The [trial card](../../crates/pact-trial/src/identity.rs) has the device name and a nonce, and has no epoch, profile list or policy version. Its device ID is the first 32 bytes of `SHA512(C(["Pact/Trial/DeviceId/1", management P-256 key, management ML-DSA-87 key, approval P-256 key, approval ML-DSA-87 key]))`, and a reader rejects a card with a different value. The receive key is not in this hash, because a [receive key change](../../docs/RECIPIENT-KEY-LIFECYCLE.md) of the trial keeps the device. The trial puts `[card_hash, null]` in the position of the core. Thus a trial hash and a hash of this registry are different for the same keys. The trial also uses the separate label `Pact/Trial/DeviceKeyBundle/1` ([decision 1](../../docs/adr/0049-protocol-freeze.md#decisions)).

The [vectors](../vectors/README.md) `device key bundle`, `management signing bundle`, `approval signing bundle` and `biometric signing bundle` give the exact bytes. The file [key-bundle.txt](../vectors/key-bundle.txt) has a core with a confirmation key, and a core that a verifier rejects because of its device ID.
