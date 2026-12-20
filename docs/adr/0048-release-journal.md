<!-- SPDX-License-Identifier: MPL-2.0 -->

# 48. Local journal for the release vault

Status: implemented storage candidate for P5-A. The [release conditions](../RELEASE-READINESS.md) stay open. This change does not admit any protocol profile.

## Boundary

The [vault controller](../../crates/pact-vault/src/controller/journal.rs) owns the transaction. It takes a typed contact pin, trust change, request or outcome from Rust. Validation of the wire evidence, user consent, clock continuity and profile admission remain the responsibility of the exchange layer. The release clients have no call to submit these entries. Never use this store as proof that a signature was verified.

On iOS and Android the caller can explicitly prepare the local journal in an unlocked session. The clients receive a view of the committed restrictions and operation phases with the vault status. An absent journal means schema 2. An empty list means schema 3 with no contacts. A label is for display only. The view contains no packet, key, grant or resume token. There is no automatic upgrade on unlock or user interface to start production exchange.

## Atomic upgrade

1. Authenticate [schema 2](../VAULT-AND-ARCHIVE.md#local-schema-version-2), the recipient index and the rollback anchor. Refuse a nonempty Stage B root. Do not read a trial file.
2. On explicit preparation or the first entry, acquire the immediate transaction and compare the complete bootstrap again. Preserve the five existing records. Write the journal pages, manifest version 3 and SQLite user version 3 in that transaction. Increment the snapshot counter once. Reopen the snapshot before commit.
3. After commit, read the database again. Verify the expected bootstrap and update the anchor before returning any result. After an uncertain outcome, reopen the vault and inspect the durable state. Repeat delivery with the original entry.
4. A second preparation does not rewrite the journal. An older app cannot read the upgraded database. Do not downgrade the schema number, reset the vault or delete a key after a failed open.

## State and limits

The [journal codec](../../crates/pact-vault/src/journal/codec.rs) stores a version and an ordered event list in canonical CBOR. Decoding replays each transition. A relationship pins one device and bundle. A trust change must name the previous head and a new head. A new head ends pending operations and blocks delivery under the old head. Revocation is final.

Each contact has at most one pending operation. The request ID is unique across the vault. An exact duplicate returns the current state without another event. Reuse with different bytes, a second decision or an answer at the deadline fails.

After authorization, Rust reads the current Unix second from the platform clock on unlock, recovery, entry submission and repeat delivery. A time from the caller sets a lower bound. A failed time reading stops the operation. Rust saves expiry even when the requested action fails because its deadline has passed. If confirmation crosses another deadline during repeat delivery, Rust saves that expiry before it returns a result. Each additional write closes at least one more request or reply. A live incoming request needs a new review. The exchange layer must still verify clock continuity.

For repeat delivery, Rust reads the saved packet and outbound route index under the same vault lease. The capsule reference, profile, direction, relationship, device and bundle must match the current outbound route and contact. Rust also checks the deadline and trust head. It never signs a second answer. A committed decision stays in history after the delivery window closes.

The journal keeps the original format `[1, events]` until a saved reply reaches its deadline. It then uses `[2, cutoff, events]`. The cutoff is an eight-byte, big-endian Unix second. It records the latest observed deadline of a saved incoming request with a reply. Reserve nine encoded bytes for this field. Reject a cutoff without a matching reply or with an open request due at or before the cutoff. A clock rollback cannot reopen delivery through that cutoff. Both formats use manifest version 3.

A journal has at most 512 events and 1,200,000 encoded bytes. The storage limit per request or reply is 16,384 bytes. These are local bounds, not wire limits. The writer reserves one reply per open operation and one revocation per non-revoked contact. On exhaustion it rejects the write. It does not evict old IDs or reuse a slot. History pruning, the retention policy and the final capacity for production traffic need review before Stage C.

## Verification

- [Database tests](../../crates/pact-vault/src/controller/tests/journal.rs) cover migration, key rotation, replay, stale trust, schema mismatch and process exit on either side of commit. [Storage failures](../../crates/pact-vault/src/controller/tests/faults.rs) cover a full SQLite database, a blocked WAL and an interrupted write.
- [Trial compatibility](../../crates/pact-trial/src/tests/persistence/compatibility.rs) concerns only the trial journal and archive. It does not import old authority into the release vault.
- [Shared display cases](../../crates/pact-test-vectors/src/lib.rs) exercise payment terms and deadlines. They do not freeze protocol vectors.
- The [packaging checks](../../tools/packaging/README.md) inspect the final unsigned products and the Rust feature graph. A marker scan can detect known inclusions. It cannot certify the absence of all test code.
