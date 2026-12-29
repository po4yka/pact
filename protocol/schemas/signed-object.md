<!-- SPDX-License-Identifier: MPL-2.0 -->

# Signed object: candidate registry

This is a candidate. Stage A freezes the registry ([ARCHITECTURE.md §18.1](../../docs/ARCHITECTURE.md#181-stage-a-freeze-the-protocol)). Until then, these values MUST NOT be used to exchange production approvals. The object is `ToBeSigned` of [CRYPTOGRAPHY.md §7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object). In the [capsule format](../../docs/CAPSULE-FORMAT.md#encoding), types 1 to 3 and 5 to 14 use tag 0. Type 4 signs a commitment to an event in tag 1, or to a [self-revocation](trust.md#self-revocation), which has its own open form. `crates/pact-protocol/src/signed.rs` implements this schema for an approval request.

The two signatures sign the exact bytes of this object ([CRYPTOGRAPHY.md §7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object)). They are not part of it.

## Encoding rules

- The encoding is the deterministic CBOR of [CRYPTOGRAPHY.md §5.1](../../docs/CRYPTOGRAPHY.md#51-deterministic-serialization).
- The object is an array of exactly 11 elements in the order of the table. Each element is required. A missing, added, or reordered element is a rejection.
- An integer has the shortest form. A byte string has exactly the given length.
- After the decode, the decoder encodes the value again. The two byte sequences MUST be equal.
- A signed payload without evidence has this object and both signatures. It is at most 64 KiB ([CRYPTOGRAPHY.md §5.3](../../docs/CRYPTOGRAPHY.md#53-limits-of-the-first-version)). It adds 4,703 bytes to an object of at least 256 bytes: the map head, three keys, three byte string heads, and the two signatures. Thus the object is at most 60,833 bytes. In version 1 the complete capsule is at most 68 KiB, so each such object fits in the capsule ([CAPSULE-FORMAT.md](../../docs/CAPSULE-FORMAT.md)). The decoder checks the total size before it decodes.
- For an approval request, the fields other than the body take at most 275 bytes. This includes the largest trust state version, the null evidence binding, and the 3-byte head of the body byte string. Thus the request body is at most 60,558 bytes.

## ToBeSigned

| Index | Field | Type | Rule |
| ---: | --- | --- | --- |
| 0 | label | text | Exactly `Pact/SignedObject/1` |
| 1 | `protocol_version` | unsigned integer | Exactly 1 |
| 2 | `signature_profile_id` | unsigned integer | Exactly 1, `Pact-Sign-1` |
| 3 | `message_type` | unsigned integer | A value of the message type table |
| 4 | `key_usage` | unsigned integer | A value of the key usage table. The message type sets the permitted value |
| 5 | `signing_bundle_hash` | 64 bytes | `KeyBundleHash` of the signing bundle of the sender ([CRYPTOGRAPHY.md §6](../../docs/CRYPTOGRAPHY.md#6-key-bundle)) |
| 6 | `sender_device_reference` | 32 bytes | `DeviceId` of the sender device |
| 7 | `intended_recipient_reference` | 32 bytes | `MemberReference` of the recipient person |
| 8 | `relationship_reference` | 32 bytes | `RelationshipId` |
| 9 | `sender_trust_head` | array | The trust head array |
| 10 | `payload` | array | The payload array |

Type 4 identity endorsements have 32 zero bytes in fields 7 and 8. Version 1 has no relationship endorsement ([additional decision 3](../../docs/adr/0049-protocol-freeze.md#additional-decisions)).

For ordinary messages the recipient is a person. In version 1, each device of a person has its own relationship, so a sender signs a message for one device ([additional decision 1](../../docs/adr/0049-protocol-freeze.md#additional-decisions)). The receiver checks that its routing entry belongs to that member and relationship ([CAPSULE-FORMAT.md](../../docs/CAPSULE-FORMAT.md#encoding)).

Trust head ([ARCHITECTURE.md §11.2](../../docs/ARCHITECTURE.md#112-governing-events)):

| Index | Field | Type | Rule |
| ---: | --- | --- | --- |
| 0 | `version` | unsigned integer | `TrustStateVersion` of the identity-scope trust state of the sender. It is at least 1; the decoder rejects 0 |
| 1 | `state_hash` | 64 bytes | `TrustStateHash` of that state |

Type 4 uses the two-element payload `[1, event_hash]`, or `[1, revocation_hash]` for a [self-revocation](trust.md#self-revocation). Other types use the following payload.

| Index | Field | Type | Rule |
| ---: | --- | --- | --- |
| 0 | tag | unsigned integer | Exactly 0, a message |
| 1 | `message_body` | byte string | The exact canonical bytes of one body item of the message type |
| 2 | `evidence_binding` | null or 64 bytes | Null if the message type has no evidence |

## Value tables

Message type:

| Value | Message type | Key usage | Body | Evidence | Decoder |
| ---: | --- | --- | --- | --- | --- |
| 1 | Approval request | 2 | [ApprovalRequest](approval-request.md) | None: the binding is null | Supported |
| 2 | Approval response | 2 or 4 | [ApprovalResponse](approval-response.md) | Optional Android confirmation proof | Exact comparison with the pending operation |
| 3 | Recipient key update | 1 | [Stage B update](../../docs/RECIPIENT-KEY-LIFECYCLE.md#stage-b-remote-update) or [trial rotation](../../crates/pact-trial/src/rotation/message.rs) | None | Stage B and trial, per relationship |
| 4 | Governing endorsement | 1 | [Stage B quorum](../../tools/compatibility/approval-exchange/QUORUM.md), [device link](../../docs/adr/0041-verified-device-links.md) or [self-revocation](../../docs/adr/0039-persistent-requests.md#self-revocation) | Event body when applicable | Stage B and trial |
| 5 | Contact consent | 1 | [Admission](../../tools/compatibility/approval-exchange/ADMISSION.md#message-checks) | None | Stage B only |
| 6 | Selected contact disclosure | 1 | Admission | None | Stage B only |
| 7 | Route offer | 1 | Admission | None | Stage B only |
| 8 | Route offer submission | 1 | Admission | None | Stage B only |
| 9 | Route introduction | 1 | Admission | None | Stage B only |
| 10 | Direct route reply | 1 | Admission | None | Stage B only |
| 11 | Direct key challenge | 1 | Admission | None | Stage B only |
| 12 | Direct key acknowledgment | 1 | Admission | None | Stage B only |
| 13 | Pairing confirmation | 1 | [Possession](../../tools/compatibility/approval-exchange/ADMISSION-EVENT.md) | None | Stage B and trial device links |
| 14 | Approval key possession | 3 | Possession | None | Stage B and trial device links |

The trial uses its own [introduction](../../docs/adr/0045-device-continuity.md#introduce-one-linked-phone) format. Shared type numbers do not establish interoperability with Stage B.

Version 1 of the protocol has only the types 1, 2, 4, 12, 13 and 14 ([decision 8](../../docs/adr/0049-protocol-freeze.md#decisions)). The types 3 and 5 to 11 are reserved, and a decoder of version 1 rejects them. The [pairing registry](pairing.md) and the [admission registry](admission.md) define the bodies of the types 12, 13 and 14, and the [trust registry](trust.md) defines type 4. The table and the next paragraph describe the tests of Stage B and the trial, which use other bodies.

For Stage B types 5 through 12, the signed message body contains two byte strings: the expected link or offer transcript commitment and the type-specific body. Types 6 and 8 use the private D1–D2 relationship. The other types keep the original contact relationship. The recipient reference identifies the member. D1 and D2 belong to the same member. Each sender binds its accepted trust head.

Key usage ([ARCHITECTURE.md §5.4](../../docs/ARCHITECTURE.md#54-public-key-bundle)): 1 is device management, 2 is approval, and 3 is possession of the approval keys in pairing, device admission, Stage B admission and trial device links. The value 4 is an approval with the [biometric bundle](key-bundle.md#biometric-bundle). An encryption key does not sign, so it has no value.

An integer that is not in a table is malformed input. A key usage that is in the table but is not a value of the message type is malformed input.

## Approval request

For message type 1, the three references are copies of fields of the request body. The decoder rejects an object in which they are different:

| Signed object | Request body |
| --- | --- |
| `sender_device_reference` | `initiator_device_id` |
| `intended_recipient_reference` | `intended_responder` |
| `relationship_reference` | `relationship_id` |

The verifier accepts the object only if all of these are true:

- the object decodes under this schema;
- `signing_bundle_hash` is the hash of the pinned bundle of the sender, and that bundle is an approval bundle;
- `sender_device_reference` is the device of that bundle;
- the P-256 signature and the ML-DSA-87 signature are both valid for that bundle ([CRYPTOGRAPHY.md §7.1](../../docs/CRYPTOGRAPHY.md#71-domain-separation-and-the-common-signed-object)).

The verifier hashes the exact signing input with SHA-512. Before the caller can read the signed content, it must bind the request to the authenticated route and local responder permissions ([ARCHITECTURE §7.6](../../docs/ARCHITECTURE.md#76-approval-algorithm)).

The verifier receives the pinned bundle and device from the caller. The [trial journal](../../docs/adr/0039-persistent-requests.md#candidate-snapshot) stores the cards separately from the release vault.

## Open

- The [conditions](../../docs/adr/0049-protocol-freeze.md#work-that-a-decision-does-not-replace) of the freeze.
