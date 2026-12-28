<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-051: Contact lookup and message note for a received capsule

- Status: Candidate for the trial builds of [ADR-039](0039-persistent-requests.md). It replaces the manual selection of a device in [ADR-042](0042-offline-carriers.md#files).
- Date: 2026-12-23
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Problem

A messenger showed only `pact1:` and a long code, so a person who did not expect it could not know what to do. After the import, the user had to find and select the sender before Pact could open the capsule. A wrong selection failed with a general error.

## Contact lookup

The clear header of each capsule has a [routing reference](../RECIPIENT-KEY-LIFECYCLE.md#routing-references). [Rust](../../crates/pact-trial/src/delivery.rs) compares it with the inbound references of each active contact: the current pair, and the previous pair while the core still opens capsules for it. The call returns the relationship only when exactly one contact matches. It opens no key and selects no contact. A malformed capsule, an unknown reference, an expired route and a revoked contact give no result.

The result is a hint. A person who saw one capsule can copy its reference into another one. Thus the apps follow these rules:

1. Select the matching contact, and show its saved name and fingerprint. Say that Pact has not verified the sender yet.
2. Open the capsule only after the user starts the check. The core then verifies the capsule for the selected contact as before.
3. Without a match, say that no saved contact matches. Do not offer a check. One case has no such text: when the user pastes a message on Android while a contact is open. The core then tries to open the capsule for that contact and refuses it.
4. If a key change or the trust policy pauses the contact, show the reason and do not open the capsule.
5. A capsule of another contact does not go to the selected contact. This rule applies to a file, a paste, a QR code and Bluetooth. The app shows the other contact first. An open draft or send screen stays open on iPhone, and the user selects the other contact.
6. On iPhone, show a waiting capsule at the top of the list, and scroll to it. Do not say that there are no requests while a capsule waits.

The lookup needs an unlocked journal. A capsule that waits before the unlock tells nothing about its contact. A lock removes a capsule that the lookup took. On Android, a shared message that the user did not open yet can wait for the next unlock.

## Message note

The text that goes to the share sheet starts with one sentence in the language of the sender. It says that this is a Pact message and how to open it. The capsule is the last paragraph. The note MUST NOT contain the kind, the terms, the names or the deadline, because the messenger can read it. The prefix `pact1:` already shows that the message is from Pact.

A decoder accepts a text with exactly one word that starts with `pact1:`. White space separates the words. The limit of 96 KiB applies to the whole text. A text with two capsules is ambiguous, and the decoder rejects it. The note does not change the capsule form of [decision 12](0049-protocol-freeze.md#decisions). An older trial build rejects a text with a note, so both phones need the same trial version. The text of a public revocation has no note.

## Not included

- **URL scheme.** The trial registers none. [ARCHITECTURE.md §8.3](../ARCHITECTURE.md#83-capsule-representations) does not recommend a capsule in a URL.
- **Share extension on iOS.** iPhone users copy the message and paste it. An extension is a second process, and it needs an App Group in the developer account to give the text to Pact. On 28 December 2026 the owner decided to add both before version 1. The extension needs its own threat analysis, because it handles a message before Pact opens.

## Checks

The Rust tests cover requests and replies between three phones, a changed ciphertext, malformed input, a revoked contact, an unfinished key change, and a receive key change before and after the end of the previous route. The tests of each app cover the selection, the missing match, a paused contact, a paste for another contact and a lock.
