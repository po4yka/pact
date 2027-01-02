<!-- SPDX-License-Identifier: MPL-2.0 -->

# Trust state, events and policies: candidate registry

This is a candidate for [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol). It gives one encoding to the governing events of [ARCHITECTURE.md §11.2](../../docs/ARCHITECTURE.md#112-governing-events). `crates/pact-trust` has the codecs and the checks of the state, the event, the self-revocation and the two policies. The [trust store](../../crates/pact-protocol/src/trust.rs) of the release verifies the events, keeps them in the [encrypted journal](../../docs/adr/0048-release-journal.md#trust-records) and computes the [responder set](#responder-set) hash. No release application uses the store. The trial uses the format of the self-revocation of this registry with its trial labels. It has no waiting list and no identity policy for that event.

Use the [encoding rules of the signed object](signed-object.md#encoding-rules).

## Canonical trust state

```text
state_hash = SHA512(C(["Pact/TrustState/1", [version, policy_hash, relationship, devices]]))
```

| Field | Type | Rule |
| --- | --- | --- |
| `version` | unsigned integer | At least 1. The first state has version 1 |
| `policy_hash` | 64 bytes | The hash of the [identity policy](#identity-policy) |
| `relationship` | 32 bytes | 32 zero bytes, for the identity scope |
| `devices` | array | 1 to 16 entries in strictly ascending order of `device_id` |

A device entry is `[device_id, device_bundle_hash, management, approval]`. `management` is 0 or 1. `approval` is 0 for none, 1 for all intent types, or 2 for `contact_check` only. A revoked device stays in the list with both values 0. An event MUST NOT give permissions back to a revoked device or admit its identifier again. A list with 16 entries accepts no more devices. The user then needs a new identity.

The state contains no hash of an earlier state. The signed event binds that hash.

## Event

```text
event_body = [event_core, evidence_binding]
event_core = [event_type, scope, previous_state_hash, next_state_version, event_id, affected_bundle_hash, [management, approval], policy_hash]
event_hash = SHA512(C(["Pact/TrustEvent/1", event_body]))
```

This is the two-element form of [CAPSULE-FORMAT.md](../../docs/CAPSULE-FORMAT.md#encoding).

| Field | Rule |
| --- | --- |
| `event_type` | 1 permission change, 2 device admission, 3 device revocation |
| `scope` | Exactly 0, the identity scope. The value 1 is reserved for the relationship scope, and a decoder of version 1 rejects it ([additional decision 3](../../docs/adr/0049-protocol-freeze.md#additional-decisions)) |
| `next_state_version` | The version of the preceding state plus 1 |
| `event_id` | 32 bytes from the CSPRNG, not all zero |
| `[management, approval]` | The new permissions of the affected device. Type 3 requires `[0, 0]`. Types 1 and 2 refuse `[0, 0]` |
| `policy_hash` | The hash of the policy after the event. In version 1 it is equal to the policy hash of the preceding state |
| `evidence_binding` | Null, or the SHA-512 hash of the evidence bytes. Type 2 requires evidence, and types 1 and 3 refuse it |

An endorsement is a signed object of type 4 with key usage 1 and the payload `[1, event_hash]`. Its trust head is the preceding state, and the recipient and the relationship are 32 zero bytes.

A verifier answers that it **cannot verify** an event if an endorsement has all these properties: it names a signing bundle that the verifier does not know, its sender has management permission in the preceding state, the verifier does not have the bundle of that sender, and its trust head and payload agree with the event. The answer is not a refusal and changes nothing. A verifier can use the same event again after it gets the bundle. It gives this answer only if it would accept the event with that endorsement valid: it refuses an event that fails another check, and this answer records no conflict. The answer proves nothing, because the verifier checks no signature of that endorsement: a party with no key can cause it. An application MUST NOT treat the event as valid after this answer.

A **conflict** is a second valid event for one preceding state. No event of version 1 ends a conflict. This is a known limit: a revoked device keeps its keys. If it had management permission in an earlier state, it can sign a second event for that state, and a contact then has a permanent conflict. The owner accepted this limit. The endorsement of a device with a self-revocation mark does not count, so such a device cannot cause a conflict alone.

The [admission registry](admission.md#evidence) defines the evidence of an admission and the checks of the contact.

An event changes only the devices of the identity whose state it names. A verifier MUST NOT apply it to the same bundle hash or device ID in a different identity.

## Self-revocation

The self-revocation names no preceding state ([ARCHITECTURE.md §11.9](../../docs/ARCHITECTURE.md#119-self-revocation-for-a-user-with-one-device)). It has its own label ([decision 6](../../docs/adr/0049-protocol-freeze.md#decisions)), so it cannot be confused with an event that names a state.

```text
revocation_hash = SHA512(C(["Pact/SelfRevocation/1", [device_bundle_hash]]))
```

The endorsement is a signed object of type 4 with key usage 1 and the payload `[1, revocation_hash]`. The recipient and the relationship are 32 zero bytes. The signer is the management bundle in the bundle of `device_bundle_hash`, and the sender is the device of that bundle. A signer of a different device is an error, also if it has management permission. The device itself does not need management permission, because the event only removes the trust in the signer.

The trust head is the identity state of the signer when it signs, as in each [signed object](signed-object.md). The verifier checks only the form of the head. It MUST NOT use the head to reject the event, and it applies no reaction of [ARCHITECTURE.md §11.4](../../docs/ARCHITECTURE.md#114-limit-of-offline-revocation) to it: the event stays valid for each later state.

Rules for the contact:

- It takes the device bundle and the management keys from its own store, computes `revocation_hash` from that bundle, and verifies both signatures. It never takes a key from the event. If it does not know the bundle, it tells the user, changes no trust and keeps the event in a list of at most 16. It checks this list again after each admission and before a pairing makes a device trusted. When the bundle becomes known, the contact verifies the entry and removes it from the list. Only an exact copy is a duplicate, because an event that cannot be verified must not block a different one. If the list is full, the contact refuses the new event and says so, and the user can delete entries.
- It accepts the event only if the [identity policy](#identity-policy) that it accepted lists this path.
- Acceptance puts a permanent local mark on `device_bundle_hash`. The mark is not part of the canonical state, so the state version and the state hash do not change. For a contact that has all earlier events, later events of other devices still agree with the state.
- The mark also ends the [biometric bundle](key-bundle.md#biometric-bundle) of that device, because its hash contains `device_bundle_hash`.
- After acceptance, the contact rejects each message and each endorsement of that bundle that it did not accept before, for each state and each date in the message. A trust event that has such an endorsement and is not accepted yet does not count it. For example, a device admits a second device and is then revoked. A contact that gets the revocation first cannot accept the admission, because an admission by a thief looks the same. That contact must pair with the second device and select "Replace the contact".
- No later event removes the mark. A second copy of the event has no effect.

The open form is the canonical `signed-payload` map of [CAPSULE-FORMAT.md](../../docs/CAPSULE-FORMAT.md#encoding) without key 3, as one complete item of at most 8 KiB. It uses the same file, text and QR carriers as a capsule. The first values select the format: a capsule has a map at key 0, an open event envelope has a byte string at key 0 and an array at key 1, and this form has byte strings at both keys. The contact finds the pinned bundle by `signing_bundle_hash` in the signed bytes. In this open form, a decoder accepts only a self-revocation. A capsule of version 1 has no tag for it.

## Identity policy

```text
policy_hash = SHA512(C(["Pact/TrustPolicy/1", [threshold, self_revocation]]))
```

`threshold` is the number of distinct devices with management permission that must endorse an event. It is exactly 1 in version 1. The first state has one device, and no event of version 1 can change the policy. Thus one stolen device with management permission can admit or revoke devices alone. The owner accepted this risk ([decision 13](../../docs/adr/0049-protocol-freeze.md#decisions)). `self_revocation` is 1 if contacts accept the event of §11.9, or 0. Contacts accept that path only if the policy lists it.

## Relationship policy

```text
request_policy_hash = SHA512(C(["Pact/RelationshipPolicy/1", [version, intents, deferred_intents, confirmation_required]]))
```

`version` is the `PolicyVersion` of the request. `intents` is the strictly ascending array of permitted intent types. `deferred_intents` is the part of `intents` that permits the deferred profile. It can contain only types 1, 2, 8 and 9. `intents` can contain the types 1 to 5 and 7 to 9 of the [intent type table](approval-request.md#value-tables). Type 6 has no parser. `confirmation_required` is 0 or 1, for [Protected Confirmation](../../docs/ARCHITECTURE.md#144-protected-confirmation).

The signed request already carries `request_policy_version` and `request_policy_hash`, but no document defined the hashed content. In the trial, a contact from an in-person pairing has this content with the trial label. For a [remote contact](../../docs/adr/0046-remote-contacts.md), the hash is the transcript digest.

## Responder set

```text
permitted_responder_set_hash = SHA512(C(["Pact/ResponderSet/1", [device_bundle_hash, ...]]))
```

In version 1 the array has exactly one entry: the bundle hash of the device that gets the capsule. That device computes the hash from its own bundle and rejects a request with a different value. A later version can permit more entries, in strictly ascending byte order. No document defined this field of the [request](approval-request.md). The trial and Stage B put the bundle hash of one device directly in the field. [Decision 14](../../docs/adr/0049-protocol-freeze.md#decisions) selects this definition. [Additional decision 1](../../docs/adr/0049-protocol-freeze.md#additional-decisions) sets the number of devices.

## Difference from the current code

The code of the trial and Stage B uses the labels `Pact/Trial/TrustEvent/1` and `Pact/Trial/TrustState/1`. The content under them is different from this registry:

| Path | Trust event | Trust state |
| --- | --- | --- |
| This registry | `[core of 8, evidence]` | `[version, policy_hash, relationship, devices]`, four values for each device, in order of the device ID |
| [Stage B quorum](../../tools/compatibility/approval-exchange/QUORUM.md) and the [trial device link](../../crates/pact-trial/src/devices/event.rs) | The same form | The same form, but the devices are in role order |
| [Trial device changes](../../crates/pact-trial/src/trust/event.rs) | One array of 9 elements | The third element is the event ID, and each device has three values |

The meaning also differs: in Stage B, the approval value 1 permits only test contact checks. Here it permits all intent types.

Different content under one label is not permitted in a frozen profile. Thus the trial content has its own labels ([decision 1](../../docs/adr/0049-protocol-freeze.md#decisions)).
