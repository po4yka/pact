<!-- SPDX-License-Identifier: MPL-2.0 -->

# Vault records and archive encryption

**Candidate for Stage A, 1 December 2026.** This document specifies bytes for compatibility work. The owner selected SQLite with WAL and full synchronous writes, per-open user presence for the vault key, and recovery with a new identity. The local vault uses the approved RustCrypto provider and the registry below. The archive item schemas and device acceptance remain release conditions. [Decision register](ARCHITECTURE.md#19-decisions-to-finalize-before-production)

`C(x)` is Pact deterministic CBOR. In the notation below, maps have unsigned integer keys, quoted strings are CBOR text, byte strings are CBOR byte strings, and integers are unsigned and at most 64 bits. Each map has exactly the listed fields. A reader MUST reject trailing bytes, duplicate keys and other noncanonical encodings. The cryptographic operations use existing implementations of [HKDF](https://www.rfc-editor.org/rfc/rfc5869.html) and [XChaCha20-Poly1305-IETF combined mode](https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction). Combined mode appends the full 16-byte tag. [Pact encoding rules](CRYPTOGRAPHY.md#51-deterministic-serialization)

## Which format applies

| Data | Current use |
| --- | --- |
| [Local schema 2](#local-schema-version-2) | The initial vault in both main apps. Unlocking alone leaves the format unchanged. |
| [Local schema 3](#local-schema-version-3) | The user prepares the local journal explicitly. See the [upgrade and cleanup steps](USER-GUIDE.md#local-journal-and-diagnostics). |
| [Trial journal](adr/0039-persistent-requests.md) | Separate candidate state for contacts and requests. Its version is independent of the SQLite schema. |
| [Trial archive](adr/0043-trial-data-recovery.md) | A separate exchange format for recovery under a new identity. It cannot grant authority in the release build. |

The [archive envelope](#archive-envelope) below is a design for compatibility work. For the current trial workflow, use the [recovery guide](USER-GUIDE.md#replace-a-lost-phone).

## Vault records

At setup, generate a random 32-byte vault ID. Each key generation has a fresh random 32-byte DEK and a fresh random 32-byte salt. Generation numbers and record versions start at 1 and MUST NOT wrap. A record has a random 32-byte ID and an immutable registered type. A record ID is unique within a vault. Open the DEK only after user presence. Discard live keys on vault lock. Do not store record type, private lookup fields, or plaintext in filenames, database indexes or diagnostics. [Vault lifecycle](ARCHITECTURE.md#10-local-storage)

```text
prk        = HKDF-Extract-SHA512(generation_salt, DEK)
record_key = HKDF-Expand-SHA512(prk,
                 C(["Pact/VaultRecord/1", vault_id, record_type, record_id]), 32)
header     = {0: 1, 1: vault_id, 2: record_id, 3: record_type,
              4: record_version, 5: key_generation, 6: nonce}
sealed     = XChaCha20-Poly1305.Seal(record_key, nonce, C(record_value), C(header))
```

`nonce` is a fresh 24-byte value from the system CSPRNG for each write, including a retry that encrypts again. An RNG failure aborts the transaction. The SQLite row contains the opaque record ID and `sealed`. The encrypted manifest supplies the header. An authenticated lookup MUST match the expected ID, type, vault, version and generation before the caller receives the plaintext. Both lookup under the wrong identity and modification of an authenticated field MUST fail.

The manifest has its own 32-byte key, derived with `HKDF-Expand-SHA512(prk, C(["Pact/VaultManifest/1", vault_id, key_generation]), 32)`. Its AEAD header is `{0: 1, 1: vault_id, 2: key_generation, 3: manifest_version, 4: nonce}`. Increment the manifest version on each commit and use a fresh 24-byte nonce. Authenticate the encoded header as AAD. The manifest plaintext contains the complete header and SHA-512 digest of `sealed` for every stored record, including noncritical history. Each row must have exactly one entry. Deleting a row removes its entry in the same transaction. It identifies the roots for policy, trust history and replay state. Before use, require the mandatory roots, exact membership and matching digests. The manifest excludes itself. The local schema and rotation transaction follow below.

Write record changes and the new manifest together in one durable transaction. Check these three cases separately:

| Input at open | Required observation |
| --- | --- |
| Two rows exchanged | Digest or authenticated lookup fails. No record is released under the wrong ID. |
| An older row with the current manifest | Version or digest mismatch. The affected critical state is unavailable. No approval or outbox release uses that state. |
| An older manifest with its complete matching database | Local authentication can succeed. The [rollback anchor](#rollback-anchor) rejects the snapshot when it is older than the newest released commit. A newer independently known trust head or policy restriction still applies. Conflicting evidence suspends affected operations until resolved. The anchor cannot detect a rollback of the database together with the platform key store. An operation that requires fresh trust data waits for that evidence. |

### Local schema version 2

The platform gives the Rust core the path of the private vault directory. The core MUST reject a path that is not absolute or that has a `..` component. This check is lexical. It does not read the file system and does not resolve symbolic links. The platform code that selects the directory stays responsible for its location.

The local codec uses minicbor 2.3.1. Accept only definite lengths, shortest integers and lengths, exact keys, fixed byte lengths and complete input. Reject an unknown SQLite schema before opening a key. This applies to the live database and to a staged setup database. The rejection is invalid evidence, and it deletes no slot. Set SQLite `user_version` to 2 on first setup. Schema 2 is for new installations only. Refuse schema 1 without migration, reset or key deletion. For schema 2 the manifest must also authenticate version 2. See the [local journal upgrade](#local-schema-version-3) for the only supported successor. The Pact-Vault-1 AEAD headers keep version 1.

Treat the database file as untrusted input to the SQLite parser. Before the first statement that reads the schema, each connection enables `SQLITE_DBCONFIG_DEFENSIVE`, sets `SQLITE_LIMIT_LENGTH` to 8192 bytes, and sets `trusted_schema=OFF`, `cell_size_check=ON`, `mmap_size=0` and `secure_delete=ON`. Setup enables WAL on the empty staged file before its first write. Thus each database with pages is already in WAL mode. Open a database with pages only if it is in WAL mode, and never change its journal mode. A failure of a setting rejects the open.

SQLite has two strict tables. `records(id, sealed)` has no rowid. Each row holds a random 32-byte ID and the record ciphertext with its tag. Keep the record nonce, type, version, root assignments and digest inside the encrypted manifest. Never write clear copies to SQLite, including temporary tables and indexes.

The single `bootstrap` row has exactly these columns.

| Column | Stored value | Use |
| --- | --- | --- |
| `singleton` | Integer 1 | Sole row key |
| `id` | 32-byte vault ID | Manifest key derivation and AAD |
| `salt` | 32-byte generation salt | HKDF-Extract input |
| `generation` | 8-byte unsigned big-endian counter | DEK slot selection, manifest key derivation and AAD |
| `version` | 8-byte unsigned big-endian counter | Manifest version in AAD |
| `nonce` | 24-byte manifest nonce | Manifest AEAD and AAD |
| `sealed` | Encrypted manifest with its 16-byte tag | Authenticated record headers, digests and roots |

All bootstrap fields except `sealed` are public. The validated schema supplies the constant 1 in manifest header field 0. Reconstruct the canonical manifest AAD from this constant, `id`, `generation`, `version` and `nonce`. The salt affects the derived key. Treat the bootstrap as untrusted until authentication succeeds. A failed open MUST NOT authorize any record release or slot deletion.

An observer of the database or its WAL can see row counts, opaque IDs, ciphertext lengths and the public bootstrap. Versions and successive snapshots can reveal updates. Lengths can suggest record types. The WAL can retain earlier ciphertext and bootstrap values. `secure_delete` overwrites deleted content in the database file with zeros, but it does not clear frames in the WAL.

The manifest is `{0: 2, 1: [policy_id, trust_id, replay_id], 2: entries}`. Each entry is `[header, SHA512(sealed)]`. Sort entries by record ID as unsigned bytes. Require unique roots and an exact match with the records of the corresponding type. Types 1, 2 and 3 are the policy, trust and replay roots. The initial policy grants no approvals. The initial trust history and replay set are empty. Their initial value is an empty CBOR array. Type 4 holds the local vault name as CBOR text of at most 128 UTF-8 bytes. Type 5 holds the recipient index. Schema 2 accepts these five types once each. Unknown values and additional records require a schema update. Generation and manifest version are positive 64-bit unsigned integers. Read and authenticate a snapshot in one transaction before exposing its name or changing a slot.

Only the isolated [Stage B quorum trial](../tools/compatibility/approval-exchange/QUORUM.md) can store a nonempty type 2 root. Its canonical value is [local_recipient_generation, canonical_state, vote, event, conflict]. Each of the last three fields is an empty array or an array with one 64-byte event hash. Apply the permission change and the event hash in the same anchored transaction. A second distinct verified event for that predecessor records a conflict. An identical event does not write. New trial pins require a later generation. This extension does not change the release schema. Release builds reject a nonempty root.

The isolated [Stage B admission trial](../tools/compatibility/approval-exchange/ADMISSION.md) uses the encrypted type 3 replay root in its dedicated vault. An empty root is `[]`. The admission record is `[1, recipient_generation, boot_id, start_millis, latest_millis, local_card_hash, route_index_hash, body]`. The body is a bounded canonical CBOR state with role, step, public cards, bindings, proof and consent, transcript, challenge commitment, selected outgoing packet and exact-input replay entries. Its maximum length is 512 KiB. Only this record in the isolated build has the larger bound. A closed record has an empty body. Commit the state, ciphertext, route changes and manifest together before handoff. The archive excludes the entire replay root.

### Local schema version 3

The [release journal](adr/0048-release-journal.md) upgrades both the SQLite user version and the authenticated manifest format to 3 in one transaction. The tables, defensive settings, 4096-byte ciphertext bound for each ordinary record and version 1 AEAD headers stay the same. Require agreement between the SQLite version and the authenticated format. The manifest keeps the three root IDs and the five base records. All three base roots must be empty. No trial root can supply trust or replay state.

The manifest entries also cover one to fifteen encrypted index records of consecutive types starting at 306. Each index contains up to twenty entries with the same authenticated record header and digest format. All but the last index must be full. Read indexes in type order and require strictly increasing data record IDs across them. Require a match for every row and reject extra rows. The data record types start at 6 and end at most at 305. In consecutive type order they contain byte strings of 4000 bytes each, except that the last can be shorter. Concatenate the strings and validate the complete bounded journal before releasing any state. Rotation encrypts the entire snapshot again, including the index records.

### First setup and recovery

On explicit first setup, write a complete generation-1 snapshot to a separate database in the same protected directory. Then protect both initial secrets. Reopen each and authenticate the snapshot and seed. Create the staged database only after all four protected slots report absence. The two anchor slots are not protected slots in this rule. Apply the same absence check to an empty staged database with user version zero. An earlier setup can leave an anchor before it protects the DEK. An empty file permits no key deletion, even if a presence check fails. After the first commit of the setup database, protect the same rollback anchor in both anchor slots before storing the DEK. The second copy identifies an unpublished setup. A completed vault never keeps two copies of the same anchor.

Only a generation-1 staged snapshot whose full bootstrap matches both protected copies can authorize deletion of an A slot at setup. Check this condition before deleting a slot that reports a storage failure during its presence check, or before deleting a seed with no DEK. An interrupted Android write can leave a wrapping key without its file. Without both matching copies, refuse this cleanup and keep the slots for recovery. If DEK A is absent and no seed remains, discard the unpublished database. If the staged DEK exists, require it to authenticate the unpublished generation and require the anchor check below before resuming. If its seed has not yet been protected, commit a fresh seed binding to that staged database and protect both copies of its new anchor before storing the seed. A single valid anchor allows normal confirmation with intact slots. Confirmation removes the extra copy before publication. Before setup and again at publication, require the live database and its WAL, shared memory and rollback journal files to be absent. Keep any conflicting files for recovery. Checkpoint and close the verified database before renaming it to the live name and syncing the parent. Reopen the published database, authenticate its snapshot, and require its full bootstrap and protected anchor to match the values confirmed before the rename. A missing live database with any key and no staged setup database is a loss of state, and setup refuses it without a deletion. iOS can keep the Keychain items after the user deletes the application, so this state can also follow a new installation. Report it as a separate entry state only when each presence check succeeds. Then the user can confirm the deletion of all six slots and create a new vault. The reset checks the state again under the lease, and it refuses if any database file or sidecar exists, if a check fails, or if the device is locked. An interrupted reset keeps the state, so the user can repeat it. A B slot during setup is also a refusal. Opening never runs setup.

### Recipient index

Type 5 is `[current, previous, routes, padding]`. Each key is `[generation, SHA512(seed), SHA512(public_key)]`. Generation 1 and each odd generation use seed A. Each even generation uses seed B. Store the private seed only in its protected platform slot. The two digests authenticate the seed and its derived 1216-byte X-Wing public key.

The previous field is empty (`[]`) or `[key, boot, start, latest]`. Only the immediate predecessor can be present. Boot is 32 bytes. Times are elapsed milliseconds including sleep. An empty previous field closes the opposite slot and requires idempotent deletion on the next authenticated access. This also cleans up an interrupted successor write. A deletion error blocks reuse. Never interpret a missing or corrupt index as an empty previous field.

Each route is `[SHA512(public_key), side, direction, relationship, sender, sender_epoch, recipient, recipient_epoch, profile, reference, bundle, generation]`. Side 0 is inbound. Side 1 is outbound. Direction 0 is a request. Direction 1 is a response. Keep at most ten confirmed routes, including those of the previous key. Reject conflicting references and stale generations. A peer cutover removes all outbound bindings for the replaced generation. Commit this change before any further handoff.

The final field is a byte string of zeros. Its length makes the record exactly 4080 bytes before encryption and 4096 bytes after encryption. The sealed length does not reveal the route count or the presence of a previous key. Apply the [receive cutoff and deletion rules](RECIPIENT-KEY-LIFECYCLE.md#local-cutover-and-deletion).

### DEK rotation and restart

The two device-bound DEK slots are independent of the two recipient seed slots. Odd DEK generations use slot A. Even generations use slot B. Generation 1 uses the original platform account and wrapping alias for slot A. The clear bootstrap contains the manifest header and generation salt. It selects exactly one slot. Treat it as untrusted until the manifest, its required roots, and all row digests verify. Never select a key by trying both slots.

1. Serialize setup, rotation, recovery, and deletion for this vault. Verify the current snapshot and record its generation and manifest version. If the next generation would overflow, refuse before changing either slot. Clear an orphaned inactive slot only after verification. Keep exclusive ownership of the operation across platform prompts without holding a Rust mutex during a prompt.
2. Generate a fresh 32-byte DEK and salt. Protect the DEK in the inactive slot with user presence. Reopen that slot with its required ACL and verify that it opens the staged generation before making the new snapshot current. Recheck the vault session after each platform return. A failure or cancellation preserves the current DEK.
3. In one SQLite write transaction, recheck the expected generation, manifest version, and session. Authenticate every old record, encrypt it under the new generation with a fresh nonce, and replace the bootstrap and manifest together with those rows. Keep the old slot through durable commit.
4. Reopen and verify the committed snapshot before deleting the inactive slot. If commit was interrupted or its outcome is unknown, keep both keys until recovery establishes which generation is authoritative. A missing key, failed authentication, inconsistent snapshot, or unavailable prompt permits no deletion. A failed cleanup is retried under the same checks. Never retry a deletion based only on an old slot name after another rotation.

At restart the committed bootstrap and authenticated snapshot determine which DEK survives. Before commit the old snapshot is authoritative. After commit the successor snapshot is authoritative. Check the rollback anchor before deleting an inactive DEK slot. No rollback to a different generation or automatic creation of an empty vault follows an open failure.

### Rollback anchor

The rollback anchor records the newest committed snapshot outside the database. It is a value in one of two anchor slots of the platform secure storage. Each slot is device-bound and needs a set device passcode and an unlocked device. A slot needs no user presence, so a commit shows no additional prompt. The anchor is not secret. The slot protects its integrity and its freshness.

```text
digest = SHA-512(C(["Pact/VaultAnchor/1", vault_id, salt, key_generation,
                    manifest_version, nonce, sealed]))
anchor = u64_be(manifest_version) || digest
```

The fields are the bootstrap columns of the snapshot. `anchor` has exactly 72 bytes. An odd manifest version uses anchor slot A. An even manifest version uses anchor slot B. A platform must make an older value of a slot unreadable after the slot is written again or deleted. On iOS the Keychain is outside the application container. On Android each write of a slot creates a new Keystore key, and the delete destroys the key, so a restored older file fails authentication.

To write the anchor of manifest version `v`, delete slot(`v`), protect the new anchor in slot(`v`), then delete the other slot. A commit is released only after this sequence completes. Thus, after a crash or a cancelled operation, the released state is at most one commit older than the database. After a live commit, retry a failed replacement of slot(`v`) once while the previous anchor still exists. After protection succeeds, retry only the deletion of the previous anchor once. Its first deletion can report an error after it removed the value. Keep the new anchor intact. A locked device or a closed session fails again. An error after that commit, or a lock of the session after it, returns the typed error "outcome unknown" and not the category of the failed step, because the change can be in effect. The next open recovers or rejects it. Until the rename publishes the setup database, return the error of the failed step and resume on the next setup. After the rename, return `OutcomeUnknown` if the parent directory sync, the confirmation or the session check fails. Open the vault to check the result.

Check the anchor after the snapshot authenticates and before the vault releases its state or deletes a slot. Let `v` be the authenticated manifest version.

| Slot(`v`) | Other slot | Result |
| --- | --- | --- |
| Exactly `v` and the digest of the snapshot | Absent, or an anchor of a version not greater than `v` | Accept. Delete the other slot. |
| Exactly `v` and the digest of the snapshot | An anchor of a version greater than `v` | A newer commit wrote its anchor and stopped before it deleted this slot. Reject with invalid evidence. |
| Absent | An anchor of version `v - 1` | A crash, a cancellation or an error between the commit and the anchor write. Accept, then write the anchor of `v`. |
| Absent | Absent | Reject as a storage failure. A live vault without its anchor is a loss of state. |
| Any other value | Any other value | Reject with invalid evidence. |

A rejection releases no state and deletes no slot. A platform error at a slot rejects the open. Within the limits below, an older snapshot does not pass these checks: its slot holds a newer version, or its slot is absent and the other slot holds a version other than `v - 1`. A rollback of the single commit that a crash or a cancellation left unanchored is not detected, but that commit was never released. While the anchor of a version exists, a snapshot with that version and a different digest is rejected.

Fresh setup writes the anchor of its first snapshot before it protects the DEK. This also removes an anchor of an earlier vault. A resumed setup applies the same check as an open, so an older live database placed as the setup database is rejected. A rotation is a commit and writes the anchor before it deletes the old DEK slot. A vault without an anchor, for example one created before this rule, cannot open. An interrupted setup from before this rule cannot resume. The recovery of each is a new identity.

The anchor does not detect a rollback of the database together with the platform key store, for example a restore of a full device image. Code that runs as the application can delete the anchor. The vault then fails closed.

## Archive envelope

The [trial export and import](adr/0043-trial-data-recovery.md) use this envelope with key mode 1. Their item registry differs from the proposed vault import below. The trial supports classes 1 to 3 and a class 5 public device card for [replacement](adr/0045-device-continuity.md#replace-a-lost-phone). It rejects class 4. Keep the signed self-revocation separate from the archive.

The default export uses a fresh random 32-byte recovery key per archive. Give the key to the user separately from the archive. Never derive it from the vault DEK, device keys or a device PIN. A holder of the archive and its recovery key can read exported history, including after deletion on the device.

```text
header    = {0: 1, 1: key_mode, 2: 1, 3: nonce, 4: kdf_parameters}
plaintext = C(items)
sealed    = XChaCha20-Poly1305.Seal(archive_key, nonce, plaintext, C(header))
file      = C({0: header, 1: sealed})
```

Field 0 of the header is the version. Field 2 selects XChaCha20-Poly1305-IETF. Each export generates a fresh random 24-byte nonce. Refuse an unknown version, mode, AEAD or KDF before requesting a key. The file has one AEAD tag over the complete payload. Appending, truncating or reordering content cannot produce a second valid file under this format.

| Key mode | Exact KDF parameters | Archive key |
| --- | --- | --- |
| 1: recovery key (default) | Empty map `{}` | The 32-byte recovery key directly |
| 2: password (conditional) | `{0: 19, 1: salt, 2: 65536, 3: 3, 4: 4, 5: 32}` | Argon2id v1.3, fresh random 16-byte salt, 65,536 KiB, 3 passes, 4 lanes, 32 output bytes. No secret or associated-data input. |

For mode 2, encode the password as UTF-8 without trimming, case conversion or normalization. Reject empty input or more than 1,024 bytes. Require the exact tuple above before any KDF work. This permits neither an attacker-selected cost nor a weaker setting. Permit only one password derivation at a time. A strong user secret is required to resist offline guessing. Enable this optional mode only after peak memory, latency and cancellation have been measured on the supported phones. [RFC 9106, §4](https://www.rfc-editor.org/rfc/rfc9106.html#section-4)

## Complete import or no change

The following rules describe the proposed SQLite import. The current trial commits a fresh identity and historical records together to its separate [journal](adr/0039-persistent-requests.md#candidate-snapshot). The restored journal must fit its 4 MiB limit. Restored records grant no trust or signing rights.

For this candidate the file limit is 16 MiB, including its header and tag. `items` is an array of at most 4,096 typed maps. Each has shape `{0: class, 1: id, 2: value}`, where `id` has 32 bytes. The encoded item is at most 256 KiB. Reject duplicate `(class, id)` pairs. Measure the limits on the target devices before freeze. The exporter MUST report overflow before publishing a file. It MUST NOT truncate history silently.

1. Check the outer size and bounded canonical framing before allocating the payload or deriving a key. Enforce the depth and map limits from [the codec specification](CRYPTOGRAPHY.md#53-limits-of-the-first-version). Authenticate the entire ciphertext before interpreting its plaintext.
2. Validate every item against the closed schema for its class: 1 user settings, 2 contact description, 3 permitted history, 4 verifiable public trust event. A missing schema or unknown field rejects the import. Export from typed projections of those classes. A raw vault record is never an archive item. Exclude relationship routing identifiers, route-to-key bindings, route lookup indexes and cutover state from all archive classes. Reject these fields on import, including when placed inside a contact record. Reject private keys, pending operations, one-time material, self-revocations and the other excluded classes in [the archive rules](ARCHITECTURE.md#116-data-archive).
3. Restore into a new identity. Imported contacts need fresh pairing. Public trust events and completed records remain historical evidence. They grant no permissions. Apply the 90-day full-terms limit using the original time at export and again at import. When the age cannot be established, restore at most the minimal journal fields. Import cannot renew a retention period.
4. Write encrypted rows and the new authenticated manifest in one SQLite transaction. Keep the previous state available until durable commit. Match the vault session generation again at commit. On failure or cancellation roll back. On an uncertain commit, reopen and verify the manifest before reporting the result. Never write plaintext staging files. [Vault design](ARCHITECTURE.md#102-vault-design)

For acceptance, import a valid archive and compare the permitted rows and journal. Repeat with a wrong key, altered header, truncated tag, trailing byte, unsupported password cost, duplicate item and forbidden field in the last item. Each invalid archive leaves the destination state unchanged. Inject a lock, crash or full disk before commit. After restart exactly one complete state must be visible. A crash after durable commit must preserve the whole import without granting old device authority.

## Host check

Run `python3 tools/compatibility/storage_probe.py -v` with Python 3.11, cryptography 46.0.7 and libsodium 1.0.22. When the library is outside the system loader path, set `PACT_PROBE_SODIUM` to its absolute path. The probe uses public example data only. It exercises HKDF-SHA-512, Argon2id in mode 2, both archive AEAD modes, record metadata binding, old ciphertext with its matching header, the fixed record and manifest vectors that the Rust tests repeat, a changed tag or manifest AAD, and a complete public sample archive with two contact descriptions. The probe commits encrypted records and an encrypted manifest in one SQLite transaction. A wrong key, truncated file, trailing byte, unsupported KDF cost, duplicate contact or excluded field in the last contact leaves the previous state intact. The cost test also counts calls to the password KDF.

The [host probe](../tools/compatibility/storage_probe.py) uses a test contact type (7) and a manifest that contains only the sorted entries. This database cannot serve as a schema 2 vault. The [Rust vault tests](../crates/pact-vault/src/controller/tests.rs) exercise the five-record schema, inspect the database and its live WAL, and reject altered bootstrap fields, two exchanged rows, and an older row under the current manifest. Local authentication succeeds for a full rollback to an older complete snapshot. The [anchor tests](../crates/pact-vault/src/controller/tests/anchor.rs) check that the [rollback anchor](#rollback-anchor) rejects that snapshot. The host probe has no anchor and does not detect this case. A complete archive import in the applications and tests on physical devices remain separate acceptance checks.
