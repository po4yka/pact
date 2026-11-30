# Pact

Pact verifies trusted contacts and confirms specific intents with signed, end-to-end encrypted requests and responses. The design is a Rust core with native iOS (SwiftUI) and Android (Compose) clients.

**Status:** specification stage. The repository contains documents only. No code and no build system exist yet.

## The specification leads

- `docs/CRYPTOGRAPHY.md` — read before you write code that hashes, signs, encrypts, derives keys, or encodes wire bytes.
- `docs/ARCHITECTURE.md` — read before you change components, the trust model, protocol flows, the state machine, storage, the FFI boundary, platform code, or the carriers.

The constructions in these documents are candidates, not a frozen wire format. When the code and the specification disagree, or the specification is silent, stop and ask the user. A change of behavior updates the specification in the same change.

`docs/ARCHITECTURE.md` §19 lists the decisions that are not final. When a task depends on one of them, ask the user for the decision.

## Invariants

Each line is a rule of the specification. The section reference gives the full text and the reason.

1. **Rust decides.** Each protocol and trust decision is in `crates/`. Swift and Kotlin show immutable models from Rust and call platform APIs. (ARCHITECTURE §4.2, §15)
2. **Both signatures.** A signed object is valid only with a valid ECDSA P-256 signature and a valid ML-DSA-87 signature. (CRYPTOGRAPHY §7)
3. **Fail closed.** An unknown profile, message type, or critical field, an RNG error, a provider error, or a timeout rejects the operation. The reaction to an error is a rejection, never a weaker algorithm, a software key, or a different library. (CRYPTOGRAPHY §3.6, §14.3)
4. **Profiles are pinned.** A change of an algorithm, a parameter, an encoding, or a domain separation label is a new profile. It needs a specification change and the approval of the user. (CRYPTOGRAPHY §3)
5. **Compose, do not invent.** Cryptographic primitives come from the selected libraries and platform providers. Code combines them only as CRYPTOGRAPHY.md specifies.
6. **Sign exact bytes.** The path is typed intent → deterministic CBOR → `ToBeSigned`. The application API has typed operations only. Signing providers are internal and operate only after a permitted state transition. (CRYPTOGRAPHY §5, §7; ARCHITECTURE §15.1)
7. **Commit, then release.** A result is durably committed before the UI shows it or the transport sends it. A redelivery sends the stored bytes. (ARCHITECTURE §9)
8. **Typed identifiers.** `RequestId`, `DeviceId`, `KeyBundleHash`, and `OperationId` are distinct types. (ARCHITECTURE §4.4)
9. **Limits first.** A parser enforces depth, count, and size limits before it allocates, and it rejects a non-canonical encoding. (CRYPTOGRAPHY §5)
10. **Secrets stay contained.** Secrets use dedicated types that are zeroized explicitly and have no `Debug`, `Display`, or log output. Randomness comes from the system CSPRNG through the entropy provider. A test RNG and test profiles compile only into test builds. (ARCHITECTURE §15.7; CRYPTOGRAPHY §14.4)
11. **Safe FFI.** Errors are typed. A panic stops at the boundary. No Rust lock is held during a native prompt. Rust checks the `OperationToken` again after each asynchronous return. (ARCHITECTURE §15.4, §15.6)
12. **New device, new keys.** Private keys are not copied, exported, or backed up. Sensitive state is excluded from each backup and transfer direction. (ARCHITECTURE §11, §13.4, §14.8)
13. **No backend.** Pact is two mobile applications. A change that adds a server, an account, a push service, or a required network endpoint needs a specification change and the approval of the user. (ARCHITECTURE §1.4, §16.1)

## Claims

User-facing text and documents state each verified fact separately: who answered, what was confirmed, how fresh the answer is, and how current the key data is (ARCHITECTURE §1.3, §16.5). A candidate construction is called a candidate.

Pact never claims absolute security. Text such as "unbreakable", "fraud is impossible", "the transfer is safe", or "quantum-proof" is a defect.

## Conventions

