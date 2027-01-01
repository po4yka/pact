<!-- SPDX-License-Identifier: MPL-2.0 -->

# Device admission: candidate registry

This is a candidate for [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol). It defines how a person adds a second device in version 1, and the evidence that a contact checks. The steps are those of [ARCHITECTURE.md §11.1](../../docs/ARCHITECTURE.md#111-adding-a-second-device). No application implements it. The [Tamarin model](../models/README.md) verifies its agreement, the possession of each key, and the secrecy of the challenge until the admitting device publishes the evidence. [Stage B](../../tools/compatibility/approval-exchange/ADMISSION-EVENT.md) and the [trial device link](../../docs/adr/0041-verified-device-links.md) use other bodies.

Use the [encoding rules of the signed object](signed-object.md#encoding-rules). The **admitting device** has management permission in the current [identity state](trust.md#canonical-trust-state). The **new device** has its own keys. It MUST refuse an admission if it has a contact or belongs to an identity with another device.

## Transcript

```text
admission      = C(["Pact/Admission/1", admission_id, member, admitting_bundle_hash, new_bundle_hash, preceding_state_hash, [management, approval], device_name])
admission_hash = SHA512(admission)
```

| Field | Type | Rule |
| --- | --- | --- |
| `admission_id` | 32 bytes | Fresh from the CSPRNG of the admitting device |
| `member` | 32 bytes | `MemberReference` of the person. The new device takes this value |
| `admitting_bundle_hash`, `new_bundle_hash` | 64 bytes each | The [bundle hashes](key-bundle.md#hashes) of the two devices. They are different |
| `preceding_state_hash` | 64 bytes | The hash of the current identity state |
| `[management, approval]` | array | The permissions of the new device, with the values of the [state](trust.md#canonical-trust-state). `[0, 0]` is refused |
| `device_name` | text | The name of the new device: [critical text](approval-request.md#encoding-rules) of at most 64 bytes |

## Sequence

| Step | From | Carrier | Content |
| ---: | --- | --- | --- |
| 1 | New device | QR code, scanned directly | `[1, 3, new_bundle_hash, route, device_name]`, with a fresh route to the new device |
| 2 | New device | Any | Its bundle core |
| 3 | Admitting device | QR code, scanned directly | `[1, 4, admission_id, admission_hash, route]`, with a fresh route to the admitting device, after the user selected the permissions |
| 4 | Admitting device | Any | The transcript, the bundle core of each device of the state that does not have `[0, 0]`, the current identity state and the [identity policy](trust.md#identity-policy) |
| 5 | Admitting device | Capsule | Message type 13 with a fresh secret challenge |
| 6 | New device | Capsule | Message type 14, then message type 12 with the challenge |
| 7 | Admitting device | Any | The [admission event](trust.md#event) with its evidence, for the new device, the other devices of the person and the contacts |

Each receiver makes its route from the CSPRNG. The two routes are different, carry only the capsules of steps 5 and 6, and end with the admission. They are not in the transcript or in the evidence, so a contact cannot connect the evidence with these capsules.

If the admitting device accepted a [self-revocation](trust.md#self-revocation) of a device in its state, it first signs the revocation event for that device, and then starts the admission. The local mark is not in the state, so the new device would not know it.

The admitting device accepts the bundle core only if its hash is equal to the scanned value. It refuses a device ID or a public key that is in its state or that belongs to a device of another person that completed the pairing itself. The new device accepts the transcript only if its hash is equal to the scanned value, `new_bundle_hash` and `device_name` are its own values, each received core agrees with its hash in the state, and the state hashes to `preceding_state_hash`, contains the policy hash, lists the admitting device with management permission and does not list the new device. The new device shows its permissions, and its user confirms them before step 6.

A QR code that arrives as a forwarded image does not satisfy steps 1 and 3. Rust cannot detect this, so the screen text must tell the user to scan the other phone directly. Before the signature of the event, the admitting device shows the name and the permissions of the new device and says that this phone will act for the person. The user must confirm this screen, because one mistake here can give management permission to the phone of an attacker.

After the new device verified the event of step 7, it replaces its first identity state and its first `member` value in one transaction with the state after the event and the `member` of the transcript. From step 3 until the admission ends, the new device starts and accepts no pairing, and the transaction checks the start conditions again. An admission that stops earlier changes nothing.

## Messages

Each message is a [signed object](signed-object.md). The recipient is `member`, the relationship is 32 zero bytes, the trust head is the preceding identity state, and the evidence binding is null. The new device also uses this head and not its first state, because it proves its keys for this identity.

| Type | Key usage | From | Body |
| ---: | ---: | --- | --- |
| 13 | 1 | Admitting device | `[admission, challenge]`: the exact transcript bytes as a byte string, and 32 fresh secret bytes |
| 14 | 3 | New device | `[admission_id, admission_hash, new_bundle_hash]` |
| 12 | 1 | New device | `[admission_id, admission_hash, admitting_bundle_hash, new_bundle_hash, 2, challenge]` |

The types 14 and 12 have the form of the [pairing messages](pairing.md#messages). The hash separates the two uses, because the transcripts have different labels. A verifier MUST compare the hash with its own transcript, and MUST reject a zero relationship in a pairing and a nonzero relationship in an admission.

The admitting device compares the challenge in constant time, uses it once and then deletes the pending value. It signs the event only after it verified both messages of step 6. The evidence contains the challenge, so the challenge is not a secret after step 7.

## Evidence

```text
evidence = C([new_bundle_core, admission, possession, acknowledgment])
```

Each element is a byte string that holds one canonical item: the `DeviceKeyBundleCore`, the transcript, and the `signed-payload` maps of [CAPSULE-FORMAT.md](../../docs/CAPSULE-FORMAT.md#encoding) for the types 14 and 12 without key 3. The bundle core has at most 8 KiB, and the evidence has at most 24 KiB. The `evidence_binding` of the event is the SHA-512 hash of the evidence bytes.

A contact, the new device and each other device of the person check an admission in this order. Each difference is a rejection and changes no state.

1. The hash of the evidence is equal to `evidence_binding`, and each item is canonical and in its limits.
2. The event is type 2 with scope 0. It names the state that the contact accepted, and the next version.
3. `member` is the stored value of this person, `preceding_state_hash` is equal to the value of the event, and the permissions are equal to those of the event.
4. The hash of the bundle core is equal to `new_bundle_hash` and to `affected_bundle_hash` of the event. The core obeys the [bundle rules](key-bundle.md#devicekeybundlecore). Its device ID and its public keys are not in the state and do not belong to a device of another person that completed the pairing itself.
5. `admitting_bundle_hash` is the bundle of the device that endorsed the event, with management permission in the preceding state. The endorsement verifies against the stored keys of that device.
6. The possession and the acknowledgment name the device ID of the core, its approval bundle or its management bundle, and the header values and bodies of this page. Both signatures of each message verify against the keys of the core.

The contact then stores the new state and the bundle core. It thus has the keys to check later events and a [self-revocation](trust.md#self-revocation) of the new device. The admission gives no route and no relationship: the two devices still [pair](pairing.md) with the action "Add a device".

The proofs are fresh only for the admitting device, which made the challenge. A contact relies on that device for the freshness and for the proof of the decryption key, because a signature cannot prove a decryption to a third party. The later pairing proves each key to the contact directly.
