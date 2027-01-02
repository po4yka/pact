<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-048: Local journal for the release vault

- Status: Implemented storage candidate through P7. The [release conditions](../RELEASE-READINESS.md) stay open. This change does not admit any protocol profile.
- Date: 2026-12-20
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Boundary

The [vault controller](../../crates/pact-vault/src/controller/journal.rs) owns the transaction. It takes a typed contact pin, trust change, request or outcome from Rust. The exchange layer must verify the wire evidence, signed time profile, user consent and profile admission. For a pairing, a trust event and a self-revocation, the [trust store](#trust-records) does this check and gives the entries to the vault. The vault checks the local time budget for new requests. The release clients have no call to submit these entries. Never use this store as proof that a signature was verified.

On iOS and Android the caller can prepare or clean the local journal in an unlocked session. [UniFFI](../../crates/pact-ffi/src/journal.rs) returns the restrictions in commit order, operation phases, suggested next actions, packet removal flags and capacity in the vault status. An absent journal means schema 2. An empty list means schema 3 with no contacts. A label is for display only. The view contains no packet, key, grant or resume token. There is no automatic upgrade on unlock or user interface to start production exchange.

## Atomic upgrade

1. Authenticate [schema 2](../VAULT-AND-ARCHIVE.md#local-schema-version-2), the recipient index and the rollback anchor. Refuse a nonempty Stage B root. Do not read a trial file.
2. On explicit preparation or the first entry, acquire the immediate transaction and compare the complete bootstrap again. Preserve the five existing records. Write the journal pages, manifest version 3 and SQLite user version 3 in that transaction. Increment the snapshot counter once. Reopen the snapshot before commit.
3. After commit, read the database again. Verify the expected bootstrap and update the anchor before returning any result. After an uncertain outcome, reopen the vault and inspect the durable state. Use only the original packet for a permitted retry.
4. A second preparation does not repeat the migration. It can save time progress, expiry or cleanup. An older app cannot read the upgraded database. Do not downgrade the schema number, reset the vault or delete a key after a failed open.

## State and recovery

The [journal codec](../../crates/pact-vault/src/journal/codec.rs) stores a version and an ordered event list in canonical CBOR. Decoding replays each transition. A relationship pins one device and bundle. A trust change must name the previous head and a new head. It can name the same head only if the access becomes stricter, because a self-revocation and a conflict do not change the trust state. A new head ends pending operations and blocks delivery under the old head. Revocation is final.

Each contact has at most one pending operation. The request ID is unique across the vault. While the exact bytes and time policy are available, a duplicate returns the current state without another event. After cleanup the retained ID still prevents replay. Reuse with different bytes, a second decision or an answer at the deadline fails.

[Operation guidance](../../crates/pact-ffi/src/lifecycle.rs) is available to both clients. A draft, prepared terms or an interrupted authorization need a new review. An uncertain write requires the user to reopen the vault. A suspension requires a trust check. Transient stages carry no durable grant. A pending incoming request needs review. An outgoing request without a decision waits for a reply. A decision with a saved, routable reply can suggest a delivery retry. This suggestion cannot authorize a transfer. The caller must check again under a fresh lease.

## Trust records

The [trust store](../../crates/pact-protocol/src/trust.rs) is the only code that writes trust records. It implements the [trust registry](../../protocol/schemas/trust.md) for the release. Added on 1 January 2027.

- **Input.** `trust::receive` takes the bytes of an open event envelope, the clear content `[1, trust-event-envelope]` of a capsule, or the open form of a self-revocation. It rejects a self-revocation in the content of a capsule. `trust::store_own` and `trust::store_contact` store the identity that starts each record. The caller of `store_contact` must complete the pairing first.
- **Transaction.** `Vault::update_trust` reads the journal, calls the trust store and commits its entries under one lease: all or none. A refused input adds no entry and does not lock the vault, because a remote party can send it.
- **Record.** The journal keeps the accepted bytes, not a result. After each start, the [trust book](../../crates/pact-trust/src/book.rs) is made again from these bytes, and each signature is verified again. A record that does not make the same change again is a storage failure.
- **Effect on contacts.** The same transaction writes a trust change for each contact whose trust head or access is different. A revoked device gets the access "revoked". A conflict gives the access "suspended" to each device of the person, and no event of version 1 ends it. The own identity has the same effect on all contacts: if another own device revokes this phone, each relationship ends. Thus the existing checks of the journal refuse a new request, an answer and a repeat delivery.
- **No record.** A duplicate, an event that the device cannot verify, and each envelope after a conflict change nothing and use no space. The device does not verify an envelope after a conflict.
- **Mark.** The mark of a self-revocation is on the bundle of the device. If the policy of one person with this device permits the event, the mark has an effect for each stored person with this device. The store then refuses a pairing or an admission of this device for another person.
- **Full journal.** An event can be valid while its record has no space. The store then does not keep the event, and the result tells the user. If the event takes trust away, the same transaction suspends or ends each relationship that it concerns, and a short record marks the person. A person with this mark is suspended permanently, also for a device that pairs later. The journal has a reserve for these changes and for the mark. Only the mark of a person without an active relationship has no reserve.
- **Event without a loss of trust.** If the journal is full and the event takes no trust away, for example an admission, nothing changes, as if the event did not arrive. Each later event of this person, also a revocation, is then stale until the store has the missing event. A self-revocation of a stored device is not stale, because it has no preceding state. The user must make space and give the events again in their order. A cleanup makes space for bytes, but it does not decrease the number of entries.
- **Own identity.** An event of the own identity takes trust away if it revokes this phone, takes a permission from it or causes a conflict. Then the rule applies to all contacts. An event about another own device is an event without a loss of trust.
- **Share of a contact.** The envelopes of the events of one contact use at most 300,000 bytes, and the events use at most 128 entries of the journal. The bytes do not include the cores of admitted devices and the trust changes. An event uses one entry, and one more for each paired device of the contact. An event above this share suspends the contact permanently, also if it takes no trust away. The store can never keep this event, so it could not accept a later revocation. A self-revocation has no share, because its number is limited by the number of devices.
- **Waiting list.** A self-revocation of an unknown device waits, also after a restart, and applies in the transaction that stores the device. The list has at most 16 entries. `trust::delete_waiting` deletes the entry that the user selects. The deletion is a further record, so it frees a place in the list and no space in the journal.
- **Responder set.** `trust::responder` computes the [responder set hash](../../protocol/schemas/trust.md#responder-set) from the own stored bundle. The request check compares it with the value in the request. `trust::responder` gives no value if the own identity does not trust this phone or does not permit the intent.

A trust record is one of these arrays in canonical CBOR. The journal limits it to 131,072 bytes.

| Record | Content |
| --- | --- |
| `[1, own, member, policy, state, cores]` | A paired contact, or the own identity. `own` is the ID of this device or null |
| `[2, envelope, core]` | An accepted trust event, or the event that caused a conflict. `core` is the bundle core of an admitted device or null |
| `[3, self-revocation]` | An accepted or waiting self-revocation |
| `[4, self-revocation]` | The user deleted this waiting entry |
| `[5, member]` | The store does not have an event of this person that took trust away or was above the share |

These parts do not exist yet:

- No release code opens a capsule, and no release application calls the trust store. `Vault::receive` gives the clear content only through a function of its caller.
- The store has no "Replace the contact" and no change of the own identity to the identity of another device. Thus no function ends the conflict of a stored person.
- No code applies the reactions of [ARCHITECTURE.md §11.4](../ARCHITECTURE.md#114-limit-of-offline-revocation) to the trust head of a message.
- A contact device is active if it has one of the two permissions. The store does not check the approval permission of a contact device for the intent of an answer. The caller must do this.
- Some contacts together can still fill the journal with valid events. The device then accepts no new contact and no new request. It continues to end trust as described in "Full journal".
- The journal stores no biometric key. Thus the check of an admission cannot compare the new device with the biometric keys of other persons.

## Clock continuity

After authorization, Rust reads the Unix second on journal preparation, unlock, cleanup, recovery, entry submission and repeat delivery. Unlock and preparation of schema 2 need no journal clock. Rust uses the platform UTC reading to check for clock rollback. A later time from the caller can only shorten the remaining time. A failed time callback stops the operation. If the callback fails after a commit during repeat delivery, Rust reports an unknown outcome. Rust saves expiry even when the requested action fails because its deadline has passed. During repeat delivery it checks again after a write and saves any further expiry before it returns a result.

For new requests, `Vault::record` uses the interactive rule. Only Rust can call `Vault::begin_timed` with an explicit [time policy](../../crates/pact-vault/src/journal/timing.rs). The caller must verify that the signed terms allow the policy. The local budget cannot exceed five minutes for an interactive request or 24 hours for a deferred request. The two limits do not admit a release profile.

The first observation requires a nonzero boot identifier. Each checkpoint stores the request ID, policy, UTC second, boot identifier, monotonic milliseconds and remaining milliseconds. On the same boot subtract elapsed time from the saved budget. On a new boot close an interactive operation. For a deferred operation subtract elapsed UTC seconds from the previous budget. In both cases cap the result at the time to the UTC deadline. A backward UTC reading, a decrease in monotonic time on the same boot or missing boot evidence closes the window. Expiry closes a pending operation and blocks repeat delivery of a saved reply. It keeps the decision. An exact retry cannot reset the budget.

For repeat delivery, Rust reads the saved packet and outbound route index under the same vault lease. The capsule reference, profile, direction, relationship, device and bundle must match the current outbound route and contact. Rust also checks the deadline and trust head. It never signs a second answer. A committed decision stays in history after the delivery window closes.

## Local formats and limits

All four journal formats use manifest version 3. A reader must support the format before it can open the journal.

| Local CBOR array | Use |
| --- | --- |
| `[1, events]` | Original journal without a closed reply deadline. |
| `[2, cutoff, events]` | A reply to an incoming request has reached its deadline. |
| `[3, cutoff, events]` | Cleanup removed one or more packet bodies. |
| `[4, cutoff, events, clocks]` | One or more requests have time checkpoints. This format also supports cleanup. |

Each event is an array, and its first element is the type: 1 contact, 2 trust change, 3 request, 4 outcome, 5 trust record. An application that does not know type 5 cannot open a journal with a trust record.

The cutoff is an eight-byte, big-endian Unix second. It records the latest observed deadline of a saved incoming request with a reply. In formats 3 and 4 zero means no cutoff. Reject a nonzero cutoff without a matching reply or with an open request due at or before the cutoff. A clock rollback cannot reopen delivery through that cutoff. Existing requests without a checkpoint retain their UTC deadline. Reading them cannot establish boot continuity. The exchange layer must reject any use that requires missing evidence. The vault never infers a signed time profile from a stored deadline.

A journal has at most 512 events and 1,200,000 encoded bytes. The local storage limit per request or reply is 16,384 bytes. The writer reserves one reply per open operation, three entries per active contact, one revocation per suspended contact, and space for the cutoff. The three entries are a suspension, its mark in the trust record and a revocation. Thus a journal has space for at most about 100 active contacts. No release application stored a contact before this reserve changed. The capacity report shows used and reserved events and bytes. The warning starts when either total reaches 90 percent of its limit. A write that would exceed a limit fails.

[Retention](../../crates/pact-vault/src/journal/retention.rs) removes closed packet bodies at the first journal update or unlock at least 90 days after the request deadline. There is no background timer. Explicit cleanup removes eligible bodies earlier. It preserves pending requests and replies whose delivery window remains open. The transaction removes unused pages and keeps contact pins, trust changes, request IDs, deadlines and outcomes. Cleanup can release encoded bytes. It never frees event slots or permits reuse of an ID. The estimate counts removable packet bytes only. It cannot predict the physical file size or prove erasure of old storage blocks. Production capacity and retention still need review before Stage C.

## Verification

- [Database tests](../../crates/pact-vault/src/controller/tests/journal.rs) cover migration, key rotation, replay, stale trust, schema mismatch and process exit on either side of commit. [Storage failures](../../crates/pact-vault/src/controller/tests/faults.rs) cover a full SQLite database, a blocked WAL and an interrupted write.
- [Trust store tests](../../crates/pact-protocol/src/trust/tests.rs) use the signed vectors and a real encrypted database. They cover each carrier form, a duplicate, a conflict, an unknown or old state, the waiting list, the own identity, the responder set hash, a full journal, a restart between the steps, and a failure at each platform call of a revocation.
- [Clock tests](../../crates/pact-vault/src/controller/tests/journal/timing.rs) cover process restart, reboot, a missing clock, rollback and an exact retry. [Cleanup tests](../../crates/pact-vault/src/controller/tests/journal/cleanup.rs) check replay protection, live replies, the retention deadline and page removal.
- [Trial compatibility](../../crates/pact-trial/src/tests/persistence/compatibility.rs) concerns only the trial journal and archive. It does not import old authority into the release vault.
- [Shared display cases](../../crates/pact-test-vectors/src/lib.rs) exercise payment terms and deadlines. They do not freeze protocol vectors.
- The [packaging checks](../../tools/packaging/README.md) inspect the final unsigned products and the Rust feature graph. A marker scan can detect known inclusions. It cannot certify the absence of all test code.
