<!-- SPDX-License-Identifier: MPL-2.0 -->

# Rust core

The crates of this directory are the Rust core of Pact. `docs/ARCHITECTURE.md` §4.4 gives the responsibility of each crate. The workspace root is the repository root.

## Status

The core implements the encrypted local vault and its [optional local journal](../docs/adr/0048-release-journal.md). The secure storage of secrets crosses the FFI to the Keychain and Keystore adapters. The [release API](../docs/adr/0040-release-payment-preview.md) can check a payment draft locally. Only a build with the trial feature includes the [candidate exchange](../docs/adr/0039-persistent-requests.md). The [Stage B applications](../tools/compatibility/approval-exchange/README.md) have a separate Rust workspace.

| Crate | Content at this time |
| --- | --- |
| `pact-types` | The identifier types, the counters, `OperationToken`, the time types, the profile list, and the error categories |
| `pact-crypto` | The native provider interfaces of `docs/ARCHITECTURE.md` §15.2, the fail-closed provider, the secret buffer type `SecretBytes`, the checked operations of the secure storage, and the verification of the two `Pact-Sign-1` signatures over exact bytes |
| `pact-ffi` | Typed vault and journal operations, lifecycle guidance, the storage callback, the fixed-size C transfer, the panic boundary, review and result records, payment preview and the release policy |
| `pact-protocol` | [Request and response formats](../protocol/schemas/README.md), verification of signed objects, route binding, review and result models, critical text, payment formatting, family actions, device proposals and the [trust store](../docs/adr/0048-release-journal.md#trust-records) |
| `pact-trust` | Key bundles, trust states, trust events and self-revocations of the [trust registry](../protocol/schemas/trust.md), the record of all stored trust, and the interactive lifetime of a request across restarts |
| `pact-trial` | Pairing, encrypted capsules, the persistent journal, history, revocation, device links, alert tags and encrypted recovery. [Device workflows](../docs/adr/0045-device-continuity.md) include deferred requests, introductions, circle reports, receive key changes and replacement |
| `pact-codec`, `pact-policy`, `pact-vault` | Deterministic CBOR, recipient key access policy and the local encrypted vault |
| `pact-transport` | Bounded capsule files and QR-bound Bluetooth LE framing for the trial exchange |
| `pact-test-vectors` | [Payment, deadline and lifecycle cases](../protocol/README.md#shared-behavior-cases) for Rust, Swift and Kotlin tests |

## Dependency direction

The table describes normal dependencies. A crate uses only crates above it for its normal build. The graph has no cycle. A crate declares a dependency in its `Cargo.toml` only when its code uses it, so the manifests show a part of this table.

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
| `pact-test-vectors` | None. Its integration tests use `pact-ffi` and `pact-trust` as development dependencies. |

Rules:

- The main apps link the `pact-ffi` library. No other crate in `crates/` has a normal dependency on `pact-ffi`. The optional `pact-trial` crate exposes a separate UniFFI namespace to Swift and Kotlin. The binding generator in `tools/packaging/uniffi-bindgen` also depends on `uniffi`.
- Keep the [test data](pact-test-vectors/src/lib.rs) out of release artifacts. Run `cargo test -p pact-test-vectors --locked` to exercise the [Rust consumers](pact-test-vectors/tests/compatibility.rs). The frozen protocol suite is still pending.
- The eight [provider interfaces](pact-crypto/src/provider.rs) are in `pact-crypto`. The caller supplies boot and elapsed time readings to [recipient key policy](pact-policy/src/lib.rs).
- A split into crates is not a security boundary (`docs/ARCHITECTURE.md` §4.1).

## Rules for code

- The workspace lints are in the root `Cargo.toml`. Each crate inherits them with `[lints] workspace = true`.
- Only `pact-ffi` permits hand-written unsafe operations. Each native slot copy has a local lint exception and a safety comment. Miri runs the Rust tests of the slot copies (`docs/STATIC-ANALYSIS.md` §3.6).
- Library code has no `unwrap`, `expect`, `panic!`, or indexing that can panic. Test code can use them.
- A new dependency needs the approval of the user and an exact version (`docs/INVARIANTS.md`, Conventions).

## Bindings

`tools/packaging/uniffi-bindgen` is the binding generator. It has the same `uniffi` version as `pact-ffi`. `tools/packaging/generate-bindings.sh` writes the generated Kotlin and Swift files into the two applications, and its `--check` mode fails when a committed file is not current.

`python3 tools/check.py --area rust --slow --list` prints the commands to build, test, and lint. The toolchain is in `tools/README.md`.
