<!-- SPDX-License-Identifier: MPL-2.0 -->

# Vectors

These files are the candidate vectors of [CRYPTOGRAPHY.md §15](../../docs/CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors). No profile is frozen, so the bytes can change until [Stage A](../../docs/adr/0049-protocol-freeze.md#how-to-freeze) is complete. The keys are public test keys.

| File | Content | Rust check |
| --- | --- | --- |
| [signed-request.txt](signed-request.txt) | 6 valid requests, 1 unsupported request and 33 malformed requests | The [request decoder](../../crates/pact-protocol/src/signed.rs) gives the same outcome |
| [signed-response.txt](signed-response.txt) | An approval and a decline of the first request | The [response encoder](../../crates/pact-protocol/src/signed/response.rs) gives the same bytes |
| [signatures.txt](signatures.txt) | Named keys and signatures, then 1 valid and 11 invalid combinations | The [verifier](../../crates/pact-crypto/src/signature.rs) gives the same outcome |
| [items.txt](items.txt) | The [key bundle](../schemas/key-bundle.md), [pairing](../schemas/pairing.md), [admission](../schemas/admission.md) and [trust](../schemas/trust.md) items with their SHA-512 hashes | The [codec](../../crates/pact-codec/src/lib.rs) builds the same bytes in a test. No release decoder exists for these items |

[A Go test](../../tools/compatibility/vectors_test.go) builds each file from the schema tables with the Go standard library. It does not use Pact code. It writes the expected outcome of each request, but it has no request decoder, so only Rust checks the rejections. The [Rust tests](../../crates/pact-protocol/src/signed/tests/vectors.rs) read the files. A row has three fields with the separator `|`. Lines that start with `#` are comments.

```sh
go test -count=1 tools/compatibility/*_test.go
cargo test -p pact-protocol --locked vectors
```

After an approved schema change, write the files again and review the difference:

```sh
go test -count=1 -run ProtocolVectors tools/compatibility/*_test.go -args -update-vectors
```

## Coverage of the mandatory list

"Yes" means that a file here has the case. "Test only" means that a test in the repository covers it with its own data.

| Requirement | State | Evidence or missing part |
| --- | --- | --- |
| Wrong addressee, profile or key usage | Yes | `signed-request.txt` |
| Changed request field under valid signatures | Yes | `signatures.txt` |
| Wrong epoch against the pinned device | Test only | [Binding tests](../../crates/pact-protocol/src/signed/tests/bindings.rs) |
| Non-canonical encoding, duplicate fields and unexpected types | Yes | `signed-request.txt`. Large lengths and deep nesting are in the [Go CBOR tests](../../tools/compatibility/cbor_test.go) |
| No trust head, and trust head version 0 | Yes | `signed-request.txt` |
| A changed trust head under valid signatures of another object | Yes | `signatures.txt` |
| One missing signature | Yes | `signatures.txt` |
| ML-DSA with a different context | Yes | `signatures.txt`. The prehash variant is missing |
| P-256 low-S, length and range | Yes | `signatures.txt`. DER conversion is test only |
| X-Wing and HPKE bytes, `info` and AAD | Test only | [Reference capsule](../../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule). `items.txt` has one `info` input |
| Two decisions for one request ID | Test only | [Journal tests](../../crates/pact-vault/src/controller/tests/journal.rs) |
| Proof for the opposite decision | Test only | [Binding tests](../../crates/pact-protocol/src/signed/tests/bindings.rs) |
| Swapped routes in the pairing transcript | No | Needs a release decoder of the pairing registry |
| Possession of the approval keys signed only by management | No | Needs the same decoder |
| Admission of a second device | Bytes only | `items.txt` has the transcript, the messages, the evidence and the event with placeholder signatures. Rejection needs a release decoder |
| Same version with another hash, or an older head | No | Needs a release implementation of the trust state |
| Trust event from a capsule and as an open object | No | Needs the same implementation |
| Self-revocation that the policy does not list | No | Needs the identity policy in a release crate |
| Confirmation proof of an unregistered key | No | Needs the bundle decoder |
| Same capsule bytes from file, QR and text | No | Trial tests cover the forms. No shared file exists |
| iOS signature verified on Android and in Rust, and the reverse | No | Needs physical phones |
| Two different ML-DSA signatures of one message from one provider | No | Needs physical phones |
