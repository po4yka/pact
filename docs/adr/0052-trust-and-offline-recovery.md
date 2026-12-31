<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-052: Trust changes and offline recovery

- Status: Candidate for the main trial. The [release conditions](../RELEASE-READINESS.md) still apply. Use test data. Keep the protected journal separate from the release vault.
- Date: 2026-12-20. This record had the number 47 until 24 December 2026.
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Change the permissions of a linked phone

The [signed link](0041-verified-device-links.md) identifies one primary phone and one secondary phone. The primary is the sole issuer of subsequent changes in this trial. A recipient needs the accepted link and both pinned cards. Inspect both identities before accepting a link. Each recipient must separately review and accept the update. A device proposal in a request only records consent.

The [event reader](../../crates/pact-trial/src/trust/event.rs) reconstructs the preceding policy from the exact link and both device bundles. It checks the canonical body, issuer, purpose and both management signatures. The previous state hash binds the policy, version, last event identifier, devices and permissions. The link is version 2. Changes start at 3. Reserve version 66 for a terminal revocation. Each update fits in 8192 bytes. Each update file is public and can reveal an association between the devices.

| Change | Effect on this installation after acceptance |
| --- | --- |
| Contact checks only | Stop other requests involving the secondary. The restriction applies to every contact on the secondary phone. |
| Allow ordinary requests | Restore only what the pairing permits. A remote pairing permits only what [ADR-053](0053-new-request-types.md#remote-contacts) permits. |
| Revoke | Close affected operations and block the secondary. No later change can restore it. A primary that already blocked its secondary locally can still issue this change. |

The [local log](../../crates/pact-trial/src/trust/policy.rs) orders changes by version and checks each previous hash. Keep a later signed event across a gap. Show the first missing version. Filling a gap can activate later changes that the recipient already accepted. Show those changes before confirmation. An identical event has no second effect. A different state at the same version is a conflict. A divergent event below a later known version indicates possible rollback. Suspend affected requests during a gap, conflict or possible rollback. Never use arrival time to choose a branch.

After a change, signed requests and replies between the two linked phones use the agreed trust head. Other relationships keep their own pins. Both linked devices can send the original link again. Only the primary can send saved changes from history. A third party can inspect the history but cannot export these records. The trial has no [circle check for this transfer](../ARCHITECTURE.md#114-limit-of-offline-revocation). An offline contact can miss a change. The trial cannot certify global freshness, resolve a fork automatically or detect restoration of a complete older store without other evidence.

## Change the receive key on the device

[Device rotation](../../crates/pact-trial/src/rotation/device.rs) stages a single new receiving generation. Each contact needs a distinct route and the [offer, challenge and proof](0045-device-continuity.md#change-a-receive-key). New contacts must also confirm the active generation. Keep the proof until the contact receives it. The list of contacts awaiting a change cannot prove delivery.

Finish incoming challenges before staging a planned change. This keeps the key that the phone needs to open the proof. Each contact needs space for the new route in its bounded history. Reject a planned change before staging if a route cannot advance. Emergency closure can interrupt the exchange and can leave a contact without a usable route. For a planned change, keep at most one previous application generation. Measure the common overlap from staging. End it on reboot, a backward step of the elapsed clock, another change or at 24 hours. The original request deadline still applies. Never export an old pending request again. While it remains valid, the sender can still cancel it or accept a reply by file or QR. Emergency closure and conversion from separate active contact keys have no overlap. Public predecessor information can remain for a later offer. The original enrollment seed remains separate for pairing. The application cannot select it as a retired route after closure.

Complete one phone's change before changing the peer. If both discard the last usable channel independently, the trial can lose that route. Do not reopen a closed generation to recover it.

## Paper and screen transfers

The [emergency copy](../../crates/pact-trial/src/emergency.rs) contains a public card and its original signed self-revocation under the domain `Pact/Trial/Emergency/1`. The copy has a 16 KiB limit. Print one complete sequence of `pact-emergency` QR codes. A second installation can check the signatures without a saved contact. Compare the device identifier with a separate trusted record. Each contact must still verify the original event against its own pin. A holder can publish the event. Keep the pages private and separate from the encrypted archive and its key.

A request uses `pact-capsule`. A reply uses `pact-reply`. Use the [multipart decoder](../../crates/pact-trial/src/qr/mod.rs) and the same review and replay checks as for files. A frame from a different set cannot contribute to this message. Changing the message requires a new scan. A successful scan grants no permission.

## Storage and tests

The [writer](../../crates/pact-trial/src/journal/codec.rs) uses version 5 for device keys, version 6 for signed changes, version 7 for [private contact aliases](../../crates/pact-trial/src/journal/codec/aliases.rs) and version 8 for the [used relationships](../../protocol/schemas/pairing.md#transcript). Version 7 appends a list of relationship IDs and local names, nonempty in layout 7. Each ID must occur once and must match a saved pin. The list can coexist with an empty event list. An in-person upgrade moves the alias to the new pin. The alias does not enter signed terms or archive exports. Version 8 appends a nonempty list of each `relationship_id` that a pairing in person made or accepted, and of each relationship of a removed contact. Each value occurs once, and no failure, close or removal deletes it. The list holds at most 4096 values. A full list stops new pairings in person and the removal of a contact. It retains the previous layouts when the corresponding fields are absent. A newer reader verifies the saved links and signatures again. The journal reserves room for terminal events. Older snapshots that already consume this space can still open. Clear completed history if an older snapshot has insufficient space. Do not downgrade a trial installation. The numbers in this file are layout versions: a current journal stores each number plus 16 ([upgrade](0043-trial-data-recovery.md#upgrade-from-production-labels)).

Run the [physical device cases](../DEVICE-TEST-PLAN.md#p4-trust-and-recovery) separately from the [Rust tests](../../crates/pact-trial/src/tests/persistence). An emulator or a generated PDF alone cannot establish camera or print quality.
