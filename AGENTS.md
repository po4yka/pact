# Pact

Pact verifies trusted contacts and confirms specific intents with signed, end-to-end encrypted requests and responses. The design is a Rust core with native iOS (SwiftUI) and Android (Compose) clients.

**Status:** foundation stage. The native applications use the Rust vault for local encrypted storage. The local vault provider is selected. Signature and capsule processing and the protocol freeze remain open.

## The specification leads

- `docs/CRYPTOGRAPHY.md` — read before you write code that hashes, signs, encrypts, derives keys, or encodes wire bytes.
- `docs/ARCHITECTURE.md` — read before you change components, the trust model, protocol flows, the state machine, storage, the FFI boundary, platform code, or the carriers.
- `docs/PLATFORM-STACK.md` — read before you add a dependency, a build tool, or a framework to the iOS or Android application, or change the module structure.
- `docs/STATIC-ANALYSIS.md` — read before you add or change a formatter, a lint, a static analyzer, a suppression, or a CI job.
- `docs/DESIGN.md` — read before you add or change a screen, a shared UI component, a color, a status label, or user-facing text.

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

## Agent skills

The repository pins eight sources of agent skills. It does not copy their files: each source keeps its own license (BSD-3-Clause, CC-BY-SA-4.0, Apache-2.0, MIT), and the MPL-2.0 scope of this repository does not change. `.claude/settings.json` registers each marketplace at a pinned version with `autoUpdate` off and enables the plugins below.

