<!-- SPDX-License-Identifier: MPL-2.0 -->

# Vault records and archive encryption

**Candidate for Stage A, 1 December 2026.** This document specifies bytes for compatibility work. The owner selected SQLite with WAL and full synchronous writes, per-open user presence for the vault key, and recovery with a new identity. The portable provider, the record type registry, the archive item schemas and device checks remain release conditions. [Decision register](ARCHITECTURE.md#19-decisions-to-finalize-before-production)

`C(x)` is Pact deterministic CBOR. In the notation below, maps have unsigned integer keys, quoted strings are CBOR text, byte strings are CBOR byte strings, and integers are unsigned and at most 64 bits. Each map has exactly the listed fields. A reader MUST reject trailing bytes, duplicate keys and other noncanonical encodings. The cryptographic operations use existing implementations of [HKDF](https://www.rfc-editor.org/rfc/rfc5869.html) and [XChaCha20-Poly1305-IETF combined mode](https://doc.libsodium.org/secret-key_cryptography/aead/chacha20-poly1305/xchacha20-poly1305_construction). Combined mode appends the full 16-byte tag. [Pact encoding rules](CRYPTOGRAPHY.md#51-deterministic-serialization)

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

The manifest has its own 32-byte key, derived with `HKDF-Expand-SHA512(prk, C(["Pact/VaultManifest/1", vault_id, key_generation]), 32)`. Its AEAD header is `{0: 1, 1: vault_id, 2: key_generation, 3: manifest_version, 4: nonce}`. Increment the manifest version on each commit and use a fresh 24-byte nonce. Authenticate the encoded header as AAD. The manifest plaintext contains the complete header and SHA-512 digest of `sealed` for every stored record, including noncritical history. Each row must have exactly one entry. Deleting a row removes its entry in the same transaction. It identifies the roots for policy, trust history and replay state. Before use, require the mandatory roots, exact membership and matching digests. The manifest excludes itself. The full manifest schema, migration and key-rotation transactions need review before freeze.

Write record changes and the new manifest together in one durable transaction. Check these three cases separately:

| Input at open | Required observation |
| --- | --- |
| Two rows exchanged | Digest or authenticated lookup fails. No record is released under the wrong ID. |
| An older row with the current manifest | Version or digest mismatch. The affected critical state is unavailable. No approval or outbox release uses that state. |
| An older manifest with its complete matching database | Local authentication can succeed. A newer independently known trust head or policy restriction still applies. Conflicting evidence suspends affected operations until resolved. In the absence of independent evidence, Pact cannot detect every full rollback. An operation that requires fresh trust data waits for that evidence. |

## Archive envelope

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

For this candidate the file limit is 16 MiB, including its header and tag. `items` is an array of at most 4,096 typed maps. Each has shape `{0: class, 1: id, 2: value}`, where `id` has 32 bytes. The encoded item is at most 256 KiB. Reject duplicate `(class, id)` pairs. Measure the limits on the target devices before freeze. The exporter MUST report overflow before publishing a file. It MUST NOT truncate history silently.

1. Check the outer size and bounded canonical framing before allocating the payload or deriving a key. Enforce the depth and map limits from [the codec specification](CRYPTOGRAPHY.md#53-limits-of-the-first-version). Authenticate the entire ciphertext before interpreting its plaintext.
2. Validate every item against the closed schema for its class: 1 user settings, 2 contact description, 3 permitted history, 4 verifiable public trust event. A missing schema or unknown field rejects the import. Export from typed projections of those classes. A raw vault record is never an archive item. Exclude relationship routing identifiers, route-to-key bindings, route lookup indexes and cutover state from all archive classes. Reject these fields on import, including when placed inside a contact record. Reject private keys, pending operations, one-time material, self-revocations and the other excluded classes in [the archive rules](ARCHITECTURE.md#116-data-archive).
3. Restore into a new identity. Imported contacts need fresh pairing. Public trust events and completed records remain historical evidence. They grant no permissions. Apply the 90-day full-terms limit using the original time at export and again at import. When the age cannot be established, restore at most the minimal journal fields. Import cannot renew a retention period.
4. Write encrypted rows and the new authenticated manifest in one SQLite transaction. Keep the previous state available until durable commit. Match the vault session generation again at commit. On failure or cancellation roll back. On an uncertain commit, reopen and verify the manifest before reporting the result. Never write plaintext staging files. [Vault design](ARCHITECTURE.md#102-vault-design)

For acceptance, import a valid archive and compare the permitted rows and journal. Repeat with a wrong key, altered header, truncated tag, trailing byte, unsupported password cost, duplicate item and forbidden field in the last item. Each invalid archive leaves the destination state unchanged. Inject a lock, crash or full disk before commit. After restart exactly one complete state must be visible. A crash after durable commit must preserve the whole import without granting old device authority.

## Host check

Run `python3 tools/compatibility/storage_probe.py -v` with Python 3.11, cryptography 46.0.7 and libsodium 1.0.22. When the library is outside the system loader path, set `PACT_PROBE_SODIUM` to its absolute path. The probe uses public example data only. It exercises HKDF-SHA-512, Argon2id in mode 2, both archive AEAD modes, record metadata binding, old ciphertext with its matching header, and a complete public sample archive with two contact descriptions. The probe reads the envelope and writes encrypted rows in one SQLite transaction. A wrong key, truncated file, trailing byte, unsupported KDF cost or an excluded field in the last contact leaves the previous rows intact. The cost test also counts calls to the password KDF. The probe uses a single contact field to exercise the import. Its test database stores the nonces directly and omits the manifest. The Pact codec, manifest implementation, complete import path and physical device tests are separate acceptance checks. [Host probe](../tools/compatibility/storage_probe.py)
