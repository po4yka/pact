<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pairing and key confirmation: candidate registry

This is a candidate for [Stage A](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol). It gives an encoding to the in-person pairing of [ARCHITECTURE.md §6](../../docs/ARCHITECTURE.md#6-device-pairing) and to the proofs of [CRYPTOGRAPHY.md §4.5](../../docs/CRYPTOGRAPHY.md#45-proof-of-possession-by-key-purpose). The crates `pact-trust` and `pact-protocol` implement the encoding and the checks. Only the [trial](../../docs/adr/0038-candidate-decisions-and-trial-path.md#pairing-sequence) runs the sequence, with its own labels, and no release build has it. The [Tamarin model](../models/README.md) of this transcript is a [condition of the freeze](../../docs/ARCHITECTURE.md#172-protocol-attacks), and some of its properties have no result yet. It found a relay of the QR codes, and the [check of the name](#check-of-the-name) is the answer to it. A result of the model can change this page.

Use the [encoding rules of the signed object](signed-object.md#encoding-rules). The initiator is the device that shows the first QR code. Role 1 is the initiator and role 2 is the responder. The [remote pairing](remote-pairing.md) uses the offer and the messages of this page with other commitment codes and a different transcript label.

## Sequence

| Step | From | Carrier | Content |
| ---: | --- | --- | --- |
| 1 | Initiator | QR code, scanned in person | `[1, 1, pairing_id, offer_hash]`: format version, role and the commitment to its offer |
| 2 | Initiator | Any | Its offer, bundle core, [biometric bundle](key-bundle.md#biometric-bundle) or null, [identity state](trust.md#canonical-trust-state) and [identity policy](trust.md#identity-policy) |
| 3 | Responder | QR code, scanned in person | `[1, 2, pairing_id, offer_hash]` |
| 4 | Responder | Any | The same five items of the responder |
| 5 | Initiator, then responder | Capsule | Pairing confirmation, message type 13, with the relationship policy and a fresh secret challenge |
| 6 | Each | Capsule | Approval key possession, message type 14 |
| 7 | Each | Capsule | Key acknowledgment, message type 12, with the challenge of the peer |

A device accepts an offer only if its hash is equal to the scanned commitment, and a bundle core only if its hash is equal to the hash in the offer. The state must hash to the trust head of each signed pairing message, must contain the policy hash, and must list the device with its bundle hash and not with the permissions `[0, 0]`. The device does not need management permission: the types 12 and 13 use its management keys to prove possession, and they change no trust state. Thus the contact can check later trust events and a self-revocation that this device signs. It has no keys to check an event of another device in the list, unless it accepted the [admission](admission.md) of that device. A device MUST reject a state in which an entry has a device ID or a bundle hash of its own devices, or of a device of another person that completed steps 5, 6 and 7 itself. An entry that a peer only listed in its state blocks no other person. Before the first signed message, these two items are not authenticated, and the screen must not show them as verified.

The initiator selects the relationship policy. The responder signs its confirmation only after the user reviewed the permissions of that policy.

The carrier in steps 2 and 4 can read the names, members, routes and public keys. Use a local channel if this metadata is sensitive.

A QR code that arrives as a forwarded image does not satisfy steps 1 and 3. Rust cannot detect this, so the screen text must tell the user to scan the other phone directly.

A device stores the contact as trusted only after it verified steps 5, 6 and 7 of the peer. Before that, the routes are provisional and carry only types 12, 13 and 14. A lost message leaves the state "waiting for completion", and a resend uses the stored bytes.

### Check of the name

Two dishonest people can each show the QR code of an honest person on their own phones. Each honest user then scans a phone directly, but the two honest phones pair with each other under wrong names ([trace](../models/README.md#falsified-peer_view_agreement)).

Thus, before its first signed message, the application MUST show the `device_name` from the offer of the peer and ask the user if this is the name of the person in front of the user. If the user says no, the exchange ends and the device stores no contact. The screen must not show the name as verified. Before the first pairing, the application MUST ask the user for a name that the contacts recognize.

With this check, the [model](../models/README.md#with-the-check-of-the-name) verifies that each user stores the phone of the selected person, if the peer phone belongs to an honest person. The check depends on the names. A name such as `iPhone`, or two people with the same name, defeats it. The name is a claim, so it proves nothing about a dishonest person.

## Offer

```text
offer_hash = SHA512(C(["Pact/PairingOffer/1", pairing_id, nonce, member, route, device_bundle_hash, device_name, biometric_bundle_hash]))
```

| Field | Type | Rule |
| --- | --- | --- |
| `pairing_id` | 32 bytes | From the CSPRNG of the initiator. The responder copies it |
| `nonce` | 32 bytes | Fresh for each pairing |
| `member` | 32 bytes | `MemberReference` of the person. All devices of one person have the same value |
| `route` | 32 bytes | The provisional reference for capsules to this device in this relationship |
| `device_bundle_hash` | 64 bytes | The [bundle hash](key-bundle.md#hashes) of this device |
| `device_name` | text | [Critical text](approval-request.md#encoding-rules) of at most 64 bytes |
| `biometric_bundle_hash` | null or 64 bytes | The [`signing_bundle_hash`](key-bundle.md#hashes) of the [biometric bundle](key-bundle.md#biometric-bundle) with key usage 4, or null for a device without this bundle |

A device MUST reject a biometric bundle whose hash is not the value in the offer, a bundle for the value null, and a value without a bundle. The rules below for a public key include the two keys of the biometric bundle. Thus this bundle cannot repeat a key of a device bundle or of another biometric bundle.

A device MUST reject an offer that repeats its own nonce, member, route, device ID or any of its public keys. It MUST reject a device ID, a route or a public key that it already stores for a contact, except as the three actions below permit. The device ID is the hash of the keys in the core ([key bundle](key-bundle.md#device-id)), so another person cannot use it with other keys to block a pairing with that device. The [transcript](#transcript) gives the rules for `relationship_id`.

The `member` value is a claim of the peer. Each contact of a person knows it, so another person can copy it. If the value is already stored for a contact, the device MUST stop, unless the user first selected that contact and one of these actions. A person who lost the last device has a new identity and a new value ([additional decision 2](../../docs/adr/0049-protocol-freeze.md#additional-decisions)). Thus at each pairing the application asks if this person replaces an existing contact, also for an unknown value. The screen then names the contact.

- **Add a device.** The identity state that the peer sends with the offer must be equal to the stored state of that person, and it must list the new device. The device ID and the bundle hash in the offer must be equal to one entry of that stored state, and this entry must not have the permissions `[0, 0]`. Thus the stored values of a listed device, also of an [accepted admission](admission.md), are permitted here. The added device gets its own `relationship_id` ([additional decision 1](../../docs/adr/0049-protocol-freeze.md#additional-decisions)). If the version of the state is higher, the contact first needs the trust events between the two states.
- **Replace the contact.** In one transaction, after it verified steps 5, 6 and 7 of the peer, the device ends the trust in all stored devices of that person and stores the new state. A pairing that stops earlier changes nothing. The new pairing needs a new device ID and new keys, because the stored values stay rejected.

- **Change the relationship.** The offer must have the stored `member`, device ID, bundle hash and identity state of a device that is paired and not revoked. The `relationship_id` and the routes must be new. In one transaction, after steps 5, 6 and 7 of the peer, the device closes the open requests of the earlier relationship with that device, ends that relationship and stores the new one with its policy ([additional decision 3](../../docs/adr/0049-protocol-freeze.md#additional-decisions)). A pairing that stops earlier changes nothing.

Each of these actions in person can add, replace or remove the biometric bundle of the device. The application MUST show this change before the user confirms the pairing. "Change the relationship" can thus have a new biometric bundle, or keep the stored one. The two other actions store a device that has no stored biometric bundle.

In version 1, a device that must change one key of its device bundle also uses a new device identity, and pairs again with each contact. The meeting in person, and not the value, shows who holds the phone.

## Transcript

```text
transcript      = C(["Pact/Pairing/1", ...])
transcript_hash = SHA512(transcript)
```

The transcript is an array of 17 elements.

| Index | Field | Type |
| ---: | --- | --- |
| 0 | label | Exactly `Pact/Pairing/1` |
| 1 | `pairing_id` | 32 bytes |
| 2, 3 | nonce of the initiator, nonce of the responder | 32 bytes each |
| 4, 5 | bundle hash of the initiator, bundle hash of the responder | 64 bytes each |
| 6, 7 | member of the initiator, member of the responder | 32 bytes each |
| 8, 9 | device name of the initiator, device name of the responder | text |
| 10 | `relationship_id` | 32 bytes, from the CSPRNG of the initiator |
| 11, 12 | route to the initiator, route to the responder | 32 bytes each |
| 13 | `agreed_protocol_profiles` | Exactly `[1, 2]` |
| 14 | `initial_trust_policy_hash` | 64 bytes, the hash of the [relationship policy](trust.md#relationship-policy) |
| 15, 16 | `biometric_bundle_hash` of the initiator, `biometric_bundle_hash` of the responder | null or 64 bytes each |

The confirmation of the initiator is the first message that carries `relationship_id`. The other elements come from the two offers and the selected policy. Each device builds the transcript from its own copy of the offers and compares it with the received bytes.

A device MUST keep each `relationship_id` that it made as initiator, or that it accepted as responder in the type 13 of an initiator, also after the pairing failed or ended. A responder MUST reject a type 13 of an initiator with a `relationship_id` that is one of these values, that it stores for a contact, or that has 32 zero bytes. An exact copy of the type 13 that it accepted in the same exchange is a resend and not a second use. These rules apply to the pairing in person and to the [remote pairing](remote-pairing.md). Without them, a dishonest person who learns the `relationship_id` of an unfinished pairing, for example from a log, can send it in a new pairing. The responder then stores the device of that person with the value that the initiator stored for the responder ([trace](../models/README.md#trace-against-no_unknown_key_share)). A rule for open and stored pairings only is not sufficient, because the responder deletes an unfinished pairing when it fails or ends.

The logical structure of §6.2 has no member references and no device names. This page adds them, and the two biometric values of [ADR-054](../../docs/adr/0054-biometric-approval-key.md). Without the member references, no signed data connects `intended_responder` of a request to the device that paired. The device name is on the review screen, so it must be authenticated.

## Messages

Each message is a [signed object](signed-object.md) in one capsule. The recipient is the member of the peer, the relationship is `relationship_id`, and the trust head is the current identity state of the sender. The evidence binding is null.

| Type | Key usage | Body |
| ---: | ---: | --- |
| 13 | 1 | `[transcript, relationship_policy, role, challenge]`: the exact transcript bytes and the exact bytes of the [policy item](trust.md#relationship-policy) as byte strings, the role of the sender, and 32 fresh secret bytes. The hash of the policy item must be element 14 of the transcript |
| 14 | 3 | `[pairing_id, transcript_hash, device_bundle_hash]`: the bundle hash of the sender |
| 12 | 1 | `[pairing_id, transcript_hash, initiator_bundle_hash, responder_bundle_hash, role, challenge]`: the role of the sender and the challenge that the peer sent |

The verifier compares the received challenge with its pending value in constant time. The challenge MUST NOT occur in a QR code, an offer, a log or a stored transcript. A role that is equal to the own role is a reflected message and a rejection.

No message of the pairing proves possession of the biometric keys. The two people sign the hash of the bundle, and the first approval with key usage 4 is the proof. Before that, the application MUST say that the phone reports this key, and not that the key is verified.

Each party makes three composite signatures. With a prompt for each key use, this is up to six prompts for each person. [Decision 5](../../docs/adr/0049-protocol-freeze.md#decisions) gives a variant with four.

In Stage B, types 12, 13 and 14 have other bodies. The trial device links also use types 13 and 14 with those bodies. None of these messages decodes under this page.

The [vectors](../vectors/README.md) give the bytes of the two offers, the transcript and the three messages of the initiator.
