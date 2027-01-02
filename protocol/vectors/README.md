<!-- SPDX-License-Identifier: MPL-2.0 -->

# Vectors

These files are the candidate vectors of [CRYPTOGRAPHY.md §15](../../docs/CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors). No profile is frozen, so the bytes can change until [Stage A](../../docs/adr/0049-protocol-freeze.md#how-to-freeze) is complete. The keys are public test keys.

| File | Content | Rust check |
| --- | --- | --- |
| [signed-request.txt](signed-request.txt) | 12 valid requests, 1 unsupported request and 45 malformed requests | The [request decoder](../../crates/pact-protocol/src/signed.rs) gives the same outcome |
| [signed-response.txt](signed-response.txt) | An approval and a decline of the first request with the approval bundle, and an approval with the [biometric bundle](../schemas/key-bundle.md#biometric-bundle) | The [response encoder](../../crates/pact-protocol/src/signed/response.rs) gives the same bytes |
| [signatures.txt](signatures.txt) | Named keys and signatures, then 1 valid and 12 invalid combinations | The [verifier](../../crates/pact-crypto/src/signature.rs) gives the same outcome |
| [items.txt](items.txt) | The [key bundle](../schemas/key-bundle.md), [pairing](../schemas/pairing.md), [admission](../schemas/admission.md) and [trust](../schemas/trust.md) items with their SHA-512 hashes | The [codec](../../crates/pact-codec/src/lib.rs) builds the same bytes in a test. In the [pairing tests](../../crates/pact-protocol/src/pairing/tests/vectors.rs), the release decoders read the core of the device key bundle, the biometric bundle, the two offers, the trust states, the identity policy and the relationship policy. The release code also builds the same pairing transcript and the same messages of the initiator. The [admission tests](../../crates/pact-protocol/src/admission/tests/vectors.rs) read the admission transcript, the evidence and the two trust events with the release decoders, and the release code builds the same endorsement messages of the revocation and of the self-revocation. The [request tests](../../crates/pact-protocol/src/trust/tests/requests.rs) compute the hash of the responder set with the release code. The two other signing bundles and the capsule `info` are only inputs of a hash or of HPKE |
| [key-bundle.txt](key-bundle.txt) | Two cores of the [key bundle](../schemas/key-bundle.md) with a confirmation key: one with the correct device ID, and one with the device ID of the bundle in `items.txt`, which has the same other keys but no confirmation key | In the [pairing tests](../../crates/pact-protocol/src/pairing/tests/vectors.rs), the [release code](../../crates/pact-trust/src/bundle.rs) accepts the first device ID and rejects the second |
| [trust-events.txt](trust-events.txt) | Trust event envelopes, a self-revocation and the items of an [admission](../schemas/admission.md) with real signatures, the [biometric bundle](../schemas/key-bundle.md#biometric-bundle) of one device with a signed answer of it, and the items that the release code rejects | The [release decoders and checks](../../crates/pact-protocol/src/admission/tests.rs) accept or reject each case. The [tests of the biometric key](../../crates/pact-protocol/src/signed/tests/bindings/revocation.rs) check the answer before and after a revocation |
| [remote-pairing.txt](remote-pairing.txt) | The [remote pairing](../schemas/remote-pairing.md): commitment texts, files, transcripts and messages, with and without a biometric bundle, the inputs that a device refuses, and readings of the clocks at the end of an exchange | In the [pairing tests](../../crates/pact-protocol/src/pairing/tests/remote.rs), the release code gives the same bytes and the same outcome |

[A Go test](../../tools/compatibility/vectors_test.go) builds each file from the schema tables with the Go standard library, and [a second test](../../tools/compatibility/trust_events_test.go) builds `trust-events.txt`. They do not use Pact code. It writes the expected outcome of each request, key bundle and remote pairing row, but it has no decoder, so only Rust checks the rejections. The [Rust tests](../../crates/pact-protocol/src/signed/tests/vectors.rs) read the files. A row has three fields with the separator `|`. Lines that start with `#` are comments.

```sh
go test -count=1 tools/compatibility/*_test.go
cargo test -p pact-protocol --locked vectors
cargo test -p pact-protocol --locked admission
cargo test -p pact-protocol --locked revocation
cargo test -p pact-protocol --locked pairing::tests::remote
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
| ML-DSA with a different context or with a prehash | Yes | `signatures.txt` |
| P-256 low-S, length and range | Yes | `signatures.txt`. DER conversion is test only |
| X-Wing and HPKE bytes, `info` and AAD | Test only | [Reference capsule](../../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule). `items.txt` has one `info` input |
| Two decisions for one request ID | Test only | [Journal tests](../../crates/pact-vault/src/controller/tests/journal.rs) |
| Proof for the opposite decision | Test only | [Binding tests](../../crates/pact-protocol/src/signed/tests/bindings.rs) |
| Swapped routes in the pairing transcript | Yes | `remote-pairing.txt`. For the pairing in person it is test only, in the [message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs) |
| Possession of the approval keys signed only by management | Test only | [Message tests](../../crates/pact-protocol/src/pairing/tests/messages.rs). `items.txt` has the statement of the initiator without signatures |
| Admission of a second device | Yes | `trust-events.txt` has a valid admission and one with permissions other than the transcript. The other refusals are in the [admission tests](../../crates/pact-protocol/src/admission/tests/sequence.rs) |
| Same version with another hash, or an older head | No | A release decoder of the trust state exists. No release code compares the head of a signed object with an earlier head. For trust events, `trust-events.txt` has two events with one preceding state, which the release record reports as a conflict |
| Trust event signed by a device whose bundle the contact does not have | Yes | `trust-events.txt` has a revocation that two devices endorsed. A release record with each core applies it, and a release record without the core of the second device answers that it cannot verify it |
| Trust event from a capsule and as an open object | Test only | `trust-events.txt` has envelopes. The [trust store tests](../../crates/pact-protocol/src/trust/tests/events.rs) give each envelope to the release code as an open object and as the clear content of a capsule. No release code opens the capsule, and no file has an encrypted one |
| Self-revocation that the policy does not list | Yes | `trust-events.txt` has a self-revocation and a policy without this path, and the release record refuses the pair |
| Confirmation proof of an unregistered key | No | A release decoder of the key bundle exists. No file has a confirmation proof |
| Same capsule bytes from file, QR and text | No | Trial tests cover the forms. No shared file exists |
| iOS signature verified on Android and in Rust, and the reverse | No | Needs physical phones |
| Two different ML-DSA signatures of one message from one provider | No | Needs physical phones |

## Remote pairing rules without a row

Each rule of the [remote pairing registry](../schemas/remote-pairing.md) that refuses bytes has a row in `remote-pairing.txt`. The other rules have no row for these reasons:

- The screen rules, for example the confirmation of the source of a text, the check of the name and the warning before a file, are not visible in bytes.
- The wait of 24 hours for a remote contact is a local rule that no message carries.
- The kept bytes for a resend, the deletion at the end of an exchange, the replacement of a file after the text and the file agree, the closed request types of the other remote relationships after a pairing in person and the lists of used `relationship_id` and `pairing_id` values are stored state of a device. The release code has the checks against the two lists, and no store for the remote pairing yet.
- A second commitment for one `pairing_id` shows only against the stored first one. The row `commitment to another offer` has such a text, and the [test](../../crates/pact-protocol/src/pairing/tests/remote.rs) refuses it after the first one.
- Some contact rules depend on the stored contact. A contact row that is `ok` is `invalid` for a contact with a pairing in person, and an added phone is `invalid` if the stored identity state does not list it. The [test](../../crates/pact-protocol/src/pairing/tests/remote.rs) has both cases. The other stored values, for example the unknown values of a new contact and the identity state of a change, have the rules of the pairing in person.
- A file of the own role is a rejection. The file rows do not name a reader, so the [test](../../crates/pact-protocol/src/pairing/tests/remote.rs) reads the five valid files with each role.
- The file rows of kinds 3, 4 and 5 have items of 40 equal bytes, which are not capsules. They fix only the layout of the file. No row has a complete exchange with real capsules.
- The order of the capsules in a file shows only after a device opens them. The message checks of the pairing refuse a message of another type.
- The limit of 32 KiB has a [test](../../crates/pact-protocol/src/pairing/tests/remote.rs) with its own data, because a row would add 64 KiB of text. The [registry](../schemas/remote-pairing.md#file) gives the limit of each item, and the decoder of the item checks it.
- The decoders of the other paths accept only their own codes, so they reject the codes 5 and 6. The [test](../../crates/pact-protocol/src/pairing/tests/remote.rs) has this for the pairing in person, and the [admission decoders](../../crates/pact-protocol/src/admission/registry.rs) require the codes 3 and 4.
