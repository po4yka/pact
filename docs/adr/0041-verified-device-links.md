<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-041: Verified links between two devices

- Status: Candidate. This decision extends [ADR-039](0039-persistent-requests.md) in the trial exchange only.
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Decision

A primary device (D1) can endorse one secondary device (D2). The link records an association between two independently verified cards. Each device retains its own keys, contacts, requests and history. An endorsement gives D2 no power to manage D1, answer requests addressed to D1, or contact D1's peers. Each request still names one recipient.

1. Pair D1 and D2 in person with the [five codes](0038-candidate-decisions-and-trial-path.md#pairing-sequence). The hash of the pairing transcript covers the two cards and both offers. This trial requires receive generation 1 on both devices.
2. On D2, select D1 by fingerprint. Authorize a proof with both approval keys and then both management keys. Give the proof to D1.
3. On D1, select D2 by fingerprint and confirm the admission. Rust checks the proof against the selected pair and the complete hash of its transcript. Both D1 management keys sign the event. The app can share the event after the journal commits it.
4. Give the event to D2. D2 checks its own card, the pinned D1 card, the hash of the transcript and all six signatures. After a restart, either device with a saved link can share the same event again.
5. A contact can verify the association after a separate in-person pairing with each device. The contact checks the signed hash of the transcript but has no access to the D1–D2 pairing messages. The event cannot add a contact or replace a key.

The proof and event are signed public data. A copy can reveal a stable association between device identifiers. The event includes the D2 card and its display name. Share these files only with the intended participants. No file contains a private key, a receive seed or a route introduction.

## Verification and storage

The trial uses the [Stage B admission statements and event](../../tools/compatibility/approval-exchange/ADMISSION-EVENT.md) with the persistent trial cards. D2 signs type 14 for approval and type 13 for management. D1 endorses type 4 under the previous one-device policy. The reader reconstructs the objects from local cards and checks their exact bytes. The limits are 12 KiB per proof and 32 KiB per event. A local signing operation has a five-minute prompt window on both clocks. A portable proof has no time limit. It binds one setup and still needs a D1 endorsement.

After each signature prompt, Rust reads the authenticated journal again. If another session changed the journal, Rust stops the operation before the next prompt. The final write still requires the same journal snapshot.

The version 2 journal adds two fields to the seven-field version 1 array. The first contains up to 32 public events. The last holds the bytes of restored records, or an empty byte string. The same 4 MiB limit applies. A journal with neither extension retains version 1 unless it uses [version 3 state](0045-device-continuity.md#storage-and-acceptance). On open, Rust checks each stored event again, including events for revoked devices. The numbers in this file are layout versions: a current journal stores each number plus 16 ([upgrade](0043-trial-data-recovery.md#upgrade-from-production-labels)).

An identical event is safe to deliver again. A different event for either device fails once this installation has saved a link. Revocation hides that link and prevents reuse of the transition. It leaves the other device's independent pairing intact. Offline participants learn about a revocation only when they receive and verify it. A proof alone does not reserve either device. Separate installations can receive conflicting endorsements before they exchange events. The trial has no global conflict resolution.

## Limits

The link alone requires independent pairing for each route. [ADR-045](0045-device-continuity.md) adds a separate introduction with consent. It does not implement the [Stage B contact disclosure and route introduction](../../tools/compatibility/approval-exchange/ADMISSION.md), a quorum change, or an automatic transfer of trust. The trial makes no claim of wire compatibility with the Stage B apps. [Architecture §11.1](../ARCHITECTURE.md#111-adding-a-second-device) describes the proposed introduction path. The release gates in ADR-039 still apply.
