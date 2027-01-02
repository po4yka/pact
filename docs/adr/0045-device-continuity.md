<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-045: Deferred requests and device changes

- Status: Candidate for the debug and trial builds of [ADR-039](0039-persistent-requests.md). Use test data. Keep the release gates in [ADR-040](0040-release-payment-preview.md).
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Deferred checks and claims

Keep five minutes as the default. A user can select a signed 24-hour deadline for a saved contact check or payment claim. Show the delay and the dependence on the device clock. A family action or device proposal stays interactive. A delayed response cannot extend its request.

Store the last reading and the remaining time with the pending operation. On the same boot use the smaller of the remaining monotonic budget and the time to the UTC deadline. After reboot use the earlier budget as a cap on the UTC time left. Reject a backward UTC reading and close at the deadline. A reboot removes the independent measure of elapsed time across boots. A pending request does not keep the vault unlocked.

A read of the journal moves a stored clock reading only in steps of one minute, so that most reads do not write. This applies to pending operations, introductions, remote invitations, the wait of [ADR-053](0053-new-request-types.md) and the overlap of receive keys. Check each deadline against the current clock at each use. A UTC clock that goes back by less than one minute after the stored reading is not seen. On the same boot, the monotonic clock still limits a pending operation, so this gives no extra time. After a reboot, a clock that goes back can add less than one minute. A remote invitation has only the UTC limit, so the same rollback can add less than one minute on any boot. Such a rollback can repeat: for a pending operation after each reboot, and for a remote invitation at any time. Thus the total has no fixed limit for a person who controls the clock of the device.

## Introduce one linked phone

First pair the primary phone (D1) with the contact (C) in person. Pair and [link](0041-verified-device-links.md) D1 and the second phone (D2) in person. Select one contact and one link. Check the displayed devices at each step. Use encrypted `.pactdevice` files.

1. D1 asks C for permission. C returns consent to D1 before D1 can disclose C's card to D2.
2. D1 sends the card to D2. D2 returns an offer. D1 relays it to C.
3. C and D2 exchange the last three files directly. Check the selected cards and confirm possession of the receive keys before use.

The participants disclose names, device identifiers, public keys and an association between the phones. The primary phone participates in the introduction. The two endpoints have no in-person comparison with each other. Show this distinction before the user signs a response and when the user checks a result. An introduced contact cannot serve as the in-person contact in a new introduction. Neither endpoint inherits the other phone's permissions. An introduction has a five-minute window. Resume one exchange from the journal or cancel it. The trial format has no Stage B interoperability guarantee.

If the last file is lost, send it again within the same window. If the exchange expires, start again on D1. Require fresh consent and new challenges. D2 keeps its own inactive routing references for up to 64 unfinished contacts in the encrypted journal. These references cannot authorize a request. They let D2 repeat its offer for the same contact card. C checks the original link and both routes before it reuses an active introduced relationship. Keep its history, replay records, pending request and any first unanswered rotation offer. Reject a changed or blocked relationship. A completed exchange on D2 removes the reservation.

## Exchange evidence in a trust circle

Each installation has one optional local circle. Include only contacts who know each other. A report identifies a third phone to another member. Both sides check the local membership of the peer and the subject. Removing a member cannot recall a file.

The signed, encrypted report binds the relationship, participants, subject and sender's time. State 1 names the original bundle and asks for a missing event. State 2 carries the exact signed self-revocation and its revocation hash. The recipient checks the forwarder's signature and the subject's original signatures against the saved card. Require a separate decision to apply the event. A local block has no portable authority.

Exchange files manually. A report without an event cannot clear a block, prove freshness or establish that every member received an event. This trial supports the original pin and its terminal self-revocation. The circle has no general event log or background synchronization. [Linked device updates](0052-trust-and-offline-recovery.md) have their own history.

## Change a receive key

Select one paired relationship. Send the signed offer, return the challenge and deliver the proof. Resume by sending the saved packet again. If the challenge is suspended, import the same offer again. Do not start a new request over an unconfirmed route. The original device card remains the anchor for links and revocation.

When phone B accepts an offer from phone A, B cancels open operations for A and stops exports from the old outbox. This cannot recall a packet that B already sent. After A activates its new key, A can still receive a [delayed request or reply](../../crates/pact-trial/src/tests/persistence/rotation.rs) on the previous route. A can see the request for the first time. A reply must match a pending request on A.

Keep the original deadline. End the overlap at 24 hours from activation, on reboot, on a backward step of the elapsed clock or at the next local activation for this relationship. This procedure rotates one relationship at a time. [ADR-052](0052-trust-and-offline-recovery.md) adds a device-wide alternative. Review those requirements against the [recipient key lifecycle](../RECIPIENT-KEY-LIFECYCLE.md) before release.

## Replace a lost phone

Keep the [encrypted archive](0043-trial-data-recovery.md), its key and the signed self-revocation in separate safe locations. Restore under a fresh identity. Compare the old and new identifiers. Check the separate revocation against the exporting phone's public card before sharing the original file with its contacts. Each contact must verify and apply it. Without that file, ask contacts to block the old phone locally.

Pair again in person. The list omits blocked and already paired contacts. An empty list gives no assurance that anyone blocked the lost phone. Older archives without the public card, and archives with a [random device ID](0043-trial-data-recovery.md#upgrade-from-a-random-device-id), still restore historical data but have no replacement plan.

## Storage and acceptance

The [journal writer](../../crates/pact-trial/src/journal/codec.rs) selects version 3 when it stores introduction state, circle membership or a pin with rotation state. The eleven fields include the nine fields of [version 2](0041-verified-device-links.md#verification-and-storage), introduction state and circle membership. A deferred window adds two fields inside a live operation. The outer version alone cannot establish compatibility. Older builds can reject the extended journal and archives. Do not downgrade an installation with trial data. The numbers in this file are layout versions: a current journal stores each number plus 32 ([upgrade](0043-trial-data-recovery.md#upgrade-from-production-labels)).

On physical iOS and Android devices, repeat the five workflows in both directions. Check restart, reboot, delayed delivery, wrong file, lock during approval and interrupted storage. Verify a rejected introduction, removal from a circle, duplicate evidence, a late reply across a key change and a revocation for a different restored phone. Confirm that a fresh installation cannot use the lost phone's permissions.
