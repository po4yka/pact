<!-- SPDX-License-Identifier: MPL-2.0 -->

# Rust core

The crates of this directory are the Rust core of Pact. `docs/ARCHITECTURE.md` §4.4 gives the responsibility of each crate. The workspace root is the repository root.

## Status

The core implements the encrypted local vault. The secure storage of secrets crosses the FFI to the Keychain and Keystore adapters. The request protocol is still a candidate.

| Crate | Content at this time |
| --- | --- |
| `pact-types` | The identifier types, the counters, `OperationToken`, the time types, the profile list, and the error categories |
| `pact-crypto` | The native provider interfaces of `docs/ARCHITECTURE.md` §15.2, the fail-closed provider, the secret buffer type `SecretBytes`, the checked operations of the secure storage, and the verification of the two `Pact-Sign-1` signatures over exact bytes |
| `pact-ffi` | Typed vault operations, the storage callback, the fixed-size C transfer, the panic boundary, and the records of the review model |
| `pact-protocol` | The decoder and encoder of the candidate `ApprovalRequest` payload, the candidate signed object of a request with the verification of both signatures, the candidate review model `PreparedApproval`, critical text, amounts with the formatting rules of version 1, and payment details |
| `pact-trust` | Interactive lifetime across restarts, history retention and verification of a device self-revocation |
| `pact-trial` | The candidate exchange, persistent contacts, encrypted capsules, payment claims, history, revocation, device links and encrypted recovery. Only debug and trial builds use this crate |
| `pact-codec`, `pact-policy`, `pact-vault` | Deterministic CBOR, policy checks and the local encrypted vault |
| `pact-transport` | Bounded capsule files and QR-bound Bluetooth LE framing for the trial exchange |
| `pact-test-vectors` | Reserved for shared vectors |

## Dependency direction

A crate depends only on crates that are above it in this table. The graph has no cycle. A crate declares a dependency in its `Cargo.toml` only when its code uses it, so the manifests show a part of this table.

| Crate | Permitted dependencies in the workspace |
| --- | --- |
| `pact-types` | None |
| `pact-codec` | `pact-types` |
| `pact-crypto` | `pact-types`, `pact-codec` |
| `pact-policy` | `pact-types`, `pact-crypto` |
| `pact-vault` | `pact-types`, `pact-codec`, `pact-crypto` |
| `pact-trust` | `pact-types`, `pact-codec`, `pact-crypto`, `pact-policy`, `pact-vault` |
| `pact-transport` | `pact-types`, `pact-codec`, `pact-crypto`, `pact-vault` |
| `pact-protocol` | Each crate above |
| `pact-trial` | `pact-protocol` and each crate above |
| `pact-ffi` | `pact-protocol` and its dependencies, plus `pact-trial` only with the trial feature |
| `pact-test-vectors` | `pact-types`, `pact-codec` |

Rules:

- `pact-ffi` is the only crate that Swift and Kotlin call. No other crate in `crates/` depends on `pact-ffi`. The optional `pact-trial` crate uses a separate `uniffi` namespace. The binding generator in `tools/packaging/uniffi-bindgen` also depends on `uniffi`.
- `pact-test-vectors` is a development dependency of each crate except `pact-types` and `pact-codec`. It is not a dependency of a release build. `pact-types` and `pact-codec` do not depend on it: a cycle through a development dependency compiles a crate two times, and the two copies of a type do not match.
- The eight provider interfaces are in `pact-crypto`, because `docs/ARCHITECTURE.md` §4.4 gives the provider interfaces to this crate. `pact-policy` gets the clock from there.
- A split into crates is not a security boundary (`docs/ARCHITECTURE.md` §4.1).

## Rules for code

- The workspace lints are in the root `Cargo.toml`. Each crate inherits them with `[lints] workspace = true`.
- Only `pact-ffi` permits hand-written unsafe operations. Each native slot copy has a local lint exception and a safety comment. Miri runs the Rust tests of the slot copies (`docs/STATIC-ANALYSIS.md` §3.6).
- Library code has no `unwrap`, `expect`, `panic!`, or indexing that can panic. Test code can use them.
- A new dependency needs the approval of the user and an exact version (`docs/INVARIANTS.md`, Conventions).

## Bindings

`tools/packaging/uniffi-bindgen` is the binding generator. It has the same `uniffi` version as `pact-ffi`. `tools/packaging/generate-bindings.sh` writes the generated Kotlin and Swift files into the two applications, and its `--check` mode fails when a committed file is not current.

`python3 tools/check.py --area rust --slow --list` prints the commands to build, test, and lint. The toolchain is in `tools/README.md`.
