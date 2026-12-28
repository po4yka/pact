<!-- SPDX-License-Identifier: MPL-2.0 -->

# Profiles

These are the candidate definitions of the wire profiles. None is frozen. A change of a frozen value is a new profile and needs the approval of the owner ([invariant 4](../../docs/INVARIANTS.md#invariants)). The accepted decisions and the open conditions are in [ADR-049](../../docs/adr/0049-protocol-freeze.md#decisions).

`Pact-Vault-1` is a local storage format, not a wire profile. [VAULT-AND-ARCHIVE.md](../../docs/VAULT-AND-ARCHIVE.md) defines it.

## Pact-Sign-1, wire value 1

| Parameter | Candidate value |
| --- | --- |
| Input | The exact `ToBeSigned` bytes, without a common digest |
| Classical signature | ECDSA P-256 with SHA-256, `r \|\| s`, 64 bytes, low-S |
| Post-quantum signature | Pure ML-DSA-87 (FIPS 204), 4,627 bytes, hedged |
| ML-DSA context | Empty. [Decision 2](../../docs/adr/0049-protocol-freeze.md#decisions) |
| Rule | Both signatures are valid for one pinned composite bundle |
| Public keys | P-256 uncompressed, 65 bytes. ML-DSA-87 raw, 2,592 bytes |
| Hash of the object | SHA-512, all 64 bytes, without the signatures |
| Labels | `Pact/SignedObject/1`, `Pact/SigningBundle/1`, `Pact/DeviceKeyBundle/1`, `Pact/DeviceId/1` |

The specification is [CRYPTOGRAPHY.md §7](../../docs/CRYPTOGRAPHY.md#7-pact-sign-1-signed-objects).

## Pact-Seal-2, wire value 2

| Parameter | Candidate value |
| --- | --- |
| Mode | HPKE Base (RFC 9180), one message for each context, sequence number 0 |
| KEM | `0x647a`, X-Wing. `draft-connolly-cfrg-xwing-kem-11`, with `DeriveKeyPair` of `draft-ietf-hpke-pq-05` |
| KDF | `0x0001`, HKDF-SHA-256 |
| AEAD | `0x0002`, AES-256-GCM, 16-byte tag |
| `info` | `SHA512(C(["Pact/HPKE/1", 2, recipient_bundle_hash, recipient_key_version]))` |
| AAD | The exact canonical bytes of the capsule header |
| Public key and encapsulation | 1,216 bytes and 1,120 bytes |

The KEM documents are Internet-Drafts. The frozen profile refers to these revisions and not to a later RFC. The specification is the [capsule format](../../docs/CAPSULE-FORMAT.md).