| Marketplace | Source and pin | Enabled plugins |
| --- | --- | --- |
| `rust-skills` | [po4yka/rust-skills](https://github.com/po4yka/rust-skills), tag `v0.5.0` (commit `0d0b9462c8f51532253af6e20458d934b24c8bf7`) | The seven bundles: `rust-skills-language`, `-design`, `-build`, `-testing`, `-concurrency`, `-production`, `-ffi` |
| `trailofbits` | [trailofbits/skills](https://github.com/trailofbits/skills), commit `149d7b21f4067765b82e67029730b42d228ef4b4` (the repository has no tags) | `spec-to-code-compliance`, `constant-time-analysis`, `zeroize-audit`, `sharp-edges`, `property-based-testing`, `differential-review`, `rust-review` |
| `android-skills` | [android/skills](https://github.com/android/skills), tag `v1.0.24` (commit `7f7b21730a605d112ca9f79b6e40105ce7b670ee`) | `android-skills` (one plugin, 42 skills) |
| `appllama-skills` | The local catalog [.claude/marketplaces/appllama-skills](.claude/marketplaces/appllama-skills/.claude-plugin/marketplace.json). It pins [Appllama/appllama-skills](https://github.com/Appllama/appllama-skills) to commit `7682d2c38224e35366029dfac57e22d64d17f9f8`, because that repository has no marketplace file and no tags | `appllama` |
| `swift-concurrency-agent-skill` | [AvdLee/Swift-Concurrency-Agent-Skill](https://github.com/AvdLee/Swift-Concurrency-Agent-Skill), tag `2.3.1` (commit `3b1580d8398e0b5408b3bf0bada0e941a1cfc642`) | `swift-concurrency` |
| `swiftui-expert-skill` | [AvdLee/SwiftUI-Agent-Skill](https://github.com/AvdLee/SwiftUI-Agent-Skill), tag `5.3.0` (commit `62bd760f005093d1e2e4de5db156e456a5f96400`) | `swiftui-expert` |
| `swift-testing-agent-skill` | [AvdLee/Swift-Testing-Agent-Skill](https://github.com/AvdLee/Swift-Testing-Agent-Skill), tag `1.2.0` (commit `798e9b1a2bcac164d4f0c781908199e754f0bab6`) | `swift-testing-expert` |
| `chrisbanes-kotlin-compose` | The local catalog [.claude/marketplaces/chrisbanes-kotlin-compose](.claude/marketplaces/chrisbanes-kotlin-compose/.claude-plugin/marketplace.json). It pins the `skills/` directory of [chrisbanes/skills](https://github.com/chrisbanes/skills), tag `2026.11.28` (commit `47a65a24cd3c7859087cb26041bc43e91cb2cd67`), and enables nine Kotlin and Compose skills. The generic workflow skills of that repository are not enabled | `chrisbanes-kotlin-compose` |

- **Setup in Claude Code:** accept the workspace trust dialog, then install the plugins once. The settings do not install plugins:

  ```bash
  for p in rust-skills-{language,design,build,testing,concurrency,production,ffi}@rust-skills {spec-to-code-compliance,constant-time-analysis,zeroize-audit,sharp-edges,property-based-testing,differential-review,rust-review}@trailofbits android-skills@android-skills appllama@appllama-skills swift-concurrency@swift-concurrency-agent-skill swiftui-expert@swiftui-expert-skill swift-testing-expert@swift-testing-agent-skill chrisbanes-kotlin-compose@chrisbanes-kotlin-compose; do claude plugin install "$p" --scope project; done
  ```

- **Name collision:** Claude Code keeps one marketplace for each name for each user. If your user settings declare a marketplace of the table above with a different source or ref, the project entry is refused. Make the user entry equal to the project entry, or remove it.
- **Setup in Codex:** `codex plugin marketplace add <owner>/<repo> --ref <pin>` for each GitHub source in the table, then `codex plugin add <plugin>@<marketplace>` for each plugin. The local catalogs are for Claude Code only. For a source of a local catalog, read the `SKILL.md` files of the skills that the catalog enables, at the pinned commit; do not add the whole upstream repository.
- **Other agents:** read `SKILL.md` of each enabled skill in the upstream repository at the pinned commit.
- **Precedence:** the specification and the rules in this file override the advice of a skill. When a skill recommends a dependency, an `unsafe` block outside the FFI crate, a fallback, a weaker check, a server, or a backup of keys, follow this file. When the conflict is not clear, stop and ask the user.
- **Known conflicts:**
  - `android-skills:restore-credentials` restores credentials on a new device. Invariant 12 forbids this for Pact keys.
  - `appllama:appllama-app-design-skill` writes Expo and React Native code. Pact uses SwiftUI and Jetpack Compose. Use the Appllama skills for design research only.
  - `swiftui-expert:swiftui-expert-skill` keeps persistent values in `@AppStorage`, `UserDefaults`, `@SceneStorage`, or SwiftData `@Query`. Pact does not use `UserDefaults`, `@AppStorage`, or SwiftData, because the Rust vault owns the state. No path goes into `@SceneStorage` (PLATFORM-STACK §4.5, §5; STATIC-ANALYSIS §5.4).
  - `swift-concurrency:swift-concurrency` gives Core Data advice, shows `ObservableObject` and `@Published` models, adds the `swift-async-algorithms` package with a version range, and accepts `@preconcurrency` or `@unchecked Sendable` with a documented invariant. Pact excludes Core Data. New code does not use Combine, and models use `@Observable`. A new package needs the approval of the user and an exact pin. For the generated UniFFI types, use the hand-written `Sendable` wrapper in `PactCoreFFI` (PLATFORM-STACK §1 rule 2, §2, §4.3, §5).
  - `chrisbanes-kotlin-compose:compose-animations` uses Navigation Compose transitions for destination changes. Navigation Compose is Navigation 2, which Pact excludes. Use the transitions of the Navigation 3 `NavDisplay` (PLATFORM-STACK §3.5, §5).
  - `chrisbanes-kotlin-compose:compose-state-and-effects` and `swift-concurrency:swift-concurrency` name analytics as a side effect or call it in examples. Pact has no analytics (PLATFORM-STACK §1 rule 4).
- **Appllama MCP server:** the `appllama` plugin starts the remote MCP server `mcp.appllama.io`. It is a development tool, not a product endpoint, so invariant 13 does not apply. Each call spends a credit of the Appllama account of the contributor. A contributor without an account can disable the server with `/mcp`.
- **Two `rust-review` skills:** `rust-skills-testing:rust-review` writes a general review report. `rust-review:rust-review` from Trail of Bits does a security review of `unsafe`, FFI, panics, and concurrency. Use the full name.
- **Update:** a new pin is a dependency change. Ask the user, then change the pin in `.claude/settings.json` (or in the local catalog), in the table above, and in the table below in one change.
- **Context budget:** the enabled plugins have more than 100 skills. A client can drop skill descriptions from its listing. The table below stays in context, so load the named skill by its full name.

### Which skill to load

Find the symptom, then load the named skill before you change code. Load a skill only when your skill list names it. Otherwise continue without one. The rows of the `rust-skills` part are from `AGENTS.snippet.md` at the pinned tag.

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
| A requirement of `docs/ARCHITECTURE.md` or `docs/CRYPTOGRAPHY.md` against the code: holds, contradicted, absent, or undocumented behavior | spec-to-code-compliance |
| A branch, a division, an index, or a comparison that depends on a secret; a constant-time question | constant-time-analysis |
| A key, a nonce, or another secret that must be zeroized, also after compiler optimization | zeroize-audit |
| An API or a configuration that is easy to misuse; secure defaults of a crate or an FFI surface | sharp-edges |
| A property test: codec round trip, canonical encoding, parser invariants (proptest) | property-based-testing |
| A security review of a diff or a pull request, with blast radius | differential-review |
| A security review of Rust `unsafe`, FFI, panic paths, or concurrency | rust-review:rust-review |
| JNI security on Android: exported natives, input from Java, library loading | android-skills:android-jni-security |
| An exported Activity, an intent, a `PendingIntent`, or a deep link | android-skills:android-intent-security |
| An Android permission, a runtime permission request, or a permission audit | android-skills:android-permissions-security |
| Edge-to-edge layout and insets in Compose | android-skills:edge-to-edge |
| Navigation 3 in Compose | android-skills:navigation-3 |
| Android test infrastructure: libraries and harnesses for unit, instrumented, and Compose UI tests | android-skills:testing-setup |
| R8 or ProGuard rules, shrink results, a missing class after minification | android-skills:r8-analyzer |
| An ANR, a profile of an Android app, Compose performance | android-skills:anr-audit-and-fix, android-skills:android-profiler, android-skills:jetpack-compose-performance |
| Kotlin coroutine scope, cancellation, `StateFlow`, `SharedFlow`, `stateIn`, a one-shot event, the dispatcher of the UniFFI `suspend` calls | chrisbanes-kotlin-compose:kotlin-concurrency-and-flow |
| Kotlin `when`, sealed exhaustiveness, smart casts, the mapping of typed UniFFI errors | chrisbanes-kotlin-compose:kotlin-control-flow |
| Kotlin function ownership, extension or member functions, value classes, data classes | chrisbanes-kotlin-compose:kotlin-api-design |
| Compose state ownership, hoisting, `remember`, `LaunchedEffect`, `DisposableEffect`, Flow collection in a composable | chrisbanes-kotlin-compose:compose-state-and-effects |
| A Compose UI test case: semantics assertions, a Roborazzi screenshot, focus and keyboard input, interaction state | chrisbanes-kotlin-compose:compose-ui-testing-patterns |
| Compose stability, skippability, an unstable parameter, a frame-rate state read | chrisbanes-kotlin-compose:compose-performance |
| A reusable composable: the `modifier` parameter, slots, optional content | chrisbanes-kotlin-compose:compose-component-design |
| A Compose animation API: `AnimatedVisibility`, `animate*AsState`, `updateTransition`, `AnimatedContent` | chrisbanes-kotlin-compose:compose-animations |
| Compose focus: `FocusRequester`, `focusProperties`, key events, hardware keyboard navigation | chrisbanes-kotlin-compose:compose-focus-navigation |
| Swift 6 concurrency: `Sendable`, actor isolation, `@MainActor`, a data-race diagnostic, `Task`, `AsyncStream`, the async wrapper over the UniFFI bindings | swift-concurrency:swift-concurrency |
| SwiftUI: a view, `@Observable` state, the `@State` macro, environment injection, `NavigationStack`, Liquid Glass, a SwiftUI review | swiftui-expert:swiftui-expert-skill |
| Swift Testing: `@Test`, `#expect`, `#require`, parameterized tests for the vectors, traits, XCTest coexistence | swift-testing-expert:swift-testing-expert |
| Research of screens, flows, and UI patterns of real mobile apps (Appllama MCP) | appllama:appllama-usage |

## Agent hooks and subagents

`.claude/settings.json` registers two hooks. Their scripts are in `.claude/hooks/` and use the Python standard library only (Python 3.9 or later).

- **Protected paths** (`protected_paths.py`, PreToolUse on Edit, Write, MultiEdit, NotebookEdit, and Bash): an agent change under `protocol/vectors/` or `protocol/profiles/` asks the user to approve it (CRYPTOGRAPHY §3 and §15, invariant 4). The same rule applies in a linked worktree under `.claude/worktrees/`. The hook compares the full path without case, after it resolves `..` and symbolic links. A Bash command that names a protected path also asks, because the hook cannot prove that the command only reads. A tool call that the hook cannot read also asks. In a non-interactive run (`claude -p`) there is no prompt, so the call is refused.
- **Limits of the protected-path hook:** it stops agent mistakes; it is not a security boundary. A person who edits these files directly is not affected. If `python3` is missing, the hook fails and Claude Code continues the call. The behavior in the `bypassPermissions` mode is not verified.
- **Subagent log** (`subagent_stop_log.py`, SubagentStop): it writes one line for each finished subagent to `.claude/logs/subagent-stop.log`, which git ignores. It adds a WARNING line when an auditor below finishes without a `Verdict:` line. It never blocks and never writes the message text. Set `PACT_SUBAGENT_LOG=off` to disable it.

`.claude/agents/` has five auditors. They have no Edit or Write tool. They have Bash for `git diff` and checks, so only their prompts stop them from writing. Each one cites the invariants and sections that it checks, preloads its skills, reports findings worst first with `file:line`, lists the checks that it could not run, and ends with `Verdict: pass`, `Verdict: findings`, or `Verdict: blocked`. When the code it audits does not exist, it says so; `privacy-reviewer` then reviews the documents and configuration in the change.

| Subagent | Use it when a change touches | Checks |
| --- | --- | --- |
| `unsafe-auditor` | `unsafe`, raw pointers, `extern "C"`, `unsafe impl Send/Sync` | `unsafe` only in `pact-ffi`, `#![forbid(unsafe_code)]` elsewhere, true SAFETY comments; the Miri job of STATIC-ANALYSIS §3.6 (in `pact-ffi`, it covers only the Rust tests of `storage::transfer`) |
| `ffi-boundary-auditor` | `crates/pact-ffi`, UniFFI exports or callbacks, native provider adapters | Invariants 1, 3, 6, 8, 10, 11; ARCHITECTURE §15 |
| `layer-auditor` | A crate, a module, a dependency edge, or logic that moves between Rust and Swift/Kotlin | Invariants 1, 8, 13; ARCHITECTURE §4; PLATFORM-STACK §3.7 and §4.2; STATIC-ANALYSIS §4.6. A crate edge that the specification does not decide is a question to the user |
| `privacy-reviewer` | Storage, backup, logging, networking, permissions, entitlements, manifests, a dependency | Invariants 10, 12, 13; the Claims rules; ARCHITECTURE §13.4, §14.8, §16 |
| `vector-reviewer` | `protocol/vectors/`, `protocol/profiles/`, `crates/pact-test-vectors/` | CRYPTOGRAPHY §15 coverage, provenance, a profile change with a specification change |

An auditor does not replace the independent review of a change. It gives evidence for one area.

### Codex

`.codex/hooks.json` registers the same two scripts for Codex, and `.codex/agents/` has the same five auditors. The statements below are verified against the source of Codex CLI 0.172.0 (tag `rust-v0.172.0`) and its `hooks/list` and `debug prompt-input` output. No live Codex run was made.

- **Protected paths** (PreToolUse, matcher `apply_patch|Bash`): the hook command finds the repository with `git rev-parse --show-toplevel` and runs `protected_paths.py --codex`. The script reads each path in the apply_patch text (`*** Add File:`, `*** Update File:`, `*** Delete File:`, `*** Move to:`) and the Bash command text. Codex sends the working directory of a shell call as `cwd`, so the script also refuses a Bash call that runs in a protected folder. In Codex mode, the project root is the location of the script, and `CLAUDE_PROJECT_DIR` is ignored. When that root is a linked worktree, the protected paths of the main checkout also count.
- **Deny, not ask:** Codex 0.172.0 does not support the `ask` decision in a PreToolUse hook. It marks the hook as failed and runs the tool call. Thus the hook returns `deny` in Codex. To approve a change of a protected path, make the change yourself, or turn the hook off in `/hooks` for that change and turn it on again after it. Codex has no file-read tool, so an agent reads files through the shell. Thus the hook also refuses a read command that names a protected path. Use `git diff` or `git show` without a path argument.
- **Hook trust:** Codex runs a project hook only after the user trusts it. Codex asks at startup, or you can use `/hooks`. The trust is stored in your `~/.codex/config.toml` and is a hash of the command, the matcher, and the timeout. A change of the scripts does not need new trust. A change of a command, a matcher, or a timeout in `.codex/hooks.json` does. `codex exec` has no review prompt, so an untrusted hook does not run there. Do not use `--dangerously-bypass-hook-trust` to get around this.
- **Linked worktrees:** in a linked git worktree, Codex reads the hooks from `.codex/` of the main checkout, not from the worktree. The hook command then runs the scripts of the worktree. Thus the hooks work in a worktree only when the main checkout has `.codex/hooks.json`. If the script of the worktree has no Codex mode (an older branch), the hook command refuses each `apply_patch` and Bash call. Merge `main` into that branch outside Codex, or turn the hook off in `/hooks`.
- **Limits:** a missing script stops the tool call (exit code 2). A missing `python3`, a hook timeout (10 seconds), or other hook failure lets the tool call continue. Codex does not run the hook for input that the agent types into a running shell (`write_stdin`), so a protected path that the agent types there is not checked. A Bash call that names a protected file by a shorter relative path from a parent folder (for example `rm vectors/a.json` in `protocol/`) is not refused. The hook stops agent mistakes; it is not a security boundary.
- **Subagent log:** Codex has a SubagentStop event. Its payload gives `agent_type` (the role name) and `last_assistant_message`, so `subagent_stop_log.py` runs without a change. It writes to `.claude/logs/subagent-stop.log` of the checkout that has the script, or of `CLAUDE_PROJECT_DIR` when that variable is set (for example when Codex starts from a Claude Code shell). When Codex sends no `last_assistant_message`, the script cannot read the Codex transcript format, so it can write a WARNING line for an auditor that gave a verdict.
- **Auditors:** `.claude/hooks/codex_agents.py` generates each `.codex/agents/<name>.toml` from `.claude/agents/<name>.md`. Do not edit a TOML file. Edit the Markdown file, then run `python3 .claude/hooks/codex_agents.py`. The hook tests fail when a TOML file is not current. The differences from Claude Code are as follows:
  - The description of a Codex role does not say "it has no Edit or Write tool", because that is false in Codex.
  - Codex 0.172.0 ignores `sandbox_mode` in a role file. The subagent keeps the sandbox of the parent session and has the apply_patch tool. Only the instructions stop it from writing.
  - A Codex role cannot preload a skill. The first line of the instructions names the skills to load.
  - Codex has no tool list and no turn limit for a role.

## Verification

Run the checks of each part that a change touches. `docs/STATIC-ANALYSIS.md` §7 lists the checks that CI runs. Run a command from the repository root, unless its table gives a different directory. Report each command with its exit code.

### Rust core

| Check | Command |
| --- | --- |
| Format | `cargo fmt --all --check` |
| Lint | `cargo clippy --workspace --all-targets --all-features --locked -- -D warnings` |
| Lint without the default features | `cargo clippy --workspace --all-targets --no-default-features --locked -- -D warnings` |
| Documentation | `RUSTDOCFLAGS="-D warnings" cargo doc --workspace --no-deps --locked` |
| Test | `cargo test --workspace --locked` |
| The committed bindings are current | `tools/packaging/generate-bindings.sh --check` |
| Advisories, licenses, bans, and sources | `cargo deny --locked check` |
| Audit records | `cargo vet --locked` |
| Unused dependencies | `cargo shear` |
| No test feature in the release build | `python3 tools/check_release_features.py` |
| Miri (pinned nightly) | `cargo +nightly-2026-11-28 miri test --locked -p pact-types -p pact-codec -p pact-crypto -p pact-protocol -p pact-policy` |
| Miri on the slot ABI of `pact-ffi` (pinned nightly) | `cargo +nightly-2026-11-28 miri test --locked -p pact-ffi --lib storage::transfer` |
| Fuzz smoke run (pinned nightly) | `tools/fuzz.sh 30` |

- `cargo fmt --all` formats the sources. `tools/packaging/generate-bindings.sh --write` regenerates the Kotlin and Swift bindings after a change of `crates/pact-ffi`. Commit the generated files with the Rust change.
- The supply-chain tools are cargo-deny 0.22.2, cargo-vet 0.10.3, cargo-shear 1.14.1, and cargo-fuzz 0.13.2. Install each one with `cargo install --locked --version <version>`. Miri and cargo-fuzz use `nightly-2026-11-28` with the `miri` and `rust-src` components (`docs/STATIC-ANALYSIS.md` §3.6). A change of this pin changes `.github/workflows/rust.yml`, `.github/workflows/scheduled.yml`, `tools/fuzz.sh`, this file, and `docs/STATIC-ANALYSIS.md` §3.6 together. Ask the user before you install a tool.
- `deny.toml` has the policy of `cargo deny`. An advisory exception names the advisory, the reason, and the end date, and needs the approval of the user. `supply-chain/` has the records of `cargo vet`: a new or updated crate needs an audit (`cargo vet certify`) or an approved exemption.
- A Cargo feature whose name starts with `test-` is a test feature, and it MUST NOT be enabled in the dependency graph of `pact-ffi`.
- `tools/fuzz.sh` runs each target of `fuzz/`: the local vault CBOR target, the decoder of the candidate request payload, the decoder of the candidate signed request, and the Android confirmation map. A missing fuzz project or target fails the check.
- `rust-toolchain.toml` pins the toolchain, and `Cargo.lock` pins each crate. The scripts in `tools/packaging/` and the Gradle task use their own target directories, so a `CARGO_TARGET_DIR` of the environment does not change their results.

### Android application

Run these commands in `apps/android`. They need JDK 21, the Android SDK with platform 37 and NDK `30.0.16248370`, and `cargo-ndk` 4.1.2.

| Check | Command |
| --- | --- |
| Debug build, with the Rust libraries and the 16 KB alignment check | `./gradlew --warning-mode=fail :app:assembleDebug` |
| Release build with R8 and the App Bundle, with the same alignment check | `./gradlew --warning-mode=fail :app:assembleRelease :app:bundleRelease` |
| Unit tests | `./gradlew --warning-mode=fail testDebugUnitTest` |
| Screenshot tests | `./gradlew --warning-mode=fail verifyRoborazziDebug` |
| Android Lint with the Compose checks, for each module from `:app` | `./gradlew --warning-mode=fail :app:lintRelease` |
| Module rules | `./gradlew --warning-mode=fail checkModuleRules` |
| Format | `./gradlew -Ppact.ktfmt=true ktfmtCheck` |
| Tests of the build logic | `./gradlew -p build-logic --warning-mode=fail test` |
| detekt 2.0.0-alpha.7 with type resolution (advisory) | `./gradlew -Ppact.detekt=true detektMain detektTest` |

- The Kotlin compiler treats warnings as errors (`docs/STATIC-ANALYSIS.md` §4.2). `lint.xml` lists the disabled Lint checks with their reasons.
- The ktfmt plugin is applied only with `-Ppact.ktfmt=true`, because it calls a deprecated Gradle API (`docs/STATIC-ANALYSIS.md` §4.4). `./gradlew -Ppact.ktfmt=true ktfmtFormat` formats the Kotlin sources, the Gradle scripts of each project, and `build-logic/convention`. `./gradlew recordRoborazziDebug` records the screenshots again after an intended change of the UI.
- `:core:ffi:cargoNdkBuild` calls `cargo ndk` for `arm64-v8a` and `x86_64`, and it rejects a cargo-ndk version that is not the pinned one. `:app:verifyDebugPageAlignment` and `:app:verifyReleasePageAlignment` run after each task that packages an APK. They check each `.so` file in the APK, including the files of JNA, and they require `libpact_ffi.so` for each ABI. `:app:verifyDebugBundlePageAlignment` and `:app:verifyReleaseBundlePageAlignment` run after each `bundle<Variant>` task. bundletool 1.18.3 makes the APKs of the App Bundle with the `aapt2` of AGP, and the task checks each `.so` file in them. The task fails if the plugin classpath has a bundletool version that is not the version of the catalog. Together, these APKs must have `libpact_ffi.so` for each ABI. The reports are in `app/build/reports/page-alignment/`.
- `:app:verifyDebugMemtagMode`, `:app:verifyReleaseMemtagMode`, `:app:verifyDebugExportedActivities`, and `:app:verifyReleaseExportedActivities` run before `package<Variant>`, `bundle<Variant>`, and `assemble<Variant>`. They require `android:memtagMode="sync"` and exactly one exported activity in the merged manifest (`docs/STATIC-ANALYSIS.md` §4.7). The reports are `app/build/reports/memtag-mode/` and `app/build/reports/exported-activities/`.
- detekt is advisory and runs only with `-Ppact.detekt=true` (`docs/STATIC-ANALYSIS.md` §4.5). Without the property, `build-logic` does not compile the plugin `pact.detekt` and the detekt plugin is not on the classpath. `config/detekt/detekt.yml` has the limits of `docs/STATIC-ANALYSIS.md` §8.1. The findings do not fail the build. Read the report, and fix a new finding of a size or complexity limit, or add a suppression with a reason (`docs/STATIC-ANALYSIS.md` §8.3). `build/reports/detekt/detekt.sarif` is the merged SARIF report.
- The screenshots cover the light theme, the dark theme, a font scale of 2, and an expanded window. Robolectric downloads its Android runtime JAR files when a test runs: Gradle dependency verification does not cover this download.
- `gradle/verification-metadata.xml` has the SHA-256 checksum of each artifact and the trusted PGP keys; `gradle/verification-keyring.keys` has the keys. The key servers did not give some of the signing keys, so the artifacts of those keys are checked by checksum only. `build-logic/gradle/` has the same files for the build of `build-logic` alone (`./gradlew -p build-logic test`).
- After an approved dependency change, update the metadata in two steps, because `--write-verification-metadata` in the root build does not record the artifacts that the included build `build-logic` resolves:
  1. `./gradlew -p build-logic -Ppact.detekt=true --write-verification-metadata pgp,sha256 --export-keys build`
  2. `./gradlew -Ppact.detekt=true --write-verification-metadata pgp,sha256 --export-keys` with the tasks of this table, then copy the new entries of `build-logic/gradle/verification-metadata.xml` into `gradle/verification-metadata.xml`.

  `-Ppact.detekt=true` makes Gradle resolve the detekt artifacts too. Gradle writes `"/>` and `"` in the XML declaration; the committed root file uses ` />` and `'`, so change the root file back to that form before you review the diff.

  Delete the `verification-keyring.gpg` files (the build reads the armored `.keys` files) and review the diff.

  CI runs on Linux. Its Gradle home is empty when no cache entry exists. A local run does not record two kinds of entries that CI needs: the Linux variant of a platform-specific artifact (for example `aapt2-<version>-linux.jar`, where macOS resolves the `osx` variant), and the metadata of a version that conflict resolution replaces, when the local Gradle home already has it in its cache. Add such an entry with the SHA-256 of the file from its repository, and let CI confirm it.

### iOS application

These commands need Xcode 27.2. The simulator name is an example: use an installed iOS 27 simulator.

| Check | Command |
| --- | --- |
| The XCFramework of the Rust core, with the check of the Clang module name | `tools/packaging/build-xcframework.sh` |
| Simulator build, warnings as errors | `xcodebuild build -project apps/ios/Pact.xcodeproj -scheme Pact -destination 'platform=iOS Simulator,name=iPhone 18 Pro Max'` |
| Tests on the simulator: the unit tests and the UI tests of the application, and the tests of each Swift package, with the snapshot tests of `PactAbout` and `PactDesign` | `apps/ios/test.sh` |
| Format and the `swift format` lint rules | `apps/ios/format.sh --check` |
| SwiftLint 0.65.1 | `apps/ios/lint.sh` |
| SwiftLint analyzer rules, with the compiler log of a clean build | `apps/ios/analyze.sh` |
| The VoiceOver UI test (CI does not run it) | `apps/ios/voiceover.sh` |
| Tests with Address Sanitizer | `apps/ios/sanitize.sh address` |
| Tests with Thread Sanitizer | `apps/ios/sanitize.sh thread` |
| Enhanced Security: the entitlements, the build settings, and a Release build for a device | `apps/ios/check-enhanced-security.sh` |

- Run `tools/packaging/build-xcframework.sh` before the first Xcode build and after each change of `crates/`. The XCFramework is a build output and is not in the repository.
- `apps/ios/format.sh --write` formats the Swift sources.
- `apps/ios/lint.sh` gets SwiftLint from the package `apps/ios/Tools`. The first run downloads the pinned SwiftLint binary.
- The generated UniFFI target is the only source of compiler warnings: its memory safety warnings stay warnings (`docs/STATIC-ANALYSIS.md` §5.2).
- `apps/ios/test.sh` uses the simulator of the environment variable `PACT_IOS_DESTINATION`. The scheme `Pact` tests the application with the test plan `apps/ios/Pact.xctestplan`: the targets `PactTests` and `PactUITests`. `test.sh` runs its configuration `Default`. The script runs the tests of each package from the directory of the package.
- The snapshot tests of `PactAbout` and `PactDesign` agree with their images only on the iPhone 18 Pro Max simulator with the iOS runtime of CI. `apps/ios/README.md`, section "Tests", tells how to record the images again after an intended change of the UI. Review each new image before you commit it.
- `apps/ios/check-enhanced-security.sh` runs `tools/check_enhanced_security.py` (enforced memory tagging and no soft mode, in each configuration and SDK), then builds Release for a generic iOS device without signing, to show that the application links with the Rust XCFramework.
- `apps/ios/sanitize.sh` runs the configuration `Address Sanitizer` or `Thread Sanitizer` of the test plan, and the same sanitizer for the tests of each package. `apps/ios/analyze.sh` builds for testing in the configuration `Default`, then runs `swiftlint analyze --strict` with that compiler log. Both use `PACT_IOS_DESTINATION`.

### Repository

The `repo` job of `.github/workflows/repo.yml` is the gate for the repository checks (`docs/STATIC-ANALYSIS.md` §6, §7.2). Run the same checks from the root of the repository before you commit:

```bash
reuse lint
typos
git ls-files -z -- '*.md' | xargs -0 lychee --offline --include-fragments --no-progress --
actionlint
zizmor --offline .
python3 tools/check_size.py
python3 tools/check_comments.py
python3 -m unittest discover -s tools
python3 -m unittest discover -s .claude/hooks
```

- `tools/check_size.py` checks the file length limits of `docs/STATIC-ANALYSIS.md` §8.2.
- `tools/check_comments.py` bans comments (`docs/STATIC-ANALYSIS.md` §6.7). Do not add a comment: put a decision into an ADR in `docs/adr/` and a workaround into an issue. The budget in `tools/comment_budget.json` only goes down; after you delete a counted comment, run `python3 tools/check_comments.py --update`. The skill `/delete-comment` removes the remaining comments.
- The versions are REUSE 6.3.0, typos 1.52.2, lychee 0.24.2, actionlint 1.7.12, and zizmor 1.33.1. The workflow pins each one. A different local version can give a different result, so CI decides.
- Ask the user before you install or download a tool, also with `uvx`. With the approval of the user and without `reuse` on the `PATH`, run `uvx --from 'reuse[charset-normalizer]==6.3.0' reuse lint`. Without zizmor 1.33.1, run `uvx zizmor@1.33.1 --offline .`.
- `lefthook.yml` runs typos and `tools/check_size.py` on the staged files before a commit, and `cargo fmt --check`, the ktfmt check, and `apps/ios/format.sh --check` when a staged file is in their language. It runs `cargo clippy` (when a pushed file is a Rust source, a TOML file, or `Cargo.lock`), `reuse lint`, and the link check before a push, after `lefthook install`. Do not run `lefthook install` for the user: it changes the git hooks of each worktree of the repository.
- The workflows in `.github/workflows/` run the checks of `docs/STATIC-ANALYSIS.md` §7.2: `rust.yml`, `android.yml`, `ios.yml`, `repo.yml`, `codeql.yml`, and the scheduled `scheduled.yml`. Three jobs run the tests: `rust-test` runs `cargo test --workspace --locked` and `generate-bindings.sh --check`; `android-test` runs `testDebugUnitTest`, `verifyRoborazziDebug`, `assembleRelease`, and `bundleRelease`, then the tests of `build-logic`; `ios-test` runs `apps/ios/test.sh`, `apps/ios/sanitize.sh address`, and `apps/ios/sanitize.sh thread`. A new or changed workflow passes `actionlint` and `zizmor --offline .`, also with `--persona=pedantic`. A new action is a dependency: pin it by its full commit SHA with the version in a comment.

### Rules for each change

- Run the tests of the agent hooks after a change in `.claude/hooks/`, and the tests of `tools/` after a change in `tools/`.
- A false finding of typos goes into `_typos.toml` with a comment, not into the text. Fix a real typo in the text.
- Do not add a suppression without a reason in the source. Do not add a baseline file (`docs/STATIC-ANALYSIS.md` §1).
- A change of protocol, codec, or cryptographic code includes positive and negative test vectors (CRYPTOGRAPHY §15).
- A change of a document keeps each relative link and section anchor valid. The two specification documents refer to each other by section number.
