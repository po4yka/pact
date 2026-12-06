<!-- SPDX-License-Identifier: MPL-2.0 -->

# Stage B quorum candidate

The four participants run one permission change. Collector and Voter are two devices of one test identity. Relay and Reader are contacts. None of these roles grants authority outside this trial. Start a fresh session for another event. The trial has no production registry, approval flow or remote admission.

## Setup

Each participant selects a different role, the same scope and the same circle setting. Transfer each public card to the other three participants. Check both the roles and the entire first code together in person. Share each encrypted introduction file in the same way. Check the entire second code. Each device opens its own entry with its protected X-Wing seed. The second code includes the encrypted files and secrets recovered from them. Reject repeated roles, signing keys, device IDs, nonces or encryption keys. No certificate or confirmation key is part of this trial.

## Vote and deliver

1. Review the change on both voting devices. Each authorizes both management signatures. Version 1 permits both devices to approve in the selected scope. Version 2 removes that permission from Voter. Both management permissions stay active.
2. Copy Voter's encrypted vote to Collector. One vote is insufficient. Only the collection step takes a single endorsement. Collector checks both votes together and commits the full change.
3. Export the event separately to Voter and Relay. Each recipient checks the complete envelope under its pinned version 1 policy. A repeat with the same event hash returns Duplicate without another state change.
4. Relay can forward an accepted identity event to Reader only if the identity and Reader share a circle at Relay. Relay encrypts the original bytes in a new HPKE context. Reader verifies the original votes. The last hop contributes no vote. A relationship event applies only to the relationship with Relay and MUST NOT be forwarded.

An export gives no delivery receipt. The host can keep a copy. A conflict blocks further exports. Lock ends the trial. A fresh trial uses a new key and new pins. It cannot resume or approve a previous session.

## Candidate encoding

Use the existing deterministic CBOR rules. Role order is Collector (0), Voter (1), Relay (2), Reader (3). The scope is identity (0) or relationship (1). The policy pins the trial and requires both management devices. Only the removal of Voter's test approval permission is supported.

The canonical state is [version, policy_hash, relationship, devices]. Each device entry is [device_id, bundle_hash, management, approval] in role order. Each permission is 0 or 1. The relationship is 32 zero bytes for the identity scope. The initial version is 1.

The event core is [1, scope, previous_state_hash, 2, event_id, voter_bundle_hash, [1, 0], policy_hash]. The event body is [core, null]. This event permits no other evidence. Compute the two domain-separated hashes in ARCHITECTURE §11.2 over canonical items. The identity head in an endorsement is always the version 1 identity head. Both references are 32 zero bytes for an identity endorsement. A relationship endorsement names Relay and the pinned relationship.

Pact-Sign-1 type 4 uses management purpose 1 and payload [1, event_hash]. Both signatures of each pinned device MUST match its entire expected signed object. The Pact-Seal-2 content has tag 1. Only Voter to Collector can carry one vote. This fragment cannot apply an event. Other deliveries require exactly two distinct authorized votes in either order. The carrier and the order of the votes have no effect on event identity.

## Compared inputs

The card is [role, card_bytes]. The first code is SHA-512 over [4, 2, scope, common_circle, card_hash_0, card_hash_1, card_hash_2, card_hash_3]. The circle flag is 0 or 1. Use the existing Stage B cards, bundle hashes and management key hashes.

An introduction is [role, entry, entry, entry]. Entries follow role order and omit the sender. Each entry is [enc, ciphertext]. HPKE uses the first code as info and the sender's card hash as AAD. The plaintext is [generation, route, reference, secret]. The sender chooses a fresh 32-byte inbound route for each peer and one random 32-byte reference and secret for this round. The second code hashes [first_code, opening_0, opening_1, opening_2, opening_3]. Each opening is [SHA512(introduction_file), reference, SHA512(secret)]. Both codes use SHA-512 over canonical CBOR. The devices compare all bytes. They MUST NOT activate routes until both comparisons succeed.

The policy hash is SHA512(C([2, second_code])). Collector's reference supplies the proposed event ID. Relay's card nonce and reference supply the recipient and relationship for a relationship endorsement. The local transport relationship uses the reference of the higher numbered endpoint. Only the four directed trial paths use these routes. No trial path can process approval requests or responses.

## Storage and limits

One foreground controller serializes commands and publications for each vault. Rust pins the initial state and reserves a voting device's vote before signing. A failed prompt ends the session. The [encrypted trust root](../../../docs/VAULT-AND-ARCHIVE.md#local-schema-version-2) stores the state and event hashes. A signed conflict must have two valid endorsements under the same preceding policy. A failed verification does not create a conflict. The trial has no conflict resolution.

The first full envelope stays in Rust until lock. Only sealed packets go to the export journal. Repeat export to the same destination reads the committed bytes. At handoff Rust checks the destination route, event status and journal digest again. A duplicate delivery cannot replace the bytes chosen for forwarding.

This is a four-party test of a single transition. It uses no production trust roots, general event registry, contact database or background delivery. A comparison authenticates the participants through their in-person check. It does not attest hardware or prove that four different people operate the devices.