- **Language:** all files are in English: code, comments, documents, and commit messages.
- **License:** MPL-2.0 covers the whole repository, documents included. Each hand-written source file starts with `SPDX-License-Identifier: MPL-2.0` in the comment syntax of the language, for example `// SPDX-License-Identifier: MPL-2.0`.
- **Layout:** new directories use the names in ARCHITECTURE §4.5.
- **Dependencies:** ask the user before you add a dependency. Pin the exact version. A cryptographic dependency also needs the evaluation in CRYPTOGRAPHY §14.1.
- **`unsafe`:** it is limited to the FFI boundary. Each block has a `// SAFETY:` comment. Ask the user before you add `unsafe` in a different crate.
- **Specification text:** short declarative sentences in Simplified Technical English. `MUST`, `MUST NOT`, and `SHOULD` are requirement keywords.

## Rust skills

The Rust agent skills come from [po4yka/rust-skills](https://github.com/po4yka/rust-skills), release `v0.5.0` (commit `0d0b9462c8f51532253af6e20458d934b24c8bf7`). The repository does not copy them. `.claude/settings.json` registers the marketplace at that tag and enables all seven bundle plugins: `language`, `design`, `build`, `testing`, `concurrency`, `production`, and `ffi`.

- **Setup in Claude Code:** accept the workspace trust dialog, then install each bundle once. The settings do not install plugins:

  ```bash
  for b in language design build testing concurrency production ffi; do claude plugin install "rust-skills-$b@rust-skills" --scope project; done
  ```

- **Setup in Codex:** `codex plugin marketplace add po4yka/rust-skills --ref v0.5.0`, then `codex plugin add rust-skills-<bundle>@rust-skills` for each bundle.
- **Other agents:** read `skills/<name>/SKILL.md` in the upstream repository at the pinned tag.
- **Precedence:** the specification and the rules in this file override the advice of a skill. When a skill recommends a dependency, an `unsafe` block outside the FFI crate, a fallback, or a weaker check, follow this file. When the conflict is not clear, stop and ask the user.
- **Update:** a new tag is a dependency change. Ask the user, then change the `ref` in `.claude/settings.json`, the tag and the commit in this section, and the table below in one change.
- **Context budget:** the full catalog has 51 skills. A client with a 200K-token window can drop skill descriptions from its listing. The table below stays in context, so load the named skill by name. A contributor can disable a bundle in `.claude/settings.local.json`.

### Which skill to load

Find the symptom, then load the named skill before you change code. Load a skill only when your skill list names it. Otherwise continue without one. The rows are from `AGENTS.snippet.md` at the pinned tag.

| Symptom | Skill |
| --- | --- |
| A pasted rustc error: `E0382`, `E0499`, `E0282`, `does not live long enough` | rust-compiler-errors |
| A hang on a second `lock()` in a `match`; drop scope or temporary lifetime depends on syntax | rust-borrow-semantics |
| Match guard, partial move, binding mode, or match ergonomics surprise | rust-pattern-semantics |
| `is invariant over the parameter`, `borrowed for 'static` | rust-variance |
| Callback bound rejects `\|o\| &o.field`, a closure stored in a struct | rust-callback-bounds |
| A hand-written `Iterator` or `IntoIterator` | rust-iterator-impl |
| `HashMap<TypeId, _>` with borrowed values, `dyn Any`, `downcast_ref` | rust-type-erasure |
| `macro_rules!`, a derive, `cargo expand` | rust-macros |
| Method ambiguity, autoderef, UFCS, `E0034`, blanket-impl overlap, pub API shape | rust-discipline |
| Module file layout, `unreachable_pub`, `lib.rs` re-exports | rust-code-style |
| New workspace crate, layering violation, crate dependency cycle | rust-crate-architecture |
| Red clippy, `cargo fmt`, or `cargo doc` gate | rust-lints |
| `clap`, stdout and exit-code contract, Ctrl-C, shell completions | rust-cli |
| "`?` couldn't convert the error", `.context` not found, a thiserror or anyhow error type, an error chain or source | rust-error-handling |
| `--locked` failure, feature unification, `Cargo.lock`, cargo-nextest | cargo-workflows |
| SemVer bump, `cargo publish`, trusted publishing, a yank | rust-crate-release |
| `build.rs`, `pkg-config`, undefined symbol, DLL not found | rust-native-linking |
| `DeserializeOwned`, JSON map key, large integer, `rename_all` | rust-serde |
| `RUSTSEC` advisory, `cargo-deny`, a new unvetted dependency | rust-security |
| 16 KiB page alignment, Android AAR or Prefab, NDK flags | rust-android-build |
| `IPHONEOS_DEPLOYMENT_TARGET`, XCFramework, SwiftPM | rust-ios-build |
| `wasm32-unknown-unknown`, WASI (including `wasm32-wasip3`), `wasm-bindgen`, Wasm size | rust-wasm |
| `no_std`, `memory.x`, interrupts, Embassy, RTIC, `defmt` | rust-embedded-no-std |
| Cross-compiling to another Linux target, a musl static binary, ``version `GLIBC_2.xx' not found`` | rust-cross-compilation |
| Reproduce a bug as a failing test, or refactor under a safety net | rust-tdd |
| loom, proptest, cargo-fuzz, cargo-mutants | rust-test-tools |
| Miri, ThreadSanitizer, HWASan, or MTE report | rust-sanitizers-miri |
| `catch_unwind`, unwind vs abort, a panic at an FFI boundary | rust-panic-safety |
| Port a C, Python, Go, or JavaScript module to Rust; output must not change | rust-port |
| Review a pull request, a file, or a crate; write findings worst first | rust-review |
| `Ordering::Relaxed` vs `SeqCst`, fences, `static mut`, `OnceLock`, `thread_local!` | memory-model |
| Guard or `RefCell` borrow across `.await`, `select!` side effects, shutdown hang | rust-async-internals |
| `SAFETY` comment, `MaybeUninit`, provenance, `repr(packed)`, `unsafe impl Send` | rust-unsafe |
| Custom allocator, per-collection allocator, allocation failure, allocator contract | rust-allocators |
| `Pin<&mut Self>`, `PhantomPinned`, `#[pin]` projection | rust-pin-projection |
| `cannot be sent between threads safely`, `MutexGuard` is not `Send` | rust-send-sync |
| Every handler in an event loop needs `&mut` to one state | rust-event-loop-state |
| No profile yet: flamegraph, simpleperf, `cargo-bloat` | rust-performance |
| Profile names the hot spot: allocations, type size, hasher | rust-hot-path |
| `Cow<str>`, clone cost at an API boundary, an allocation on input that comes back unchanged | rust-copy-on-write |
| Tombstone, stripped backtrace, `addr2line` | rust-debugging |
| `SetLoggerError`, a silent `tracing` subscriber, metrics | rust-observability |
| HTTP timeout, retries, TLS verification, body limits | rust-networking |
| Pool exhaustion, transaction rollback, migration order | rust-database |
| `UnsatisfiedLinkError`, `AttachCurrentThread`, `FindClass` | rust-jni |
| Swift over a C ABI: garbage string, abort at an export, opaque handle, `@MainActor` callback | rust-swift-ffi |
| `uniffi::export` error, `UnexpectedUniFFICallbackError`, Record vs Object | uniffi-boundary |
| UniFFI checksum mismatch, `RustBuffer` error, binding version skew | uniffi-packaging-versioning |
| `Activity` lifecycle, `ViewModel.onCleared`, callback release race | ffi-error-progress-cancel |
| `cxx::bridge`: `error[cxxbridge]`, an undefined `cxxbridge1` symbol, `std::terminate` after a C++ throw | rust-cxx |
| A PyO3 extension fails to import (`PyInit_`), link in `cargo test`, or install as a maturin wheel | rust-pyo3 |

## Verification

- No build, test, or lint commands exist yet. The change that adds the build system also records its commands in this section.
- A change of protocol, codec, or cryptographic code includes positive and negative test vectors (CRYPTOGRAPHY §15).
- A change of a document keeps each relative link and section anchor valid. The two specification documents refer to each other by section number.
