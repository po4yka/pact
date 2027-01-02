# Pact: Static Analysis

- **Document version:** 0.3
- **Date:** 1 December 2026
- **Status:** selected checks. The Rust workspace and both native applications use the checks of §3 to §5, §6.1 to §6.3, and §6.5 to §6.7, and the limits of §8. The ktfmt plugin runs only on request (§4.4), and detekt is advisory (§4.5)
- **Scope:** the Rust core, the Android application, the iOS application, and the repository

This document selects the formatters, linters, static analyzers, and supply-chain checks, and the CI jobs that run them. It states the reason for each selection and the policy around it. The configuration files and the workflows hold the settings, the versions, and the command lists. This document points to them and does not copy them. When this document and a configuration file disagree, the file states the current behavior, and a change of this document fixes the text. A change of a policy, for example a ban of `deny.toml` or a lint threshold, still needs the decision of the project owner ([INVARIANTS.md](INVARIANTS.md)).

[PLATFORM-STACK.md](PLATFORM-STACK.md) selects the frameworks and the build tools of the two applications. [ARCHITECTURE.md §17](ARCHITECTURE.md#17-security-verification-and-release-conditions) defines the verification levels and the release conditions. Tests, fuzzing, and device tests are in those documents. This document refers to them only where a CI job runs them.

A later update of a tool is a dependency change ([INVARIANTS.md](INVARIANTS.md#conventions)). `python3 tools/check.py --list` prints the commands ([INVARIANTS.md](INVARIANTS.md#checks)).

## 1. Rules for checks

1. **CI is the gate.** A blocking CI job MUST pass before a change goes into `main`. Local hooks are a convenience ([§7.1](#71-local-hooks)). They do not replace CI.
2. **Warnings are errors.** Each compiler and each blocking linter runs with warnings as errors. A warning that nobody fixes becomes noise and hides the next warning.
3. **Suppressions are local and have a reason.** A suppression applies to one item, not to a file or a module, when the tool permits it. It states the reason in the source. The exceptions that are wider than one item are for the generated bindings and for one library, and this document names them: the generated Swift target ([§5.2](#52-swift-compiler)); the compiler options of the bindings modules `:core:ffi:bindings` and `:exchange:bindings` ([§4.2](#42-kotlin-compiler)); and the path-scoped exceptions in `lint.xml` for JNA and the two generated Kotlin files ([§4.3](#43-android-lint)). A hand-written `unsafe` block in `pact-ffi` gets an item-level exception ([§3.2](#32-compiler-and-rustdoc-lints)). Rust uses `#[expect(lint, reason = "…")]` or `#[allow(lint, reason = "…")]`. The project has no baseline files: Android Lint has no `lint-baseline.xml`, and detekt and SwiftLint have no baseline. The comment budget of [§6.7](#67-comments) is the only baseline file. It is a ratchet: its counts only go down.
4. **Generated code is not formatted or style-linted.** The UniFFI bindings in Kotlin and Swift are excluded from ktfmt, `swift format`, detekt, and SwiftLint. The compilers still check them. [§4.2](#42-kotlin-compiler) and [§5.2](#52-swift-compiler) state the compiler exceptions.
5. **Tools are pinned.** Each tool has an exact version. A Cargo tool is installed with `cargo install --locked --version`. A Gradle plugin is in the version catalog. A Swift package plugin has an `exact:` requirement. A GitHub Action is pinned by its full commit SHA, with the version in a comment.
6. **Stable releases only.** The rule of [PLATFORM-STACK.md §1](PLATFORM-STACK.md#1-rules-for-dependencies), rule 1, applies to each tool that builds or checks the release artifact. Two tools are pre-release versions. They never build a release artifact and are not on its build classpath:
   - detekt is an alpha release and runs only in an advisory job. The user approved this exception ([§4.5](#45-detekt-advisory)).
   - A pinned Rust nightly toolchain runs only Miri and fuzzing ([§3.6](#36-dynamic-analysis-in-ci)). [ARCHITECTURE.md §17.5](ARCHITECTURE.md#175-fuzzing-and-negative-tests) requires fuzzing, and `cargo-fuzz` and Miri have no stable version.
7. **No tool decides trust.** A check finds defects. It does not replace the evaluation of a cryptographic dependency ([CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria)), the review of a change, or an external audit ([ARCHITECTURE.md §17.7](ARCHITECTURE.md#177-external-review)).

## 2. Invariants that tools check

A tool can check a part of some invariants of [INVARIANTS.md](INVARIANTS.md#invariants). The table states which part. The other parts need tests, review, and the release conditions.

| Invariant | What a tool checks | Tool |
| --- | --- | --- |
| 3. Fail closed | No `unwrap`, `expect`, `panic!`, `todo!`, or `unimplemented!` in non-test Rust code; no unchecked integer arithmetic; no `as` conversions | Clippy ([§3.3](#33-clippy)) |
| 7. Commit, then release | Not checked by a tool | Fault injection ([ARCHITECTURE.md §17.3](ARCHITECTURE.md#173-fault-injection)) |
| 9. Limits first | No slice indexing that can panic; no string slicing at byte offsets | Clippy `indexing_slicing`, `string_slice` |
| 10. Secrets stay contained | Randomness only through the `EntropyProvider` adapter; no `mem::forget`; no print macros; no `Debug` requirement on all types | Clippy `disallowed-methods`, `mem_forget`, `print_stdout`, `print_stderr`; the lint `missing_debug_implementations` stays off ([§3.2](#32-compiler-and-rustdoc-lints)) |
| 10. Secrets stay contained (native) | No `print` or `NSLog` in Swift; no `privacy: .public` and no `Logger` interpolation without an explicit `privacy:` argument on one line. A multi-line log call needs review | SwiftLint custom rules ([§5.4](#54-swiftlint)) |
| 11. Safe FFI | `unsafe` only in `pact-ffi`; each `unsafe` block has a `// SAFETY:` comment and one unsafe operation | rustc `unsafe_code`; Clippy `undocumented_unsafe_blocks`, `multiple_unsafe_ops_per_block` |
| 11. Safe FFI (Swift) | Unsafe Swift constructs are marked | Swift strict memory safety ([§5.2](#52-swift-compiler)) |
| 12. New device, new keys | Not checked by a tool | Export test ([ARCHITECTURE.md §17.5](ARCHITECTURE.md#175-fuzzing-and-negative-tests)) and device tests |
| 13. No backend | No HTTP client crate or library | `cargo-deny` bans ([§3.5](#35-supply-chain)); the excluded libraries of [PLATFORM-STACK.md §5](PLATFORM-STACK.md#5-excluded-technologies) |
| Time | Time only through the `ClockProvider` adapter | Clippy `disallowed-methods` |
| Deterministic encoding | No hash maps with random iteration order | Clippy `disallowed-types` |
| License header | Each source file has `SPDX-License-Identifier: MPL-2.0` | `reuse lint` ([§6.1](#61-licenses)) |

## 3. Rust

### 3.1. Tools

The tools are rustfmt, Clippy, rustdoc, `cargo-deny`, `cargo-vet`, `cargo-shear`, `cargo-geiger`, Miri, and `cargo-fuzz`. The stable toolchain version is in `rust-toolchain.toml`. The versions of the Cargo tools that CI runs and the nightly pin are in `.github/workflows/rust.yml` and `.github/workflows/scheduled.yml`. No CI job runs `cargo-geiger`, and the repository does not pin its version.

- `cargo-geiger` gives a report of `unsafe` in the dependencies. It is not a gate.
- Miri checks the Rust code without FFI and the Rust tests of the slot ABI of `pact-ffi` (`storage::transfer`).
- The edition and the formatter options are in `rustfmt.toml`. The options are stable, so the stable toolchain formats the code.
- `cargo-audit` is not used. `cargo deny check advisories` reads the same RustSec database.

### 3.2. Compiler and rustdoc lints

The workspace defines the lints once in `[workspace.lints]` in the root `Cargo.toml`. Each crate has `[lints] workspace = true`. The levels are in that table.

- **`unsafe_code`.** `unsafe` is limited to the FFI boundary. Each crate except `pact-ffi` and `pact-trial` also has `#![forbid(unsafe_code)]` in its root. The UniFFI macros expand to `#[unsafe(no_mangle)]` exports and `unsafe impl` items, so only these two crates use them. `pact-trial` has no hand-written `unsafe` code, and the `deny` level of the workspace applies to it. The lint does not report the macro output. Each hand-written native slot copy and its ABI test calls have a local `#[expect(unsafe_code, reason = "…")]` and a safety comment.
- **`unsafe_op_in_unsafe_fn`.** Each unsafe operation is in an explicit `unsafe` block with its own `// SAFETY:` comment. The 2024 edition only warns.
- **`missing_docs`.** Some crates define the boundary and the domain model, and they require documentation of each public item. Cargo does not permit a crate-specific `[lints]` entry together with `workspace = true`, so the attribute is in the source of those crates.
- **`missing_debug_implementations`.** The lint is not enabled. A secret type MUST NOT implement `Debug` ([ARCHITECTURE.md §15.7](ARCHITECTURE.md#157-memory)), and this lint asks for `Debug` on all public types.

### 3.3. Clippy

The user selected strict lints in all crates. The levels are in `Cargo.toml` `[workspace.lints.clippy]`, and the thresholds are in `clippy.toml`.

- The size and complexity lints and their limits are in [§8](#8-size-and-complexity-limits).
- Integer arithmetic uses `checked_*`, `saturating_*`, or `wrapping_*` methods, which state the overflow behavior. A conversion uses `From`, `TryFrom`, or a named method.
- The release panic hook of `pact-ffi` writes its one location line through `std::io::Write`, not through a print macro. It is the only output of the core on the standard error stream ([ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries)).
- Test code can fail on a broken assumption, so `clippy.toml` permits `unwrap`, `expect`, `panic`, and indexing in tests. Production code returns a typed error.
- The groups `clippy::all` and `clippy::pedantic` have `priority = -1`, so a single lint overrides its group. Without it, `clippy::lint_groups_priority` reports the conflict. The pedantic group warns, and CI makes each warning an error ([§1](#1-rules-for-checks), rule 2).
- The CI commands are in `.github/workflows/rust.yml` (`rust-lint`). A second Clippy run without the default features checks code that depends on them.

### 3.4. Disallowed methods and types

`clippy.toml` lists the items in `disallowed-methods` and `disallowed-types`. Each entry has a `reason`. The adapter that may use an item has `#[expect(clippy::disallowed_methods, reason = "…")]` or `#[expect(clippy::disallowed_types, reason = "…")]` on that one item.

- Time items are permitted only in the test clock of test builds.
- Randomness items are permitted only in the entropy adapter.
- Environment items are permitted only in build scripts and in the crash tests of `pact-vault`. There, a child process reads its fault and its directory from its parent.
- Termination items are permitted only in the panic boundary of `pact-ffi`, if the policy of [ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries) selects termination.
- The hash map and hash set types are permitted nowhere. Use `BTreeMap` and `BTreeSet`.
- `clippy.toml` lists the `getrandom` functions of the selected version. `rand` is not in `Cargo.lock`. A change that adds `rand`, or that updates `getrandom`, also sets the paths.

### 3.5. Supply chain

`deny.toml` holds the policy of `cargo deny`: advisories, licenses, bans, and sources. The ban reasons are in the file.

- **Licenses.** The allow-list has only the licenses that the dependencies use. A new license is added with the dependency that needs it, and a license exception names its crate.
- **Bans.** A cryptographic crate that is not selected in [CRYPTOGRAPHY.md §14](CRYPTOGRAPHY.md#14-cryptographic-libraries-and-trusted-code-base) is banned by name when it appears.
- **Wildcards.** The workspace crates refer to each other by path and are not published, so path wildcards are allowed.
- **Advisory exceptions.** An exception names the advisory ID and the reason, and it has an end date. The user approves each exception. The open exception is in `deny.toml` and in [§10](#10-open-items).

Other checks:

- `cargo vet` records an audit for each dependency version. The audit of a cryptographic crate refers to the evaluation of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria). An exemption is not an audit: it records the baseline, and a new or updated crate needs an audit. Each store holds an exemption for each crate of its graph that existed when the records started. Other imports are an open item ([§10](#10-open-items)).
- **One store for each workspace.** `cargo vet` checks three Cargo workspaces. Each has its own `Cargo.lock` and its own `cargo vet` store. `cargo vet` uses the store in the `supply-chain/` directory of the workspace in which it runs:

  | Workspace | Directory | Store | Criteria |
  |---|---|---|---|
  | Root | repository root | `supply-chain/` | `safe-to-deploy` |
  | Stage B | `tools/compatibility/approval-exchange/` | `tools/compatibility/approval-exchange/supply-chain/` | `safe-to-deploy` |
  | Fuzz | `fuzz/` | `fuzz/supply-chain/` | `safe-to-run` for `pact-fuzz` |

  The fourth Cargo workspace, `tools/compatibility/signature-backends/`, has no `cargo vet` store and no dependency check.

  A `cargo vet` command without `--locked` keeps only the records that the graph of its workspace uses. It removes the publisher records of other crates from `imports.lock`. `cargo vet certify` and `cargo vet trust` also remove the exemption of the crate version. With one shared store, a command in one workspace removed the records of the other two. With one store for each workspace, a command changes only the store of its workspace. A crate that is in two graphs has an exemption in each store. `tools/test_workspace_dependencies.py` makes sure that each workspace has its own store and that no runner gives `--store-path`.
- **The runner.** The root `cargo deny` and `cargo vet` do not see the graphs of the fuzz workspace and the Stage B workspace. `fuzz/check_dependencies.py` and `tools/compatibility/approval-exchange/check_dependencies.py` run `cargo deny --locked` with the root `deny.toml` and `cargo vet --locked` with the workspace store. The shared runner is `tools/workspace_dependencies.py`. It adds only license exceptions, in a temporary copy of `deny.toml`: the NCSA license of `libfuzzer-sys` for the fuzz workspace, and the ISC licenses of `ring`, `rustls-webpki` and `untrusted` for the Stage B workspace.
- **The fuzz workspace.** The policy in `fuzz/supply-chain/config.toml` sets the criteria of `pact-fuzz` to `safe-to-run`. The fuzz targets run only on development and CI hosts and never ship. The exemptions of the fuzz-only crates have the `safe-to-run` criteria.
- **The Stage B workspace.** The Stage B apps run on test devices, so the Stage B store keeps the default `safe-to-deploy` criteria. Each exemption of a Stage B-only crate has a note that gives the reason for the crate and states that it records no source audit. `tools/compatibility/approval-exchange/supply-chain/config.toml` imports the audit sets of ISRG and Mozilla, and its `imports.lock` records the imported audits that the check uses. `untrusted` 0.9.0 has no exemption: the ISRG audit of 0.7.1 and the Mozilla audit of the change from 0.7.1 to 0.9.0 cover it. `supply-chain/config.toml` also declares the two imports.
- **Imported audits in place of exemptions (owner decision, 20 December 2026).** The owner accepted the ISRG and Mozilla audits that cover crates of the root graph and the Stage B graph. `cargo vet regenerate imports` and `cargo vet regenerate exemptions` ran in the root and in the Stage B workspace. In each of the two stores, imported audits replace the exemptions of 15 crates: `chacha20`, `fallible-streaming-iterator`, `fiat-crypto`, `num-traits`, `rand_core`, `subtle`, and `uniffi`, `uniffi_bindgen`, `uniffi_core`, `uniffi_internal_macros`, `uniffi_macros`, `uniffi_meta`, `uniffi_pipeline`, `uniffi_udl`, `weedle2`. The `uniffi` crates and `weedle2` use the Mozilla wildcard audits of the publisher `bendk`; `imports.lock` records the publisher of each version. The fuzz store has no imports, so it did not change.
- **Owner commands.** A trust entry, an import, and a certified audit are decisions of the owner. Run each command in the directory of the workspace, not with `--store-path`: `cargo vet certify` and `cargo vet trust` do not accept that option. Then run the check of each workspace that has the crate, and commit the changed store.

  | Decision | Root | Stage B | Fuzz |
  |---|---|---|---|
  | Certify an audit | `cargo vet certify <crate> <version>` | `cd tools/compatibility/approval-exchange && cargo vet certify <crate> <version>` | `cd fuzz && cargo vet certify <crate> <version>` |
  | Trust a publisher | `cargo vet trust <crate> <publisher>` | `cd tools/compatibility/approval-exchange && cargo vet trust <crate> <publisher>` | `cd fuzz && cargo vet trust <crate> <publisher>` |
  | Fetch the records of new imports or trust entries | `cargo vet` | `cd tools/compatibility/approval-exchange && cargo vet` | `cd fuzz && cargo vet` |
  | Check | `cargo vet --locked` | `python3 tools/compatibility/approval-exchange/check_dependencies.py` | `python3 fuzz/check_dependencies.py` |

  `cargo vet regenerate imports`, `cargo vet regenerate exemptions` and `cargo vet prune` replace or remove exemptions. Run them only for an owner decision, and review the diff of the store.

  A crate that is in more than one graph needs the decision in each store that has it. For a crate in the fuzz workspace, give the criteria `safe-to-run` (`--criteria safe-to-run`) unless the crate also ships.
- `cargo shear` fails on a dependency that no crate uses.
- `cargo geiger` gives the volume of `unsafe` in each dependency. This is an input to criterion 8 of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria). It is a report, not a gate.
- **Release feature check.** No test feature (test RNG, test profiles) is in a release build ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 10). The user selected this rule: a test feature is a Cargo feature whose name starts with `test-`. `tools/check_release_features.py` reads the normal dependency graph of `pact-ffi` from `cargo tree` and fails when an enabled feature has this prefix. `pact-ffi` is the release artifact, and the packaging scripts build it with its default features. The script fails closed when `cargo tree` fails. The same check fails when the release graph contains the trial path of [ADR-038](adr/0038-candidate-decisions-and-trial-path.md): the package `pact-trial`, the package `hpke`, or the feature `trial`. It also rejects the shared test cases in `pact-test-vectors`. The [release artifact check](../tools/packaging/README.md#release-products) inspects the APK, AAB and unsigned iOS app after packaging.

### 3.6. Dynamic analysis in CI

These checks are not static, but CI runs them with the static checks. The jobs are in `.github/workflows/rust.yml` and `.github/workflows/scheduled.yml`.

- **Miri** runs the unit tests of the crates that the `rust-miri` job names, and the Rust tests in `storage::transfer` of `pact-ffi`. These tests call the slot ABI from Rust. Miri does not run Swift, Kotlin or SQLite. The job runs in parallel parts, because `pact-protocol` takes most of the time. The parts filter the tests by module name, and one part runs each test that the other filters do not match. `MIRI_MODULES` in `tools/check.py` holds the module names, and `tools/test_check.py` fails when the workflow differs.
- **Fuzzing** runs on a schedule, not on each pull request. A short run of each target on each pull request checks that the targets build and run. The targets are in `fuzz/fuzz_targets/`, and `tools/fuzz.sh <seconds>` runs each one with its own time budget.
- Miri and `cargo-fuzz` need a nightly toolchain. CI pins a dated nightly in these jobs only (`PACT_NIGHTLY`). The release build uses the stable toolchain of `rust-toolchain.toml`. The user selected the pin. A change of it changes `.github/workflows/rust.yml`, `.github/workflows/scheduled.yml`, `tools/fuzz.sh`, and `tools/check.py` together, and `tools/test_check.py` fails when they differ.
- The `signed_request` target calls `SignedRequest::decode_unverified`, which only a build with `--cfg fuzzing` compiles. The release build therefore has no decoder without the signature check.
- The `trial_qr_parts` and `trial_qr_fountain` targets give scanned text and parts with a valid checksum of the text to the decoder of the animated QR code of the trial path ([ADR-038](adr/0038-candidate-decisions-and-trial-path.md)). `trial_qr_fountain` calls `pact_trial::fuzz_part_text`, which only a build with `--cfg fuzzing` compiles. The targets check that the decoder does not panic and that a complete message obeys the size limit.

## 4. Android

### 4.1. Tools

The tools are the Kotlin compiler, Android Lint, the Compose lint checks (Slack), ktfmt with its Gradle plugin, detekt, and CodeQL. The versions are in `apps/android/gradle/libs.versions.toml`. The CodeQL action version is in `.github/workflows/codeql.yml`.

### 4.2. Kotlin compiler

A convention plugin in `build-logic` sets the compiler options for each module: warnings are errors, the extra warnings are on, and the `:core:*` modules use the explicit API mode. The exceptions are `:core:ffi:bindings` and `:exchange:bindings`, which have warnings as errors only (see "The generated bindings" below). Each declaration of a `:core` module states its visibility, so a module exposes only what a feature module needs.

- **The generated bindings.** The UniFFI Kotlin file does not state the visibility and the return type of each declaration. It also has redundant `Unit` return types and a `var` that can be a `val`, which the extra warnings report. The explicit API mode and the extra warnings apply to a whole module, so the generated file is alone in the module `:core:ffi:bindings`. That module has warnings as errors, but neither the extra warnings nor the explicit API mode. The hand-written sources of `:core:ffi` use the explicit API mode as each other `:core` module does. The generated file keeps the `@file:Suppress` line of UniFFI without change. The opt-in Stage B app `:exchange` uses the same split: `:exchange:bindings` builds `libapproval_exchange.so` and generates its two UniFFI files, and `:exchange` uses the explicit API mode for its own sources and its copies of the `:core:ffi` and `:core:platform` sources.
- The unused return value checker (`-Xreturn-value-checker`) is experimental in Kotlin 2.4. Pact does not use it ([§10](#10-open-items)).
- Gradle runs with `--warning-mode=fail` in CI (`.github/workflows/android.yml`), so a deprecated Gradle API fails the build.

### 4.3. Android Lint

The convention plugin in `build-logic` sets the Lint options: warnings are errors, and all checks run, including the checks that are off by default.

- A check that does not apply to Pact is disabled in `lint.xml`, with the reason in an XML comment. The path-scoped exceptions and the one permitted `CompositionLocal` are in that file.
- There is no `lint-baseline.xml` ([§1](#1-rules-for-checks), rule 3).
- CI runs `:app:lintRelease`, because R8 and the release manifest change what Lint sees. The `:app` module analyzes the library modules in the same run.
- The SARIF report goes to GitHub code scanning.

### 4.4. ktfmt

- The ktfmt Gradle plugin applies the Kotlin language style to each module, to the Gradle scripts, and to `build-logic/convention`.
- **The plugin is applied only on request.** The plugin calls `Configuration.setVisible`, which Gradle deprecates, so a build that applies it fails with `--warning-mode=fail` ([§4.2](#42-kotlin-compiler)). The convention plugin applies it only when the Gradle property `pact.ktfmt=true` is set, as for detekt ([§4.5](#45-detekt-advisory)). The user selected this solution.
- CI runs the check as a separate step, without `--warning-mode=fail` (`.github/workflows/android.yml`). A contributor runs the format task or the lefthook hook ([§7.1](#71-local-hooks)). `python3 tools/check.py --area android --list` prints the commands.
- The generated UniFFI Kotlin files in `:core:ffi:bindings` are excluded.

### 4.5. detekt (advisory)

The user approved detekt 2.0 in an alpha release as an advisory check. detekt 1.23.8 is not an option: it embeds the Kotlin 2.0 compiler and gives false results on newer Kotlin metadata.

- The convention plugin applies `dev.detekt` only when the Gradle property `pact.detekt=true` is set. Only the detekt CI job sets it. The plugin is then not on the classpath of the release build, and its deprecation warnings cannot fail a build with `--warning-mode=fail`. `build-logic` adds the plugin source and its dependency only under the same property.
- The plugin does not fail the build on a finding. The configuration is `apps/android/config/detekt/detekt.yml`, and its limits are the Kotlin limits of [§8](#8-size-and-complexity-limits). The file turns off `MaxLineLength`, because ktfmt owns the line width.
- The CI job runs detekt with type resolution. The job is not a required check. Its SARIF report goes to GitHub code scanning.
- An alpha release can change the configuration format and the rule names. When detekt 2.0 has a stable release, the job becomes blocking ([§10](#10-open-items)).
- `detektMain` and `detektTest` contribute the SARIF reports of all variants, including release and its unit tests. The app also uses `src/release/kotlin` in the benchmark variant. That variant does not cover the release source of `:core:ffi` or the tests in `app/src/testRelease`.
- Variants can report the same finding for shared code. Before upload, `python3 ../../tools/android_sarif.py --detekt` keeps one copy of each identical result in each run. It preserves different rules, messages and columns on the same line. CI uploads `build/reports/detekt/detekt-github.sarif` only after the analysis and the conversion succeed.

### 4.6. Module rules

A task in `build-logic` checks the module graph of [PLATFORM-STACK.md §3.7](PLATFORM-STACK.md#37-module-structure): a `:feature:*` module depends only on `:core:*` modules, only `:core:ffi:bindings` contains the `.so` files and the UniFFI bindings, and only `:core:ffi` depends on `:core:ffi:bindings`. The task checks the files in `src`; the opt-in `:exchange:bindings` makes its `.so` file and UniFFI files in `build`. The task checks the direct dependencies. It also rejects `:core:ffi:bindings` in an `api` configuration, so the generated types do not reach the modules that depend on `:core:ffi`. The task fails the build on a violation. No library is necessary for this check.

### 4.7. MTE mode and exported activities

A task in `build-logic`, `verify<Variant>MemtagMode`, reads the merged manifest of each variant of `:app`. The `<application>` element MUST have `android:memtagMode="sync"`, and no other element, for example a `<process>`, can set a different mode ([ARCHITECTURE.md §14.10](ARCHITECTURE.md#1410-parser-and-mte)). The task reads the merged manifest, so it also sees the manifest of a library or a source set. `package<Variant>`, `bundle<Variant>`, and `assemble<Variant>` depend on the task, so an APK, an App Bundle, and an installation through `install<Variant>` are covered. The tests of `build-logic` cover the check. The check does not show that a device enforces MTE.

A second task, `verify<Variant>ExportedActivities`, reads the same merged manifest. Exactly one `<activity>` or `<activity-alias>` MUST have `android:exported="true"`, because the application has one activity with the screen protection of its window ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)). A library manifest that adds a second exported activity fails the build. The debug manifest of `:app` removes the two test activities that libraries add in the debug build. The same tasks depend on it, and the tests of `build-logic` cover it.

A third task, `verify<Variant>ForbiddenPermissions`, reads the same merged manifest. It fails the build if the manifest has the `android.permission.INTERNET` permission, for example from a library ([ADR-047](adr/0047-android-qr-decoders.md)). The same tasks depend on it, and the tests of `build-logic` cover it.

## 5. iOS

### 5.1. Tools

The tools are the Swift compiler, `swift format`, SwiftLint, and the Xcode sanitizers. The Xcode version is in `.github/workflows/ios.yml`. `swift format` is part of the Xcode toolchain. The SwiftLint version is the `exact:` requirement in `apps/ios/Tools/Package.swift`.

### 5.2. Swift compiler

The Xcode targets and the Swift packages use the same settings: warnings are errors, strict memory safety (SE-0458), and a set of upcoming features. The Xcode build settings are in `apps/ios/Pact.xcodeproj/project.pbxproj`. Each package in `apps/ios/Packages/` has the settings in its `Package.swift`.

- The Swift 6 language mode, the strict concurrency checks, and `SWIFT_APPROACHABLE_CONCURRENCY` are in [PLATFORM-STACK.md §4.3](PLATFORM-STACK.md#43-language-and-concurrency).
- Strict memory safety gives a warning for each unsafe construct that is not marked with `unsafe`. This is the Swift side of invariant 11. Some system APIs take unsafe pointers, for example the Keychain function `SecItemCopyMatching` in `PactPlatform`. Each such call is marked with `unsafe` and has a comment that states why it is safe.
- **Generated targets.** In [PactCoreFFI](../apps/ios/Packages/PactCoreFFI/Package.swift), `PactCoreBindings` and `PactTrialBindings` use `generatedSettings`. The generated files use pointers without the `unsafe` marker. Only these targets keep the diagnostic group `StrictMemorySafety` at warning level after the general warnings-as-errors setting. Their public API exposes C module types and names a foreign trait protocol without `any`. The generated targets omit `InternalImportsByDefault` and `ExistentialAny`. The wrapper and its tests use the strict settings.
- Check each upcoming feature against both sets of generated bindings before enabling it. Record open exceptions in [§10](#10-open-items).

### 5.3. swift format

- `swift format lint --strict` runs in CI. `--strict` makes each lint finding an error.
- The rules are in `apps/ios/.swift-format`.
- `AllPublicDeclarationsHaveDocumentation` applies to the `public` API of the local packages. The application target has no `public` declarations.
- The generated UniFFI Swift file is excluded.

### 5.4. SwiftLint

The user selected SwiftLint. It adds rules that `swift format` and the compiler do not have. The configuration is `apps/ios/.swiftlint.yml`.

- **Installation.** The package `apps/ios/Tools` depends on the `SwiftLintPlugins` package, and `apps/ios/lint.sh` runs the command plugin. CI runs it ([§7.2](#72-ci-gates)). No lefthook hook runs SwiftLint. It is not a build-tool plugin, so a SwiftLint failure does not stop a local build.
- **Rules.** The file uses `only_rules`. A rule that `swift format` also has, or a style rule that can conflict with the formatter, is not in the list. `swift format` `NeverForceUnwrap` also reports force casts, so `force_cast` is not in the list. `file_length` and `line_length` are not in the list ([§8.1](#81-limits)).
- **Custom rules.** `only_rules` contains `custom_rules`; without it, the custom rules do not run. Each custom rule is a regular expression with the severity `error`. The `Logger` rule recognizes a call on a name that ends with `logger` or `Logger`, so a logger has such a name. `os.Logger` shows a scalar value, such as an amount, as public by default, so each interpolation states its privacy ([PLATFORM-STACK.md §4.7](PLATFORM-STACK.md#47-platform-frameworks): release builds log no request data). A regular expression checks one line only, so review checks a multi-line call. The `UserDefaults` rule exists because the Rust vault owns the state ([ARCHITECTURE.md §10](ARCHITECTURE.md#10-local-storage)).
- **Custom rules and line feeds.** SwiftLint compiles a custom regular expression with "dot matches line separators". A rule that checks one line excludes the line feed explicitly, for example with `[^\n]*` in place of `.*`.
- **Analyzer rules.** `swiftlint analyze` runs the `analyzer_rules` with the compiler log of a build, in CI and in the default local run for a change of the iOS area.
- **`apps/ios/analyze.sh`** does a clean build for testing, then runs `swiftlint analyze --strict` with that log through the command plugin. A generic simulator destination also builds x86_64, and the XCFramework has only the arm64 simulator slice, so the script uses a concrete simulator. The log does not contain the tests of the Swift packages and the package manifests, so the analyzer does not check them ([§10](#10-open-items)).
- **Swift 6.4 support.** SwiftLint parses the sources with SwiftSyntax. If a later Swift 6.4 source does not parse correctly, the job is advisory until a SwiftLint release supports Swift 6.4 ([§10](#10-open-items)).

### 5.5. Sanitizers

- The plans `Pact.xctestplan` and `PactPackages.xctestplan` in `apps/ios/` each have a default configuration and one configuration per sanitizer. `apps/ios/sanitize.sh` runs both plans with the selected sanitizer.
- The sanitizer configurations do not run the tests in `apps/ios/ui-test-variants.json`. A separate CI job runs them in the Default configuration. These tests repeat the screens of other UI tests in another language, appearance or text size, or they test the audit helper with the audit probe screen of a debug build. Thus the sanitizer jobs still run all application code, except the audit probe screen of a debug build ([apps/ios/README.md](../apps/ios/README.md), "Scripts").
- The Rust static library is not instrumented. The sanitizers check the Swift code and the calls into the generated bindings. Miri checks the Rust code without FFI and the Rust tests of the slot ABI ([§3.6](#36-dynamic-analysis-in-ci)).
- The Clang static analyzer (`xcodebuild analyze`) is not used. It checks C and Objective-C code. The application has only one inline C function, a call of `shm_open` ([ADR-055](adr/0055-ios-boot-identifier.md)).

### 5.6. Enhanced Security

The application target enables Enhanced Security with enforced memory tagging ([ARCHITECTURE.md §13.5](ARCHITECTURE.md#135-process-protection)). Soft mode MUST NOT stay in the release configuration by accident, so a check refuses it.

- `tools/check_enhanced_security.py` reads `apps/ios/Pact/Pact.entitlements` and `apps/ios/PactShare/PactShare.entitlements`. Each key of the table in ARCHITECTURE.md §13.5 MUST have its exact value. Each other key that starts with `com.apple.security.hardened-process` is refused with each value. Keys of other areas are permitted.
- The script refuses a conditional value of a checked build setting in `project.pbxproj`. The project has no `.xcconfig` file.
- The script reads the build settings of the targets `Pact` and `PactShare` from `xcodebuild` for Debug, Release, and the SDKs `iphoneos` and `iphonesimulator`. Both targets must use iOS 26.0 as the deployment target. The required values are in the script.
- `apps/ios/check-enhanced-security.sh` runs the script, then builds the configuration Release for a generic iOS device without signing. The build checks the link and rejects trial symbols in the executable. CI runs this check with the [normal Release framework](../apps/ios/README.md#scripts) and repeats it with the trial XCFramework in the lint job. The executable MUST have only the `arm64` slice, because the XCFramework has no `arm64e` slice. A signed device build needs a provisioning profile, so the check does not read the signed entitlements of a device build.
- The unit tests of the script are in `tools/test_check_enhanced_security.py`. The `repo` job runs them on Linux without Xcode.
- The check does not show that a device enforces memory tagging. The device tests of [ARCHITECTURE.md §17.4](ARCHITECTURE.md#174-device-tests) do that.

## 6. Repository

The tools in this section run on GitHub and on the computers of contributors. They are development tools, not product endpoints. The applications do not connect to them, so invariant 13 does not apply.

### 6.1. Licenses

- `reuse lint` checks that each file has license and copyright information. CI runs the `fsfe/reuse` container image by its digest, because the image of `fsfe/reuse-action` has only a major version tag. Dependabot does not update this digest, so a REUSE update changes it by hand.
- `REUSE.toml` gives the license for files that cannot carry a comment, for the files that Xcode and Gradle write, and for the generated UniFFI bindings, because `tools/packaging/generate-bindings.sh --check` compares them byte for byte. It also gives the copyright text for all files, so a source file needs only an `SPDX-License-Identifier` line. A file that can carry a comment and has no such line fails `reuse lint`. The translated Android texts are an exception: `REUSE.toml` gives their license, because `reuse` does not find the header when its read limit is inside a character of more than one byte. A Markdown file has the line in an HTML comment.
- The Gradle wrapper is a copy from Gradle under Apache-2.0. `REUSE.toml` states this, and `LICENSES/Apache-2.0.txt` has the license text. The Material Symbols drawables of `:core:designsystem` and the test vectors in `tools/compatibility/signature-backends/vectors/` are also under Apache-2.0.
- A source file that contains the license line as test data puts it between `REUSE-IgnoreStart` and `REUSE-IgnoreEnd` comments.
- `README.md` and this document quote the `SPDX-License-Identifier` line as an example. REUSE cannot parse the quote as a license expression. For these files, `REUSE.toml` overrides the information in the file text. `AGENTS.md` has no header, so `REUSE.toml` gives its license too.

### 6.2. Spelling and links

- `typos` checks each text file. `_typos.toml` holds the exclusions and the list of cryptographic terms.
- lychee checks the relative links and the section anchors of the Markdown documents ([INVARIANTS.md](INVARIANTS.md#checks)). The blocking job is offline. A scheduled job checks the external links and is not blocking.
- lychee with `--offline` and `--include-fragments` checks the anchors of local Markdown files. No separate check script is necessary. lychee compares an anchor without case.
- The tool versions are in `.github/workflows/repo.yml`.

### 6.3. Workflows

- `actionlint` checks the syntax and the expressions of the GitHub Actions workflows. `.github/actionlint.yaml` declares the runner label `xcode-27`, because the pinned actionlint is older than this GitHub-hosted label and reports it as unknown.
- `zizmor` checks their security: template injection, unpinned actions, excessive permissions, dangerous triggers, and cache poisoning. It runs with `--persona=pedantic --offline`: the pedantic audits run, and the audits that need the GitHub API do not run.
- The `repo` job installs the tools from their GitHub release archives and checks the SHA-256 digest of each archive before it uses the tool. It gets the Go toolchain from go.dev with the same digest check and runs the Go reference tests of `tools/compatibility/`.
- Each workflow sets `permissions: {}` at the top and gives each job only the permissions that it needs. Signing credentials are not available to these jobs ([ARCHITECTURE.md §17.6](ARCHITECTURE.md#176-supply-chain)).
- A job that uploads SARIF has `security-events: write`, with an inline comment that states the reason. The rule is that each permission above the minimum has such a comment. `zizmor --persona=pedantic` would report a permission without it. `repo.yml` runs zizmor with that persona, so CI enforces the rule. `tools/check_comments.py` exempts this reason comment at the end of a `write` line.
- Each `gradle/actions/setup-gradle` step sets `cache-provider: basic`, the MIT-licensed cache provider. The default provider uses a library that is not open source.
- The `codeql` job restores the Gradle cache with `cache-read-only: true`. It does not save the cache. Fewer downloads from Maven Central decrease the HTTP 429 answers.

### 6.4. Secrets

GitHub secret scanning and push protection are on for the repository. The repository is public, so these features are available without a separate tool. Pact does not use `gitleaks-action`, because its license is not an open-source license.

### 6.5. CodeQL

`.github/workflows/codeql.yml` holds the languages, the triggers, and the build steps. The action version is in that file.

- **Rust.** CodeQL supports the Rust editions 2021 and 2024. It does not support nightly features.
- **Kotlin.** `build-mode: none` does not analyze Kotlin, so the job builds the application with `build-mode: manual`. The build runs with the in-process Kotlin compiler and with the Gradle cache off, so CodeQL sees each compilation.
- **GitHub Actions** workflows.
- **Swift.** CodeQL currently covers Swift through 6.3. Pact uses Swift 6.4.2 with Xcode 27.2. [GitHub explains why CodeQL cannot trace builds with Xcode 27](https://github.blog/changelog/2026-10-19-codeql-changes-for-macos-27-xcode-27-and-swift-6-4/). Track [the Swift scanner update](https://github.com/github/codeql/issues/22742#issuecomment-5949040893) and [Pact issue #56](https://github.com/po4yka/pact/issues/56).

An open CodeQL alert of high or critical severity blocks a release.

### 6.6. Dependency updates

Dependabot opens pull requests for the ecosystems that `.github/dependabot.yml` lists. A Dependabot pull request is a proposal. A merge is a dependency change: it needs the approval of the user, and a cryptographic dependency needs the evaluation of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria). Dependabot is part of GitHub, so it adds no third-party service. The `cooldown` setting delays a proposal after a release. A Gradle update also needs new dependency verification entries, and a Cargo update needs a `cargo vet` audit, so a Dependabot pull request fails CI until a contributor adds them.

### 6.7. Comments

The rule excludes ordinary explanatory comments. A name, a type, a test, or a document says what a comment would say. A decision goes into an architecture decision record in `docs/adr/` and into the register of [ARCHITECTURE.md §20](ARCHITECTURE.md#20-architecture-decision-register). A defect or a workaround goes into an issue. `tools/check_comments.py` enforces the rule. It defines the checked file types. The generated bindings and the files that tools write are not checked.

These comments are permitted, because a tool or a rule needs them:

- Documentation comments (`///`, `//!`, `/** */`) and Python docstrings.
- The SPDX license line, and the change notice of an Apache-2.0 file ([§6.1](#61-licenses)).
- A `SAFETY:` comment before an `unsafe` block ([§3.3](#33-clippy)).
- A tool directive, for example `swiftlint:`, `swift-tools-version`, `check-size:`, `noqa`, or `zizmor:`.
- The reason of a suppression ([§1](#1-rules-for-checks), rule 3): a comment on the line of the suppression or directly above it, and each comment in `_typos.toml`.
- The version comment of a GitHub Action that is pinned by its commit SHA ([§1](#1-rules-for-checks), rule 5).
- The reason of a workflow permission above the minimum, at the end of its `write` line ([§6.3](#63-workflows)).

The comments that existed before the rule are in `tools/comment_budget.json`. The budget only goes down: the check fails when a file has more or fewer comment lines than its budget, and `--update` refuses to raise a count.

## 7. Local hooks and CI gates

### 7.1. Local hooks

The user selected lefthook. `lefthook.yml` at the root holds the version, the hooks, and the commands. It sets `no_auto_install: true`, so only `lefthook install` changes the git hooks. A contributor installs lefthook and runs `lefthook install` once. The hooks also run rustfmt, ktfmt, `swift format` and Clippy, so a contributor needs the tools of each language that the change touches.

The hooks run only fast checks. CI runs Android Lint, the iOS build, Miri and CodeQL outside these hooks. Run `python3 tools/check.py --all --slow --list` to see the local checks and the jobs that need CI.

### 7.2. CI gates

The [workflows](../.github/workflows) define the CI jobs. The [local runner](../tools/check.py) selects checks by changed path. It always includes repository checks. The default run excludes slow checks. Use `python3 tools/check.py --all --slow --list` to inspect the full command list. Entries marked `ci-only` require the CI environment. See the [local procedure](../tools/README.md#select-checks).

The blocking policy:

- The jobs of `rust.yml`, `android.yml` (except `android-detekt`), `ios.yml`, and `repo.yml` are blocking.
- `android-detekt` is not blocking ([§4.5](#45-detekt-advisory)).
- `ios-lint` is blocking. It becomes advisory only in the case that [§5.4](#54-swiftlint) describes.
- `codeql` covers Rust, Java/Kotlin, and GitHub Actions. The results exclude Swift. Triage each alert. High and critical alerts block a release ([§6.5](#65-codeql)).
- The scheduled jobs `fuzz` and `links-external` are not blocking.
- `ios-tsan`, `ios-asan`, and `ios-variants` run each night on `main` and on a manual run of `ios.yml`. They do not run on a pull request or on a push to `main`, because they hold the shared macOS runners for hours. Thus a problem that only they find shows after the merge. Before you merge a change with concurrency or memory risk, run `gh workflow run ios.yml --ref <branch>`.

The CI facts that no workflow line explains:

- A new push cancels the older run of the same pull request. A run on `main`, a scheduled run, and a manual run are not cancelled, but GitHub keeps only one waiting run for `main`: a newer push replaces it.
- A merge or a close of a pull request also cancels the older iOS run of that pull request. The `ios.yml` run of the `closed` event runs no job. The concurrency group of `ios.yml` uses the pull request number for this. In that run, the aggregate job does not have the name `ios-test`, so that a skipped check cannot stand for `ios-test`. GitHub does not evaluate the name expression of a skipped job, so the run shows the expression itself. GitHub starts no run for a pull request that has a merge conflict, so the close of such a pull request cancels nothing.
- A pull request from a fork has a read-only token, so its SARIF upload fails. The upload steps have `continue-on-error: true`, so the upload does not decide the result of the job.
- Clippy runs for the Linux host target only. The workspace has no code under `cfg(target_os = …)`; the change that adds such code also lints it for its target.
- A step of a test job runs also when an earlier test step failed, so one run reports each result.
- Maven Central can answer HTTP 429 (too many requests) for a Robolectric JAR file, so that no test runs. In that case, rerun the failed job.
- The iOS builds use the GitHub-hosted image `xcode-27`. The `ios-xcframework` job builds and checks both Rust slices once. The test and lint jobs download the XCFramework from that run. The independent `ios-stage` job downloads the host generator from the same run and builds its own bridge for both targets. Each download checks the artifact digest.
- The Linux job `ios-scope` selects the iOS jobs. On a pull request, it compares the merge commit with the base branch and calls `tools/check.py --ios-scope`. The jobs do not run when each changed file is under `apps/android/`, `docs/`, `fuzz/`, `.claude/`, `.codex/`, or `.github/workflows/` (but not `ios.yml`), or is a Markdown file in the repository root. Each other file, also a file in a new folder, runs them. The generated Kotlin bindings under `apps/android/core/ffi/bindings/` run them too, because the `ios-xcframework` job compares them with the Rust core. A push to `main`, a scheduled run, and a manual run always run them: a skip on `main` could hide the change of a waiting run that a newer push replaced.
- GitHub runs at most five macOS jobs at the same time for one account, and all repositories of the account share this limit ([GitHub Actions limits](https://docs.github.com/en/actions/reference/limits)). Thus an iOS job can wait for jobs of other repositories.
- The UI tests of one mode take close to the 120-minute limit of a job, so two jobs share them. Part 1 (for example `ios-default-1`) runs the classes of `first_part` in `apps/ios/test.sh`, the unit tests of the application, and the package tests. Part 2 (`ios-default-2`) runs each other UI test class, also a new one. Both parts select the classes with `-skip-testing`, which only removes tests from the plan. Do not use `-only-testing` for this: in the variants mode it also runs the tests of a class that the plan does not select. Balance the parts with the test durations in the job summaries. A pull request does not join the parts, so `tools/test_ios_results.py` checks that each matrix of `ios.yml` lists both.
- On a pull request and on a push to `main`, the matrix runs `ios-default-1`, `ios-default-2`, `ios-compatibility`, `ios-stage`, and `ios-lint`. Each night and on a manual run, it runs both parts of `ios-default`, `ios-tsan`, `ios-asan`, and `ios-variants`, then `ios-compatibility`, `ios-stage` and `ios-lint`. The jobs run independently, in this order, and at most two at the same time (`max-parallel: 2`). Each job runs in its own virtual machine, but all machines share one host. With four test jobs at the same time, the XCUITest queries and the application launches became too slow, and different UI tests failed on each run. The order starts the longest jobs first. These stalls continued with two jobs, so in CI `test.sh` runs a failed test of the application plan one more time (`-retry-tests-on-failure -test-iterations 2`). The owner selected this retry. Only a UI test can pass on the retry: a unit test that fails once fails the job. The job summary and the file `retried-<mode>-<plan>.json` in the artifact `ios-tests-<job>` list each test that passed only on the retry. A test that fails two times fails the job. In CI, before the UI tests of a job, `test.sh` also runs one warm-up launch: `WarmUpUITests` launches the application and makes no other assertion about it. The owner selected this warm-up, because the first XCUITest launch of a job can stall for 60 s, and the retry of that test stalls too. The warm-up runs alone, with its own result bundle `WarmUp.xcresult`. The job summary gives its result and its launch time. A failed warm-up does not fail the job, and the test inventories do not include it. Outside CI the test skips itself. Examine a test that is on this list in more than one run. The UI test classes have no async test methods and no async `setUp` or `tearDown`: from Xcode 26, after the first failure of such a test with `continueAfterFailure` set to `false`, XCTest stops the test runner. Then xcodebuild does not retry the test and does not run the tests after it (run 50465674761). `tools/test_ios_results.py` checks this rule. `test.sh` runs the unit tests and the UI tests of the application plan in two separate xcodebuild runs and merges the two result bundles into `Pact.xcresult`. The unit tests use the application as their test host. In one xcodebuild run, the first UI test attached to that host while it was still running, and its launch failed two times (run 50579499827). A failure does not cancel the other jobs. Part 1 of `ios-default`, `ios-asan` and `ios-tsan` builds the application and package plans for one configuration before it starts the simulator. Part 2 and the jobs `ios-variants` build only the application plan. The caches cover Cargo dependencies, Swift package sources per configuration, and SwiftLint dependencies. The jobs do not cache simulator state, DerivedData, or test results.
- The `ios-compatibility` job creates an iPhone 17 Pro simulator with iOS 26.0. If the runtime is missing, Xcode downloads the universal image. On the runner, CoreSimulator can register the arm64 image twice and disconnect the simulator during a test. The [compatibility plan](../apps/ios/compatibility-tests.json) has its own inventory. Each named suite or case must have a passing result. The Default, Address Sanitizer and Thread Sanitizer inventories still use iOS 27.2.
- The Linux job `ios-test` requires `ios-scope` to succeed, and the framework and all matrix jobs to succeed when `ios-scope` selected them. On a scheduled or manual run, it also compares the test inventories from that run: it joins the two parts of each mode first. A missing inventory or part, a test that ran in both parts, a missing test bundle, or a different test or skip result fails the check. Artifacts expire after three days. To repeat a check after they expire, rerun the full workflow.
- To measure the iOS critical path without queues, add the framework job duration, the longest matrix job duration and the final job duration. Report the elapsed workflow time separately. For a cold and warm comparison, check the cache outcomes in the logs and rerun the full workflow twice on the same revision. A queued job can start after another job has saved a cache.

The change that adds a test suite adds its command to a test job. The release conditions of [ARCHITECTURE.md §17](ARCHITECTURE.md#17-security-verification-and-release-conditions) are separate from these gates.

## 8. Size and complexity limits

Small units are easier to review, to test, and to audit. A security review of a 400-line function is harder than a review of eight 50-line functions. The limits apply to the three languages in the same way where the tools permit it.

### 8.1. Limits

A line count is the count of **code lines**: blank lines and lines that contain only a comment are not counted. Documentation comments therefore do not count against a limit.

Each tool reports a value that is greater than its configured value. The configured value is therefore the largest permitted value.

The values are in these files:

| Measure | File |
| --- | --- |
| Line width | `rustfmt.toml`; the ktfmt default; `apps/ios/.swift-format` |
| File length | `tools/check_size.py` (all three languages) |
| Rust limits | `clippy.toml`, and `Cargo.toml` `[workspace.lints.clippy]` for `cognitive_complexity` |
| Kotlin limits | `apps/android/config/detekt/detekt.yml` |
| Swift limits | `apps/ios/.swiftlint.yml` |

- **Limits that no tool enforces.** The target is 40 code lines for a closure body in Rust and Kotlin (SwiftLint has the rule), and 300 code lines for a type body in Rust (the file limit applies). The target is 3 conditions in one expression in Rust and Swift, 3 boolean fields or parameters in Kotlin and Swift, and 2 tuple members in Rust and Kotlin. The target for block nesting in a function is 4 levels. detekt enforces 4 in Kotlin. `clippy.toml` sets 6 for Rust, so no check enforces 4 in Rust. SwiftLint `nesting` checks declarations only, so no check enforces a statement level in Swift. Review checks these rules.
- **Warnings are errors.** `swiftlint lint --strict` and `-D warnings` make each warning value a limit. SwiftLint uses only the warning value. Clippy `too_many_lines` is in the pedantic group, which CI treats as errors ([§3.3](#33-clippy)).
- **Rust nesting.** `excessive_nesting` counts each block: a function body, a closure, an `unsafe` or `async` block, and a block in a `match` arm. It also counts each `impl`, `trait`, and inline `mod`. The body of a method in a top-level `impl` is at level 2. detekt and Rust therefore do not count the same way, and the limit is approximate.
- **Rust unit tests.** Unit tests MUST be in a separate file (`#[cfg(test)] mod tests;`). An inline `mod tests` adds a level of nesting and makes the source file longer.
- **Exhaustive `match` and `switch`.** A `match` over each message type or each error case is one decision, not many. Swift ignores `case` statements in the cyclomatic count, and Kotlin ignores simple `when` entries. How Clippy counts a large `match` is not verified. The first protocol code shows whether such a `match` needs an exception ([§10](#10-open-items), "Size limits on real code").
- **Rust lint levels.** `cognitive_complexity` is in the restriction group, so `[workspace.lints]` sets it by name. `excessive_nesting` does nothing while its threshold is 0, so `clippy.toml` sets the threshold.
- **Line width.** The formatter owns the line width. SwiftLint `line_length` and detekt `MaxLineLength` are off, because they duplicate the formatter. rustfmt does not break long string literals, and it can leave long lines in macro calls and comments.
- **Kotlin is advisory.** detekt is the only tool that has the Kotlin limits for types, functions, parameters, complexity, and nesting, and detekt is advisory ([§4.5](#45-detekt-advisory)). Until it is blocking, review checks these limits in Kotlin. The file limit is blocking in Kotlin too.
- **Rust type sizes.** The Clippy type-size lints keep their default limits. `large_stack_frames` is renamed `large_unopt_stack_frames` in Rust 1.100. Its group, its configuration key, and its limit are an open item ([§10](#10-open-items)).

### 8.2. File length check

No Clippy lint, rustfmt option, or detekt rule limits the length of a file. SwiftLint `file_length` counts comment lines and has no separate limit for tests. One script does the check for the three languages, so the rule has one home, and SwiftLint `file_length` is off.

- `tools/check_size.py` holds the limits, the counting rules, the test file rules, and the generated paths. It uses the Python standard library only, like the agent hooks. Its unit tests are next to it.
- A change that adds a generated source adds its path to the script.

### 8.3. Exceptions

An exception follows [§1](#1-rules-for-checks), rule 3: it applies to one item and states its reason in the source. Each lint of [§8.1](#81-limits) uses the form of its tool:

| Tool | Form of an exception |
| --- | --- |
| Clippy | `#[expect(clippy::<lint>, reason = "…")]` on the item. `expect` fails when the item no longer breaks the limit, so the exception does not stay after a refactor |
| detekt | `@Suppress("detekt:<RuleName>")` on the item, with a comment that states the reason. The prefix `detekt:` shows the tool |
| SwiftLint | `// swiftlint:disable:next <rule>` on the line before the line that SwiftLint reports, with a comment that states the reason |
| `tools/check_size.py` | A marker comment in the first ten lines of the file: `// check-size: <limit> -- <reason>`. The script fails when the file is within the normal limit, so a marker does not stay after the file becomes short |

A protocol state machine or a generated table can need an exception. Protocol test vectors go under `protocol/vectors/` ([CRYPTOGRAPHY.md §15](CRYPTOGRAPHY.md#15-mandatory-cross-platform-vectors)). Other test data goes in a data file of its crate or module, not in a long source file.

## 9. Excluded tools

| Tool | Reason |
| --- | --- |
| detekt 1.23.8 | Embeds the Kotlin 2.0 compiler; false results on Kotlin 2.3 and later metadata |
| ktlint, Spotless | ktfmt and its Gradle plugin do the formatting; Spotless adds a second layer |
| Periphery 3.8.0 | Xcode 27 support not verified; SwiftLint `unused_declaration` covers the main case |
| Konsist | 1.0 is a beta release; the module rules of [§4.6](#46-module-rules) need no library |
| Dependency Analysis Gradle Plugin 3.21.0 | Tested up to Gradle 9.9.2; AGP 9 support not stated |
| Google Android security lints 1.0.4 | Experimental; last release in November 2025 ([§10](#10-open-items)) |
| `cargo-audit` | `cargo-deny` covers the RustSec advisories |
| `cargo-udeps`, `cargo-machete` | `cargo-shear` finds unused dependencies on the stable toolchain |
| `cargo-careful`, `cargo-dylint` | Nightly toolchain; Miri covers undefined behavior in the core |
| `taplo` | No release since May 2025 |
| markdownlint-cli2, rumdl | markdownlint-cli2 needs Node.js for one check; rumdl is a 0.x release. The documents follow the review standard of the project |
| `gitleaks-action` | License is not open source; GitHub secret scanning replaces it |
| prek, pre-commit | The user selected lefthook |
| Clang static analyzer | One inline C function in the applications, and no Objective-C code |

## 10. Open items

| Item | What must be decided or checked |
| --- | --- |
| detekt 2.0 stable | Make `android-detekt` blocking when detekt 2.0 has a stable release; until then, check each alpha update for configuration changes |
| SwiftLint and Swift 6.4 | Check again when the sources use newer Swift 6.4 syntax; if a source does not parse, the job is advisory until a later release |
| Kotlin return value checker | Turn on `-Xreturn-value-checker=check` when it is stable (announced for Kotlin 2.5) |
| ktfmt plugin and Gradle deprecations | Apply the ktfmt plugin in each build when a release no longer calls a deprecated Gradle API ([§4.4](#44-ktfmt)) |
| Miri and the cryptographic crates | Whether Miri runs the selected cryptographic crates (SIMD intrinsics, CPU feature detection) in an acceptable time; tests that Miri cannot run use `#[cfg_attr(miri, ignore)]` with a reason |
| SwiftLint analyze of the package tests | The command plugin runs `swiftlint analyze` with the compiler log of the Xcode project ([§5.4](#54-swiftlint)). The tests of the Swift packages are not in that log. Add them to the analysis with the logs of the package test builds, or accept the gap |
| `ExistentialAny` in the generated Swift | Turn the feature on in the generated target when a UniFFI release writes `any` for the protocol of a foreign trait ([§5.2](#52-swift-compiler)) |
| CodeQL for Swift | When [CodeQL supports the Swift version of Pact](https://codeql.github.com/docs/codeql-overview/supported-languages-and-frameworks/), select a supported runner and extraction mode. Check the analyzed files for the app and each first-party Swift package. Verify that code scanning received the Swift results for the same commit. |
| `cargo vet` exemptions | Replace the initial exemptions with audits, first for the crates in the dependency graph of `pact-ffi` ([§3.5](#35-supply-chain)) |
| RUSTSEC-2026-0374 | The exception for `basic-toml` in `deny.toml` has an end date. Check whether a UniFFI release no longer depends on `basic-toml` ([§3.5](#35-supply-chain)) |
| Imported `cargo vet` audits | Which audit sets Pact imports in addition to ISRG and Mozilla ([§3.5](#35-supply-chain)); an import is a trust decision of the user |
| Android security lints | Add `com.android.security.lint:lint` if its maintenance continues |
| Custom Android Lint checks | A `:lint` module for Pact rules, for example no `android.util.Log` in release code |
| Rust stack frame limit | The group and the configuration key of `large_unopt_stack_frames` after the rename in Rust 1.100, and its limit. A frame of about 512000 bytes uses almost all of the 512 KiB stack of a secondary thread on iOS. Select the limit from the stack use of the selected ML-DSA and ML-KEM crates on the thread that calls Rust |
| Size limits on real code | Check the limits of [§8](#8-size-and-complexity-limits) on the first crates, features, and screens: a large `match`, the count of `self` by `too_many_arguments`, and Compose and SwiftUI views. A change of a limit is a change of the configuration file and of this document |
| Kotlin size limits without detekt | If detekt 2.0 stays alpha, move the function and class limits to the custom Android Lint checks |

## 11. Sources

### 11.1. Rust

- [Rust stable channel](https://static.rust-lang.org/dist/channel-rust-stable.toml) and [Rust 2024: `unsafe_op_in_unsafe_fn`](https://doc.rust-lang.org/edition-guide/rust-2024/unsafe-op-in-unsafe-fn.html).
- [rustc lints allowed by default](https://doc.rust-lang.org/rustc/lints/listing/allowed-by-default.html) and [Cargo workspace lints](https://doc.rust-lang.org/cargo/reference/workspaces.html).
- [Clippy lints](https://github.com/rust-lang/rust-clippy/tree/main/clippy_lints/src) and [Clippy configuration](https://github.com/rust-lang/rust-clippy/blob/main/book/src/lint_configuration.md).
- [cargo-deny](https://crates.io/crates/cargo-deny), [cargo-vet](https://crates.io/crates/cargo-vet), [cargo-shear](https://crates.io/crates/cargo-shear), [cargo-geiger](https://github.com/geiger-rs/cargo-geiger), and [cargo-fuzz](https://github.com/rust-fuzz/cargo-fuzz/blob/main/README.md).
- Clippy size lints: [`too_many_lines`](https://github.com/rust-lang/rust/blob/1.101.0/src/tools/clippy/clippy_lints/src/functions/too_many_lines.rs), [`excessive_nesting`](https://github.com/rust-lang/rust/blob/1.100.1/src/tools/clippy/clippy_lints/src/excessive_nesting.rs), and [rustfmt configuration](https://github.com/rust-lang/rustfmt/blob/main/Configurations.md).
- [Miri README](https://github.com/rust-lang/miri/blob/master/README.md) and [cargo-careful README](https://github.com/RalfJung/cargo-careful/blob/master/README.md).

### 11.2. Android

- [Android Lint configuration](https://developer.android.com/studio/write/lint) and [Lint DSL reference](https://developer.android.com/reference/tools/gradle-api/9.0/com/android/build/api/dsl/Lint).
- [Kotlin compiler options](https://kotlinlang.org/docs/gradle-compiler-options.html) and [unused return value checker](https://kotlinlang.org/docs/unused-return-value-checker.html).
- [ktfmt releases](https://github.com/Kotlin/ktfmt/releases) and [ktfmt-gradle releases](https://github.com/cortinico/ktfmt-gradle/releases).
- [Compose lint checks](https://repo1.maven.org/maven2/com/slack/lint/compose/compose-lint-checks/) and [Android security lints](https://github.com/google/android-security-lints).
- [detekt releases](https://github.com/detekt/detekt/releases), [detekt compatibility](https://detekt.dev/docs/introduction/compatibility/), [detekt 2.0 migration](https://detekt.dev/docs/next/introduction/migration), and [detekt issue 8865](https://github.com/detekt/detekt/issues/8865).
- [detekt 2.0.0-alpha.8 default configuration](https://github.com/detekt/detekt/blob/v2.0.0-alpha.8/detekt-core/src/main/resources/default-detekt-config.yml).
- [Gradle command-line interface](https://docs.gradle.org/current/userguide/command_line_interface.html) and [gradle/actions releases](https://github.com/gradle/actions/releases).

### 11.3. Apple

- [swift-format rule documentation](https://github.com/swiftlang/swift-format/blob/main/Documentation/RuleDocumentation.md) and [swift-format README](https://github.com/swiftlang/swift-format/blob/main/README.md).
- [SE-0458: strict memory safety](https://github.com/swiftlang/swift-evolution/blob/main/proposals/0458-strict-memory-safety.md) and [SE-0443: warning control flags](https://github.com/swiftlang/swift-evolution/blob/main/proposals/0443-warning-control-flags.md).
- [Build settings reference](https://developer.apple.com/documentation/xcode/build-settings-reference) and [Xcode 27 release notes](https://developer.apple.com/documentation/xcode-release-notes/xcode-27-release-notes).
- [SwiftLint](https://github.com/realm/SwiftLint), [SwiftLint rules](https://realm.github.io/SwiftLint/), and [SwiftLintPlugins](https://github.com/SimplyDanny/SwiftLintPlugins).
- [SwiftLint metrics rules at 0.65.1](https://github.com/realm/SwiftLint/tree/0.65.1/Source/SwiftLintBuiltInRules/Rules/Metrics) and [swift-format default configuration](https://github.com/swiftlang/swift-format/blob/604.0.0/Sources/SwiftFormat/API/Configuration+Default.swift).
- [Periphery](https://github.com/peripheryapp/periphery).

### 11.4. Repository and CI

- [REUSE specification 3.3](https://reuse.software/spec-3.3/), [reuse-tool](https://github.com/fsfe/reuse-tool), and [reuse-action](https://github.com/fsfe/reuse-action).
- [typos](https://github.com/crate-ci/typos) and [lychee](https://github.com/lycheeverse/lychee).
- [actionlint](https://github.com/rhysd/actionlint) and [zizmor audits](https://docs.zizmor.sh/audits/).
- [gitleaks-action](https://github.com/gitleaks/gitleaks-action).
- [CodeQL supported languages](https://codeql.github.com/docs/codeql-overview/supported-languages-and-frameworks/), [CodeQL Rust changelog](https://github.com/github/codeql/blob/main/rust/ql/lib/CHANGELOG.md), and [codeql-action releases](https://github.com/github/codeql-action/releases).
- [Dependabot supported ecosystems](https://docs.github.com/en/code-security/dependabot/ecosystems-supported-by-dependabot/supported-ecosystems-and-repositories).
- [lefthook releases](https://github.com/evilmartians/lefthook/releases).
