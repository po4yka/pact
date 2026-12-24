<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-042: File, system share and Bluetooth LE transfer

- Status: Candidate for the trial builds of [ADR-039](0039-persistent-requests.md). [ADR-051](0051-delivery-hints.md) replaced the manual selection of a device for a received capsule.
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Files

A `.pact` file (`application/vnd.pact.capsule`) contains the exact bytes of one encrypted capsule or one public self-revocation. The file limit is 69,632 bytes ([decision 12](0049-protocol-freeze.md#decisions)). A revocation has a separate limit of 8,192 bytes. Both clients can open a file from the system, save one and share one through the system share sheet. A third-party app can keep a copy. A public revocation can disclose a stable identifier. After confirmation, [Rust](../../crates/pact-trial/src/revocation.rs) finds the matching local device card and checks the signatures before blocking that device. The selected contact does not limit this lookup.

Check the actual length on read. The extension, MIME type and size from a file provider cannot establish validity. Rust checks canonical framing and the object type. Pact finds the paired device of a capsule by its routing reference, and the user starts the check ([ADR-051](0051-delivery-hints.md)). Files, text and Bluetooth LE use the same exchange and journal for verification and replay checks. The main apps use [animated QR](0038-candidate-decisions-and-trial-path.md#candidate-decisions) for pairing, and also for [requests and replies](0047-trust-and-offline-recovery.md#paper-and-screen-transfers). A Bluetooth invitation starts a transfer and carries no request or reply. Only an explicit review decision can sign a response. For a public revocation, request confirmation and check both management signatures against a local pin before a change.

Open `.pactdevice` (`application/vnd.pact.device`, up to 64 KiB) only for [device links](0041-verified-device-links.md) and [device changes](0045-device-continuity.md). Keep the smaller proof and event limits in ADR-041. Open `.pactarchive` (`application/vnd.pact.archive`, up to 16 MiB) only for [recovery](0043-trial-data-recovery.md).

## One foreground radio transfer

1. Keep both apps open. For an iOS and Android pair, show the invitation on Android and scan it on iOS. Either platform can use either role for a same-platform pair. The peripheral shows `pact-ble1:s:` to send or `pact-ble1:r:` to receive, followed by 64 lower-case hexadecimal digits from a fresh random 32-byte key. The central checks the direction.
2. Both sides take the first 16 bytes of SHA-256 over ASCII `Pact/Trial/BLE/Service/1` followed by the raw key. Set the UUID version to 8 and the variant bits to binary 10. Use this UUID for discovery and service selection. The read and write characteristic is `a90f7a0d-d650-448b-a830-01a9cda33c71`. The public service identifier does not authenticate the peer.
3. Rust encrypts one complete file with XChaCha20-Poly1305 under the invitation key. The associated data is ASCII `Pact/Trial/BLE/1`. Transfer the random 24-byte nonce, ciphertext and 16-byte tag in order.
4. A data frame starts with the current offset and total length as two unsigned 32-bit big-endian integers. Send 1 to 180 payload bytes per frame within the negotiated value size. The total must stay in the range 41 to 65,576. Reject a gap, duplicate, excess byte or change in total.
5. The central either writes a frame with a response, or writes the four-byte offset with a response and then reads one frame. It writes four bytes of `ff` to end the transfer. The receiver checks the entire sealed object before it can give the file to the review flow. A completed transfer does not certify delivery to a particular person or a decision.

Cancel on background, timeout or failure. Discard partial state. For another attempt use a new invitation. A person who scans or records the invitation can use its key. A nearby observer can see radio activity and approximate file sizes.

## Device acceptance

Test requests, replies and public revocations in both directions on iOS and Android hardware. Repeat with two nearby invitations, a wrong direction, denied permissions, the minimum MTU, disconnect, screen lock, timeout, damage to the last frame and redelivery through a second carrier. Check that neither app advertises in the background. This candidate does not change the in-person pairing method or the release gates.
