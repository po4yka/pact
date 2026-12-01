<!-- SPDX-License-Identifier: MPL-2.0 -->

# Rust core

The crates of this directory are the Rust core of Pact. `docs/ARCHITECTURE.md` §4.4 gives the responsibility of each crate. The workspace root is the repository root.

## Status

The crates are a skeleton. No crate implements a part of the protocol, and no crate does a cryptographic operation. The secure storage of secrets crosses the FFI to the Keychain and Keystore adapters. A crate that has no code yet has only a crate-level description.

| Crate | Content at this time |
| --- | --- |
| `pact-types` | The identifier types, the counters, `OperationToken`, the time types, the profile list, and the error categories |
| `pact-crypto` | The native provider interfaces of `docs/ARCHITECTURE.md` §15.2, the fail-closed provider, the secret buffer type `SecretBytes`, and the checked operations of the secure storage |
| `pact-ffi` | The UniFFI boundary with two exported calls, `core_info` and `probe_secure_storage`, the foreign trait `SecureStorageProvider`, the typed error, and the panic boundary |
| `pact-codec`, `pact-policy`, `pact-protocol`, `pact-trust`, `pact-vault`, `pact-transport`, `pact-test-vectors` | A description only |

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
| `pact-ffi` | `pact-protocol` and each crate above |
| `pact-test-vectors` | `pact-types`, `pact-codec` |

Rules:

- `pact-ffi` is the only crate that Swift and Kotlin call. No other crate in `crates/` depends on `pact-ffi` or on `uniffi`. The binding generator in `tools/packaging/uniffi-bindgen` also depends on `uniffi`.
- `pact-test-vectors` is a development dependency of each crate except `pact-types` and `pact-codec`. It is not a dependency of a release build. `pact-types` and `pact-codec` do not depend on it: a cycle through a development dependency compiles a crate two times, and the two copies of a type do not match.
- The eight provider interfaces are in `pact-crypto`, because `docs/ARCHITECTURE.md` §4.4 gives the provider interfaces to this crate. `pact-policy` gets the clock from there.
- A split into crates is not a security boundary (`docs/ARCHITECTURE.md` §4.1).

## Rules for code

- The workspace lints are in the root `Cargo.toml`. Each crate inherits them with `[lints] workspace = true`.
- `unsafe_code` is `forbid` in each crate. No crate has hand-written `unsafe`. If `pact-ffi` needs `unsafe` later, the exception is for that crate only, and each block has a `// SAFETY:` comment (`AGENTS.md`, Conventions).
- Library code has no `unwrap`, `expect`, `panic!`, or indexing that can panic. Test code can use them.
- A new dependency needs the approval of the user and an exact version (`AGENTS.md`, Conventions).

## Bindings

`tools/packaging/uniffi-bindgen` is the binding generator. It has the same `uniffi` version as `pact-ffi`. `tools/packaging/generate-bindings.sh` writes the generated Kotlin and Swift files into the two applications, and its `--check` mode fails when a committed file is not current.

The commands to build, test, and lint are in `AGENTS.md`, section "Verification".
