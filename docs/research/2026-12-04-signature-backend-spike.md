<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: comparison spike of the signature backends

- **Date:** 4 December 2026
- **Subject:** the portable backend for the two signatures of `Pact-Sign-1` ([CRYPTOGRAPHY.md §7](../CRYPTOGRAPHY.md#7-pact-sign-1-signed-objects)): ECDSA P-256 with SHA-256 and pure ML-DSA-87
- **Status:** research notes. This document gives the evidence for the selection that [CRYPTOGRAPHY.md §14.1](../CRYPTOGRAPHY.md#141-selection-criteria) requires. On 4 December 2026 the owner selected RustCrypto `ml-dsa` and `p256` for verification ([CRYPTOGRAPHY.md §14.5](../CRYPTOGRAPHY.md#145-evaluated-dependencies)).

## Method

The spike is the standalone Cargo project [`tools/compatibility/signature-backends`](../../tools/compatibility/signature-backends/README.md). No release crate depends on it. It calls the public API of each backend through a thin adapter that adds no check beyond what the API types require (fixed-size arrays in libcrux, and no call with a non-empty context in aws-lc-rs), so the results show what each crate accepts.

| Backend | Pinned crates |
| --- | --- |
| RustCrypto | `ml-dsa` 0.1.2, `p256` 0.14.0 (`ecdsa` 0.17.0) |
| libcrux | `libcrux-ml-dsa` 0.0.12, `libcrux-ecdsa` 0.0.10 (`libcrux-p256` 0.0.10) |
| AWS-LC | `aws-lc-rs` 1.19.0 (`aws-lc-sys` 0.47.0) |

The checks:

1. The Wycheproof vectors at commit `c0cfeee0654850a5f407628a00381e6e685227cd`: `mldsa_87_verify_test.json` (241 tests, 7 with a non-empty context) and `ecdsa_secp256r1_sha256_p1363_test.json` (262 tests, signatures as `r || s`).
2. Public key encodings: the uncompressed point of [§7.2](../CRYPTOGRAPHY.md#72-encodings-of-keys-and-signatures), the compressed point, the raw `X || Y`, SubjectPublicKeyInfo DER, and a point off the curve. Each encodes the key of a valid Wycheproof signature, except the point off the curve, which changes the last bit of Y.
3. Interop: each backend makes a fresh key and signs one message. Each backend verifies the result. ML-DSA-87 runs with the empty context and with the context `Pact-Sign-1`. P-256 makes 16 signatures for each signer.
4. Hedged ML-DSA signing: the adapter gives fresh randomness, and two signatures of one message must be different and must each verify. This shows that the API can sign with randomness. It does not prove the FIPS 204 hedged construction ([§3.4](../CRYPTOGRAPHY.md#34-ml-dsa-role-and-use)).
5. Low-S: how many accepted Wycheproof signatures and how many fresh signatures have `s > n/2`.
6. Verification time: the mean of 20 ML-DSA-87 and 200 P-256 verifications of one valid vector, in a release build.

The targets were macOS on Apple silicon (`aarch64-apple-darwin`), the iPhone 18 Pro simulator with iOS 27.0 (`aarch64-apple-ios-sim`), and the Android emulator `pact-api-37-ps16k` with API 37 (`aarch64-linux-android`, arm64-v8a). The spike also links for an iPhone device (`aarch64-apple-ios`) but did not run on one. No physical device was used.

## Results

The three targets gave the same results. No backend gave a wrong answer for a vector that it supports.

| Check | RustCrypto | libcrux | aws-lc-rs |
| --- | --- | --- | --- |
| ML-DSA-87 Wycheproof | 241 of 241 | 241 of 241 | 234 of 234; 7 tests with a non-empty context have no API |
| P-256 Wycheproof | 262 of 262 | 262 of 262 | 262 of 262 |
| ML-DSA-87 context `Pact-Sign-1` | Signs and verifies | Signs and verifies | No parameter in the safe API, which uses only the empty context. AWS-LC has `EVP_PKEY_CTX_set1_signature_context_string`, reachable only through raw `aws-lc-sys` FFI |
| Signs with fresh randomness: two valid, different signatures | Yes | Yes | Yes |
| Interop, empty context | Each backend verifies each other backend | Same | Same |
| Interop, context `Pact-Sign-1` | RustCrypto and libcrux verify each other | Same | Not applicable |
| High-S signature accepted | Yes (70 Wycheproof cases) | Yes (70) | Yes (70) |
| Fresh P-256 signatures with high-S | About half | About half | About half |
| P-256 compressed key accepted | Yes | Yes | Yes |
| P-256 raw `X \|\| Y` key accepted | No | Yes | No |
| P-256 SPKI DER key accepted | No | No | Yes |
| ML-DSA-87 SPKI DER key accepted | No | No | Yes |
| P-256 point off the curve | Verification fails | Verification fails | Verification fails |
| Verify time, iOS simulator: ML-DSA-87 / P-256 | 218 / 200 µs | 112 / 416 µs | 42 / 41 µs |
| Verify time, Android emulator: ML-DSA-87 / P-256 | 266 / 425 µs | 143 / 750 µs | 45 / 48 µs |

The off-curve key has no valid signature, so its row shows only that verification fails. It does not show that the parser checks the point. The import check of [§7.2](../CRYPTOGRAPHY.md#72-encodings-of-keys-and-signatures) needs a test of the key parser of the selected backend.

The times come from one run on a simulator and an emulator on one Mac. An earlier run gave values up to twice as large. They show the order of the cost only. Each value is less than 1 ms, so the time does not decide the selection for a rare approval.

## Consequences for each backend

These findings apply whatever backend the owner selects:

- **Low-S is a Pact check.** No backend rejects a high-S signature, and each signer makes one in about half of the signatures. Thus the Pact verifier MUST check `s <= n/2` itself, and each signing provider MUST normalize `s`, as [§7.2](../CRYPTOGRAPHY.md#72-encodings-of-keys-and-signatures) proposes. Wycheproof marks high-S signatures as valid, so Pact needs its own negative vectors for this rule.
- **The key format is a Pact check.** Each backend accepts a compressed P-256 key, and two backends accept one more encoding. Thus the strict adapter of [§7.2](../CRYPTOGRAPHY.md#72-encodings-of-keys-and-signatures) MUST check the exact length and the `0x04` prefix of a P-256 key, and the exact lengths of an ML-DSA-87 key (2592 bytes) and signature (4627 bytes), before it calls the backend.
- **The context depends on the backend.** If aws-lc-rs 1.19.0 is selected, the Rust backend accepts only the empty context, unless Pact calls AWS-LC through raw FFI, which needs `unsafe` code outside `pact-ffi`. By the rule of [§3.4](../CRYPTOGRAPHY.md#34-ml-dsa-role-and-use), the context is then empty for all platforms. RustCrypto and libcrux accept `Pact-Sign-1`, so with them the device spike of CryptoKit and Android Keystore decides.

| Criterion of §14.1 | RustCrypto | libcrux | aws-lc-rs |
| --- | --- | --- | --- |
| 1. Conformance | Passes the Wycheproof vectors | Passes the Wycheproof vectors | Passes the vectors of its API |
| 2. Parameters, context, encodings | Pure ML-DSA-87 with a context; raw formats | Pure ML-DSA-87 with a context; raw formats | Pure ML-DSA-87 with the empty context only; accepts DER keys |
| 3. Cross-platform vectors | Same results on the three targets | Same | Same |
| 4. Constant time | Not measured. `ml-dsa` had a timing advisory in signing, fixed in 0.1.0-rc.3. Verification uses public inputs | Not measured. The project calls constant time best effort | Not measured. AWS-LC has its own constant-time tests (not checked here) |
| 5. ARM64 targets | Builds and runs on the iOS simulator and the Android emulator | Same | Same; the iPhone link needs `IPHONEOS_DEPLOYMENT_TARGET` from the packaging script |
| 6. Secret memory | Not measured: the spike signs only with test keys | Not measured | Not measured |
| 7. Advisories | None open for the pins. `ml-dsa` was never independently audited | None open for the pins. `libcrux-ml-dsa` had four advisories in 2026, two in verification. `hax-lib-macros` pulls `proc-macro-error2`, which RUSTSEC-2026-0173 marks as unmaintained | None open for the pins |
| 8. `unsafe` and dependencies | 0 `unsafe` lines in `ml-dsa`, `p256`, `ecdsa`; 4 in `elliptic-curve`. 27 and 37 crates in the trees of `ml-dsa` and `p256` | 35 `unsafe` lines in `libcrux-ml-dsa`, 192 in `libcrux-intrinsics`, 0 in the P-256 crates. 14 and 13 crates in the trees | AWS-LC in C and assembly: 1567 native source files and the FFI of `aws-lc-sys`; 381 `unsafe` lines in `aws-lc-rs` |
| 9. Pins and build | Exact pins; pure Rust | Exact pins; pure Rust; pre-1.0 (0.0.x) | Exact pins; needs a C compiler and the Apple deployment target |
| 10. Native providers | Not tested: the device spike of CryptoKit and Keystore is separate | Not tested | Not tested |

The counts of `unsafe` lines come from a text search of each crate. They show the order of magnitude, not an audit.

## Recommendation

The recommendation is RustCrypto `ml-dsa` 0.1.2 and `p256` 0.14.0 for verification in the Rust core. The reasons:

- It passes every vector and keeps the context `Pact-Sign-1` possible. The safe API of aws-lc-rs does not.
- It is pure Rust with almost no `unsafe` code, and `p256` uses `sha2` 0.11.3, which the vault already pins. aws-lc-rs adds a large C library and its FFI. libcrux is pre-1.0, had verification advisories in 2026, and adds an unmaintained build dependency.
- The Rust core verifies public data. The timing advisory of `ml-dsa` was in signing. The Secure Enclave and Android Keystore hold the ML-DSA-87 signing keys of the devices that support them ([ARCHITECTURE.md §13.2](../ARCHITECTURE.md#132-secure-enclave-provider), [§14.1](../ARCHITECTURE.md#141-hardware-ml-dsa)). A device without hardware ML-DSA can have an explicitly marked software component ([§16.6](../ARCHITECTURE.md#166-assurance-profiles)). Then the Rust backend also signs, and its signing path needs its own review of criteria 4 and 6.

The main risk is that `ml-dsa` was never independently audited. A differential test against a second backend in the test build would reduce it. That is a separate decision.

Not done by this spike: a run on a physical iPhone or Pixel, a constant-time measurement, a review of secret memory, and the native providers.
