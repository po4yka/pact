<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-039: Persistent requests and revocation

- Status: Candidate. This decision extends [ADR-038](0038-candidate-decisions-and-trial-path.md) in candidate builds only.
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Common policy

The application and the candidate exchange use `pact-trust`. After a restart, an interactive request keeps the initial boot identifier and both clock readings. The interval cannot exceed five minutes. A different boot, a clock before its initial value, or expiry on either clock closes the request. If no boot identifier is available, an identifier for the process closes open requests at process death. Full terms stay in the journal for at most 90 days. The [deferred option](0045-device-continuity.md#deferred-checks-and-claims) has separate deadline and reboot rules.

## Self-revocation

The first offer fixes one local device card. The card remains available for self-revocation after the last contact is revoked. A device can issue a self-revocation for that card. Since 31 December 2026 the event is the [self-revocation of the trust registry](../../protocol/schemas/trust.md#self-revocation) with the trial labels. The card gives its device bundle, and its trust head is the first identity state of that bundle. A receiver computes the bundle from the card of a local pin and verifies both signatures. No field from an event can select a new key. The user keeps a copy outside the device. An offline peer must receive the event before it can act on it.

The application refuses the form that it made before 31 December 2026. This applies to a saved file, a text code, a QR code and a printed emergency copy. A user who has the phone makes a new one. For a lost phone, the old copy has no effect, and each contact blocks the device by hand.

## Release boundary

The shared policy does not authorize release of a capsule. A production exchange needs a frozen registry, an approved capsule provider, proof of key possession and key confirmation, an approved vault schema and migration, device acceptance, and the reviews of [the implementation sequence](../ARCHITECTURE.md#18-implementation-sequence). A candidate store is separate from the release vault. A release build must never import its pins or its decisions as trusted data.

## Candidate snapshot

The persistent constructor uses a separate encrypted file and device-only Keychain or Keystore items. A system authorization opens the journal key before Rust uses the store. A lock cancels pending authorization and closes access to the key. The native adapter authenticates the file before it passes bytes to Rust. The buffer includes the local receive seed. The app must not log, share, or back up this buffer. The approval and management signing keys stay in the platform provider. A new session checks both public pairs and the receive key against the saved card. Each new relationship has its own routing references. A repeated device identifier or signing key cannot replace an active or revoked pin. A stable card discloses the same device identifier to contacts during pairing.

The version 1 deterministic CBOR snapshot has seven fields. They are version 1, the local offer, the 32-byte receive seed, the first approval flag, the pins, the history and the authenticated replay index. [Version 2](0041-verified-device-links.md#verification-and-storage) adds device events and [restored data](0043-trial-data-recovery.md). [Version 3](0045-device-continuity.md#storage-and-acceptance) adds introduction state and circle membership. [Version 4](0046-remote-contacts.md#boundaries-and-format) adds remote contacts, and [versions 5 to 7](0052-trust-and-offline-recovery.md#storage-and-tests) add device keys, signed changes and aliases. The numbers in this file are layout versions: a current journal stores each number plus 32 ([upgrade](0043-trial-data-recovery.md#upgrade-from-an-earlier-pairing)). They are independent of the SQLite vault schema. The snapshot also holds at most one unfinished pairing of at most 64 KiB.

The maximum size is 4 MiB. The reader checks at most 64 pins, 4096 history rows and 32768 replay entries. Each pin holds the hash of the [pairing transcript](0038-candidate-decisions-and-trial-path.md#pairing-sequence), relationship identifier, peer card, the values of both offers, the accepted policy, the earlier relationships with the device, revocation flag, evidence and optional live operation. The replay key is the relationship identifier and the signed request identifier. Each relationship binds two fixed devices at epoch one. The history shows the device fingerprint from the saved card, even for a revoked contact. The device name alone cannot distinguish contacts.

New incoming history rows add an eighth field, a random 16-byte local reference. It stays with the entry when a review gets a new operation identifier. A locked client can retain this reference in memory to find the entry after an explicit unlock. The reference does not authorize a decision. It is absent from transferred packets and archives. The reader preserves the seven-field form of existing rows. Older readers reject the extended row.

A contact can have one active request at a time. Other contacts can have independent open requests. A pending request keeps its signed content and exact outbound packet. An incoming request keeps verified content. A new review gets a fresh operation identifier. A committed reply is available for redelivery until expiry or the next operation. After a lock, the app must reopen the store and select the contact. Deletion of completed history preserves the replay index, active requests, the first approval flag and revoked devices. Removal of a saved device is a different operation. It also deletes the replay entries and the requests of that device ([ADR-050](0050-remove-saved-devices.md)).

After each request or response signature prompt, compare the authenticated snapshot again. A concurrent change stops the operation before the next prompt. A writer compares the previous authenticated snapshot, writes the next snapshot atomically and checks it again before it returns bytes or a decision. A conflict or a failed write closes the session. If a final check fails after a successful commit, the core reports an unknown outcome. The next open reads the committed state. The system cannot recall bytes that a user already shared. Cancellation stops local acceptance. A local revocation blocks that device on this installation. For remote revocation the owner gives the saved signed event to each contact. The text form uses `pact-revoke1:` and unpadded base64url. A receiver verifies the event and records the revocation before it reports success.

## Commit and restart checks

Each live entry keeps the first clock reading and a later one, which moves in [steps of one minute](0045-device-continuity.md#deferred-checks-and-claims). A clock that goes back before the stored reading expires the entry. The core checks time again before and after publication. A valid answer to a different request leaves the pending request open. The storage callback must not show a prompt or call back into the exchange. Lock and the compare-and-swap use one publication lock. No signing or user prompt holds that lock. The writer reserves one history row per active pin and space for a revocation event on each pin that has no event. New ordinary operations fail if they would consume this reserve.
