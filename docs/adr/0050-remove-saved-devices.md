<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-050: Remove a saved device from the trial journal

- Status: Accepted for the trial. The owner confirmed the rules on 23 December 2026.
- Date: 2026-12-23
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

A local block was permanent. The journal rejected a new pairing with the same keys, and the user could not delete a contact. Blocked devices also used the limit of 64 records. The Android confirmation did not tell the user that the block was permanent.

## Decision

The core gets one operation that removes a device record. It deletes the routes, requests, history, replay entries, private alias, circle membership and origin of the relationship in one commit.

- Removal gives no trust back. There is no direct unblock action. Only a new pairing can add the device again.
- Both phones must remove the old record before they pair again, because each journal accepts a device only one time.
- A new pairing makes a new relationship identifier and new routes. An old packet cannot open under it, so the old replay entries are not necessary.
- The core refuses to remove a device with a signed revocation. The record is the evidence that keeps the device out.
- The core refuses to remove a device that a device link names. The journal needs that record to check the link and its trust history.
- The core refuses to remove a block that comes from a journal with [production labels](0043-trial-data-recovery.md#upgrade-from-production-labels). The upgrade drops the evidence, so the block can be a signed revocation. The core finds such a record without a marker: its relationship does not match the new local card.
- Removal does not change the restored data of an archive or an upgrade. The user deletes that data separately.
- The journal format does not change.

## Consequences

After removal, this phone does not know that the user blocked the device before. The confirmation names the device and lists what Pact deletes. Exported archives keep their copies. A user cannot delete the name of a revoked, retired or linked device yet.

The two phones can have different links. One phone can then remove a contact that the other phone must keep, and the two phones cannot pair again. The core cannot find this state on the phone that removes the contact, so the confirmation warns about it.

After removal, the core rejects a signed revocation of that device as unknown. If the user pairs with the device again, the contact must send the revocation again.
