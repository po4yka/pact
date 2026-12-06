# Pact: Static Analysis

- **Document version:** 0.3
- **Date:** 1 December 2026
- **Status:** selected checks. The Rust workspace and the two application skeletons use the checks of §3 to §5, §6.1 to §6.3, §6.5, and §6.6, and the limits of §8. The workflows of §7.2 exist, and each local command of a job passed on 1 December 2026; no workflow has run on GitHub yet. Fuzzing has no target, because no parser exists (§3.6). The ktfmt plugin runs only on request (§4.4), and detekt is advisory (§4.5)
- **Scope:** the Rust core, the Android application, the iOS application, and the repository

This document selects the formatters, linters, static analyzers, and supply-chain checks, and the CI jobs that run them. [PLATFORM-STACK.md](PLATFORM-STACK.md) selects the frameworks and the build tools of the two applications. [ARCHITECTURE.md §17](ARCHITECTURE.md#17-security-verification-and-release-conditions) defines the verification levels and the release conditions. Tests, fuzzing, and device tests are in those documents. This document refers to them only where a CI job runs them.

The versions were checked against primary sources on the date of this document. The change that adds the build system pins each version and records the commands in [AGENTS.md](../AGENTS.md#verification). A later update of a tool is a dependency change ([AGENTS.md](../AGENTS.md#conventions)).

## Contents

1. [Rules for checks](#1-rules-for-checks)
2. [Invariants that tools check](#2-invariants-that-tools-check)
3. [Rust](#3-rust)
4. [Android](#4-android)
5. [iOS](#5-ios)
6. [Repository](#6-repository)
7. [Local hooks and CI gates](#7-local-hooks-and-ci-gates)
8. [Size and complexity limits](#8-size-and-complexity-limits)
9. [Excluded tools](#9-excluded-tools)
10. [Open items](#10-open-items)
11. [Sources](#11-sources)

## 1. Rules for checks

1. **CI is the gate.** A blocking CI job MUST pass before a change goes into `main`. Local hooks are a convenience ([§7.1](#71-local-hooks)). They do not replace CI.
2. **Warnings are errors.** Each compiler and each blocking linter runs with warnings as errors. A warning that nobody fixes becomes noise and hides the next warning.
3. **Suppressions are local and have a reason.** A suppression applies to one item, not to a file or a module, when the tool permits it. It states the reason in the source. The exceptions that are wider than one item are for the generated bindings and for one library, and this document names them: the generated Swift target ([§5.2](#52-swift-compiler)); the explicit API warning level of `:core:ffi` and the file-level suppression in the generated Kotlin file ([§4.2](#42-kotlin-compiler)); and the two path-scoped exceptions in `lint.xml` for JNA and the generated Kotlin file ([§4.3](#43-android-lint)). A hand-written `unsafe` block in `pact-ffi` gets an item-level exception ([§3.2](#32-compiler-and-rustdoc-lints)). Rust uses `#[expect(lint, reason = "…")]` or `#[allow(lint, reason = "…")]`. The project has no baseline files: Android Lint has no `lint-baseline.xml`, and detekt and SwiftLint have no baseline. The comment budget of [§6.7](#67-comments) is the only baseline file. It is a ratchet: its counts only go down.
4. **Generated code is not formatted or style-linted.** The UniFFI bindings in Kotlin and Swift are excluded from ktfmt, `swift format`, detekt, and SwiftLint. The compilers still check them. [§4.2](#42-kotlin-compiler) and [§5.2](#52-swift-compiler) state the compiler exceptions.
5. **Tools are pinned.** Each tool has an exact version. A Cargo tool is installed with `cargo install --locked --version`. A Gradle plugin is in the version catalog. A Swift package plugin has an `exact:` requirement. A GitHub Action is pinned by its full commit SHA, with the version in a comment.
6. **Stable releases only.** The rule of [PLATFORM-STACK.md §1](PLATFORM-STACK.md#1-rules-for-dependencies), rule 1, applies to each tool that builds or checks the release artifact. Two tools are pre-release versions. They never build a release artifact and are not on its build classpath:
   - detekt 2.0.0-alpha.7 runs only in an advisory job. The user approved this exception ([§4.5](#45-detekt-advisory)).
   - A pinned Rust nightly toolchain runs only Miri and fuzzing ([§3.6](#36-dynamic-analysis-in-ci)). [ARCHITECTURE.md §17.5](ARCHITECTURE.md#175-fuzzing-and-negative-tests) requires fuzzing, and `cargo-fuzz` and Miri have no stable version.
7. **No tool decides trust.** A check finds defects. It does not replace the evaluation of a cryptographic dependency ([CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria)), the review of a change, or an external audit ([ARCHITECTURE.md §17.7](ARCHITECTURE.md#177-external-review)).

## 2. Invariants that tools check

A tool can check a part of some invariants of [AGENTS.md](../AGENTS.md#invariants). The table states which part. The other parts need tests, review, and the release conditions.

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

| Tool | Version | Use |
| --- | --- | --- |
| rustfmt and Clippy | From Rust 1.100.1 (`rust-toolchain.toml`) | Formatting and lints |
| rustdoc | From Rust 1.100.1 | Documentation lints |
| `cargo-deny` | 0.22.2 | Advisories, licenses, bans, and sources |
| `cargo-vet` | 0.10.3 | Records of the audit of each dependency version |
| `cargo-shear` | 1.14.1 | Unused dependencies |
| `cargo-geiger` | 0.14.0 | Report of `unsafe` in the dependencies; not a gate |
| Miri | Pinned nightly toolchain | Undefined behavior in the Rust code without FFI, and in the Rust tests of the slot ABI of `pact-ffi` (`storage::transfer`) |
| `cargo-fuzz` | 0.13.2 | Fuzzing ([ARCHITECTURE.md §17.5](ARCHITECTURE.md#175-fuzzing-and-negative-tests)) |

- The edition is Rust 2024. No later edition is stable.
- `rustfmt.toml` sets `edition = "2024"` and `style_edition = "2024"`. It uses only stable options, so the stable toolchain formats the code.
- `cargo-audit` is not used. `cargo deny check advisories` reads the same RustSec database.

### 3.2. Compiler and rustdoc lints

The workspace defines the lints once in `[workspace.lints]` in the root `Cargo.toml`. Each crate has `[lints] workspace = true`.

| Lint | Level | Reason |
| --- | --- | --- |
| `unsafe_code` | `deny` | `unsafe` is limited to the FFI boundary. Each crate except `pact-ffi` also has `#![forbid(unsafe_code)]` in its root. The UniFFI macros expand to `#[unsafe(no_mangle)]` exports and `unsafe impl` items, so only `pact-ffi` uses them. The lint does not report the macro output. Each hand-written native slot copy and its ABI test calls have a local `#[expect(unsafe_code, reason = "…")]` and a safety comment. |
| `unsafe_op_in_unsafe_fn` | `deny` | Each unsafe operation is in an explicit `unsafe` block with its own `// SAFETY:` comment. The 2024 edition only warns |
| `unreachable_pub` | `deny` | The public API of each crate is explicit |
| `unused_qualifications`, `unused_lifetimes`, `trivial_casts`, `trivial_numeric_casts` | `deny` | Code hygiene |
| `missing_docs` | `#![deny(missing_docs)]` in the roots of `pact-ffi`, `pact-types`, and `pact-protocol` | These crates define the boundary and the domain model. Cargo does not permit a crate-specific `[lints]` entry together with `workspace = true`, so the attribute is in the source |
| `rustdoc::broken_intra_doc_links`, `rustdoc::private_intra_doc_links` | `deny` | Documentation links stay valid |
| `missing_debug_implementations` | not enabled | A secret type MUST NOT implement `Debug` ([ARCHITECTURE.md §15.7](ARCHITECTURE.md#157-memory)). This lint asks for `Debug` on all public types |

### 3.3. Clippy

The user selected strict lints in all crates.

| Group or lint | Level |
| --- | --- |
| `clippy::all` (correctness, suspicious, style, complexity, perf) | `deny`, `priority = -1` |
| `clippy::pedantic` | `warn`, `priority = -1`; an error in CI ([§1](#1-rules-for-checks), rule 2) |
| `unwrap_used`, `expect_used`, `panic`, `todo`, `unimplemented` | `deny` |
| `indexing_slicing`, `string_slice` | `deny` |
| `arithmetic_side_effects`, `as_conversions` | `deny` |
| `undocumented_unsafe_blocks`, `multiple_unsafe_ops_per_block`, `unnecessary_safety_comment` | `deny` |
| `mem_forget` | `deny` |
| `dbg_macro`, `print_stdout`, `print_stderr` | `deny` |
| `allow_attributes_without_reason` | `deny` |

- The size and complexity lints and their limits are in [§8](#8-size-and-complexity-limits).
- Integer arithmetic uses `checked_*`, `saturating_*`, or `wrapping_*` methods, which state the overflow behavior. A conversion uses `From`, `TryFrom`, or a named method.
- The release panic hook of `pact-ffi` writes its one location line through `std::io::Write`, not through a print macro. It is the only output of the core on the standard error stream ([ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries)).
- `clippy.toml` sets `allow-unwrap-in-tests`, `allow-expect-in-tests`, `allow-panic-in-tests`, and `allow-indexing-slicing-in-tests` to `true`. Test code can fail on a broken assumption. Production code returns a typed error.
- The two groups have `priority = -1`, so a single lint in the table overrides its group. Without it, `clippy::lint_groups_priority` reports the conflict.
- CI runs `cargo clippy --workspace --all-targets --all-features -- -D warnings`. `-D warnings` makes each rustc and Clippy warning an error. A second run uses `--no-default-features`, so code that depends on the default features is also checked without them.
- CI runs `cargo doc --workspace --no-deps` with `RUSTDOCFLAGS="-D warnings"`.

### 3.4. Disallowed methods and types

`clippy.toml` lists these items in `disallowed-methods` and `disallowed-types`. Each entry has a `reason`. The adapter that may use an item has `#[expect(clippy::disallowed_methods, reason = "…")]` or `#[expect(clippy::disallowed_types, reason = "…")]` on that one item.

| Item | Kind | Reason | Permitted in |
| --- | --- | --- | --- |
| `std::time::SystemTime::now`, `std::time::SystemTime::elapsed`, `std::time::Instant::now`, `std::time::Instant::elapsed` | Methods | Time comes from the `ClockProvider` ([ARCHITECTURE.md §15.2](ARCHITECTURE.md#152-native-interfaces)) | The test clock in test builds |
| `rand::rng`, `rand::thread_rng`, `rand::random`, `getrandom::fill` | Methods | Randomness comes from the `EntropyProvider` ([CRYPTOGRAPHY.md §14.4](CRYPTOGRAPHY.md#144-randomness-and-side-channels)) | The entropy adapter |
| `rand::rngs::OsRng` | Type | Same reason | The entropy adapter |
| `std::env::var`, `std::env::var_os` | Methods | The mobile core has no configuration from the environment | Build scripts only |
| `std::process::exit`, `std::process::abort` | Methods | The FFI boundary defines the termination policy ([ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries)) | The panic boundary of `pact-ffi`, if that policy selects termination |
| `std::collections::HashMap`, `std::collections::HashSet` | Types | The iteration order is random. Encoding and tests need a deterministic order. Use `BTreeMap` and `BTreeSet` | Nowhere |

The exact paths of the `rand` and `getrandom` items depend on the selected crate versions. The change that adds them to `Cargo.lock` sets the paths.

### 3.5. Supply chain

`deny.toml` has four parts:

- **Advisories.** Each RustSec advisory, unmaintained notice, and yanked version fails the check. An exception names the advisory ID and the reason, and it has an end date.
- **Licenses.** An allow-list of licenses that are compatible with MPL-2.0. A crate with an unknown or missing license fails the check.
- **Bans.** Duplicate versions of a crate give a warning. These crates are banned: HTTP clients and servers (`reqwest`, `hyper`, `ureq`, `curl`, `isahc`), because Pact has no backend; `openssl` and `openssl-sys`, because the cryptographic libraries are selected in [CRYPTOGRAPHY.md §14](CRYPTOGRAPHY.md#14-cryptographic-libraries-and-trusted-code-base). A cryptographic crate that is not selected in CRYPTOGRAPHY.md is banned by name when it appears.
- **Sources.** Only crates.io. A Git dependency fails the check.

`deny.toml` at the root of the repository implements these parts:

- `[graph] all-features = true`, so a dependency of one feature or one target is also checked.
- `unmaintained = "all"`, `unsound = "all"`, and `yanked = "deny"`.
- The license allow-list has only the licenses that the dependencies use: `Apache-2.0`, `Apache-2.0 WITH LLVM-exception`, `MIT`, `MPL-2.0`, and `Unicode-3.0`. A new license is added with the dependency that needs it. The workspace crates are checked too.
- `wildcards = "deny"` with `allow-wildcard-paths = true`: the workspace crates refer to each other by path, and they are not published.
- **Exception.** RUSTSEC-2026-0374: `basic-toml` 0.1.10 is unmaintained and has no safe upgrade. It comes only through UniFFI 0.33.0, `uniffi_bindgen`, and `askama` 0.16.1, which generate the binding templates at build time. The user approved the exception until 28 February 2027 ([§10](#10-open-items)).

Other checks:

- `cargo vet` records an audit for each dependency version. The audit of a cryptographic crate refers to the evaluation of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria). Imported audit sets of other organizations are an open item ([§10](#10-open-items)). `cargo vet init` wrote `supply-chain/` with an exemption (`safe-to-deploy`) for each of the 86 crates of `Cargo.lock` on 30 November 2026. An exemption is not an audit: it records the baseline, and a new or updated crate needs an audit. `supply-chain/` imports no audit set.
- `cargo shear` fails on a dependency that no crate uses.
- `cargo geiger` gives the volume of `unsafe` in each dependency. This is an input to criterion 8 of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria). It is a report, not a gate.
- **Release feature check.** No test feature (test RNG, test profiles) is in a release build ([AGENTS.md](../AGENTS.md#invariants), invariant 10). The check fails if such a feature is present. The user selected this rule: a test feature is a Cargo feature whose name starts with `test-`, for example `test-rng` or `test-profiles`. `tools/check_release_features.py` reads the normal dependency graph of `pact-ffi` for each target from `cargo tree` and fails when an enabled feature has this prefix. `pact-ffi` is the release artifact, and the packaging scripts build it with its default features. Cargo resolves features without regard to the profile. The script fails closed when `cargo tree` fails.

### 3.6. Dynamic analysis in CI

These checks are not static, but CI runs them with the static checks:

- **Miri** runs the unit tests of `pact-types`, `pact-codec`, `pact-crypto`, `pact-protocol`, and `pact-policy` on each pull request. A separate run in `pact-ffi` checks the Rust tests in `storage::transfer`. These tests call the slot ABI from Rust. Miri does not run Swift, Kotlin or SQLite.
- **Fuzzing** runs on a schedule, not on each pull request. A short run of each target on each pull request checks that the targets build and run.
- Miri and `cargo-fuzz` need a nightly toolchain. CI pins a dated nightly in these jobs only. The release build uses the stable toolchain of `rust-toolchain.toml`.
- **The nightly pin.** The user selected `nightly-2026-11-28` (1.102.0-nightly, commit `c82ce1563` of 27 November 2026). It has the `miri` component on Linux x86_64 and macOS arm64. On 30 November 2026, `cargo miri test` passed on the five crates.
- **Fuzz targets.** The `system_confirmation` target checks both permitted Android map orders and rejects other encodings of the test prompt. The `vault_cbor` target checks deterministic local CBOR decoding against the canonical writer. The `approval_request` target checks that each request payload that the decoder accepts is the single permitted encoding of its value. The `signed_request` target does the same for the `ToBeSigned` bytes of a signed request. It calls `SignedRequest::decode_unverified`, which only a build with `--cfg fuzzing` compiles, so the release build has no decoder without the signature check. `tools/fuzz.sh <seconds>` runs each target with its own time budget.

## 4. Android

### 4.1. Tools

| Tool | Version | Use |
| --- | --- | --- |
| Kotlin compiler | 2.4.21 | Compiler warnings |
| Android Lint | 32.5.3 (from AGP 9.5.3) | Android, Kotlin, and Compose checks |
| Compose lint checks (Slack) | `com.slack.lint.compose:compose-lint-checks` 1.6.1 | Compose rules, added with `lintChecks` |
| ktfmt | `org.jetbrains.kotlinx:ktfmt` 0.65.1 (Kotlin language style) | Formatting |
| ktfmt Gradle plugin | `com.ncorti.ktfmt.gradle` 0.29.0 | Runs ktfmt from Gradle |
| detekt | `dev.detekt` 2.0.0-alpha.7 | Advisory static analysis ([§4.5](#45-detekt-advisory)) |
| CodeQL | `github/codeql-action` 4.39.5 | Kotlin analysis ([§6.5](#65-codeql)) |

- The ktfmt project moved from `facebook/ktfmt` to `Kotlin/ktfmt`. The Maven group changed from `com.facebook` to `org.jetbrains.kotlinx`. The old group stops at 0.64.
- The Compose lint checks 1.6.1 were built with lint 32.4.1. They load and report findings in lint 32.5.3.

### 4.2. Kotlin compiler

A convention plugin in `build-logic` sets these options for each module:

- `allWarningsAsErrors = true`.
- `extraWarnings = true`. The Kotlin documentation does not mark this option experimental.
- `explicitApi()` in the `:core:*` modules. Each declaration states its visibility, so a `:core` module exposes only what a feature module needs.
- **The generated bindings.** The UniFFI 0.33.0 Kotlin file does not state the visibility and the return type of each declaration. It also has redundant `Unit` return types and a `var` that can be a `val`, which `extraWarnings` reports. The explicit API mode applies to a whole module, so `:core:ffi` uses `explicitApiWarning()`, and `allWarningsAsErrors` makes each of these warnings an error in the hand-written sources. `tools/packaging/generate-bindings.sh` adds these four diagnostics to the `@file:Suppress` line of the generated file only: `NO_EXPLICIT_VISIBILITY_IN_API_MODE_WARNING`, `NO_EXPLICIT_RETURN_TYPE_IN_API_MODE_WARNING`, `REDUNDANT_RETURN_UNIT_TYPE`, and `CAN_BE_VAL`. The `--check` mode of the script includes this line.
- The unused return value checker (`-Xreturn-value-checker`) is experimental in Kotlin 2.4. Pact does not use it ([§10](#10-open-items)).

Gradle runs with `--warning-mode=fail` in CI, so a deprecated Gradle API fails the build.

### 4.3. Android Lint

The convention plugin sets:

```kotlin
lint {
    warningsAsErrors = true
    abortOnError = true
    checkAllWarnings = true
    checkReleaseBuilds = true
}
```

- AGP 9.5 always writes the SARIF report and deprecates the `sarifReport` option, so the build does not set it.
- The `:app` module also sets `checkDependencies = true`. `./gradlew :app:lintRelease` then analyzes the library modules from `:app` in one run. A `lintRelease` of each module repeats this analysis.
- `checkAllWarnings` turns on the checks that are off by default. A check that does not apply to Pact is disabled in `lint.xml`, with the reason in an XML comment. Two exceptions in `lint.xml` are scoped by path: `InvalidPackage` for the JNA artifact, which refers to `java.awt` for the desktop, and `SyntheticAccessor` for the generated Kotlin bindings. `ComposeCompositionLocalUsage` permits only `LocalStatusColors`, the status colors of the theme.
- There is no `lint-baseline.xml` ([§1](#1-rules-for-checks), rule 3).
- CI runs `:app:lintRelease`, because R8 and the release manifest change what Lint sees.
- The SARIF report goes to GitHub code scanning.

### 4.4. ktfmt

- The ktfmt Gradle plugin applies the Kotlin language style to each module, to the Gradle scripts in the directory of each project, and to the sources and the build script of `build-logic/convention`. `build-logic/settings.gradle.kts` is not checked. The plugin 0.29.0 uses ktfmt 0.65.1 by default.
- **The plugin is applied only on request.** The plugin 0.29.0 calls `Configuration.setVisible`, which Gradle 9.9.3 deprecates, so a build that applies it fails with `--warning-mode=fail` ([§4.2](#42-kotlin-compiler)). The convention plugin applies it only when the Gradle property `pact.ktfmt=true` is set, as for detekt ([§4.5](#45-detekt-advisory)). The user selected this solution.
- CI runs `./gradlew -Ppact.ktfmt=true ktfmtCheck` as a separate step, without `--warning-mode=fail`. A contributor runs `./gradlew -Ppact.ktfmt=true ktfmtFormat` or the lefthook hook ([§7.1](#71-local-hooks)).
- The generated UniFFI Kotlin file in `:core:ffi` is excluded.

### 4.5. detekt (advisory)

The user approved detekt 2.0.0-alpha.7 as an advisory check. Its compatibility table lists Kotlin 2.4.21, Gradle 9.9.3, and AGP 9.5.3. detekt 1.23.8 is not an option: it embeds the Kotlin 2.0 compiler and gives false results on newer Kotlin metadata.

- The convention plugin applies `dev.detekt` only when the Gradle property `pact.detekt=true` is set. Only the detekt CI job sets it. The plugin is then not on the classpath of the release build, and its deprecation warnings cannot fail a build with `--warning-mode=fail`.
- The plugin uses `buildUponDefaultConfig = true` and `ignoreFailures = true`. The configuration file is `config/detekt/detekt.yml`.
- `detekt.yml` sets the size and complexity limits of [§8](#8-size-and-complexity-limits). It turns off `MaxLineLength`, because ktfmt owns the line width. `FunctionNaming` ignores functions with the `@Composable` annotation, because a composable function has a name in PascalCase.
- The CI job runs detekt with type resolution. The job is not a required check. Its SARIF report goes to GitHub code scanning.
- An alpha release can change the configuration format and the rule names. When detekt 2.0 has a stable release, the job becomes blocking ([§10](#10-open-items)).
- **Implementation.** The plugin `pact.detekt` is a class in `build-logic/convention/src/detekt/kotlin`. `build-logic` adds this source directory and the dependency on `dev.detekt:detekt-gradle-plugin` only when `pact.detekt=true`, so a build without the property does not have the detekt plugin on its classpath. It is a class, not a precompiled script, because `kotlin-dsl` finds precompiled scripts only in the source directories that exist when it is applied. ktfmt checks the directory in each build with `-Ppact.ktfmt=true`.
- The modules run `detektMain` and `detektTest` with type resolution. The root task `detektReportMerge` merges the SARIF reports into `build/reports/detekt/detekt.sarif`, with paths relative to the root of the repository. The generated UniFFI file is excluded.
- `detektMain` runs `detektDebug` and `detektRelease`, and both analyze `src/main`. Only the reports of the tasks whose names do not contain `Release` go into the merged report, so each finding occurs once. No module has a source set of the release build type. A change that adds one MUST also merge its report.
- detekt 2.0.0-alpha.7 does not declare the dependency of `detekt<Variant>` on `ksp<Variant>Kotlin`, although the classpath contains the classes that KSP generates. Gradle rejects this implicit dependency, so the plugin adds it.
- On 1 December 2026, detekt gave three advisory findings on the skeleton, all in `:core:ffi`. `AbstractClassCanBeInterface` is fixed: the Hilt module is an interface, and the dispatcher provider is an `object`. `InjectDispatcher` and `SwallowedException` have item-level suppressions ([§8.3](#83-exceptions)). The dispatcher provider is the injection point that the rule asks for. An exception of the bindings can contain a message from the core. `callCore` does not keep it as a cause. `PactCoreException` has only a category, so a log of it cannot contain request data.

### 4.6. Module rules

A task in `build-logic` checks the module graph of [PLATFORM-STACK.md §3.7](PLATFORM-STACK.md#37-module-structure): a `:feature:*` module depends only on `:core:*` modules, and only `:core:ffi` contains the `.so` files and the UniFFI bindings. The task fails the build on a violation. No library is necessary for this check.

### 4.7. MTE mode and exported activities

A task in `build-logic`, `verify<Variant>MemtagMode`, reads the merged manifest of each variant of `:app`. The `<application>` element MUST have `android:memtagMode="sync"`, and no other element, for example a `<process>`, can set a different mode ([ARCHITECTURE.md §14.10](ARCHITECTURE.md#1410-parser-and-mte)). The task reads the merged manifest, so it also sees the manifest of a library or a source set. `package<Variant>`, `bundle<Variant>`, and `assemble<Variant>` depend on the task, so an APK, an App Bundle, and an installation through `install<Variant>` are covered. The parser refuses a document type. The tests of `build-logic` cover the check. The check does not show that a device enforces MTE.

A second task, `verify<Variant>ExportedActivities`, reads the same merged manifest. Exactly one `<activity>` or `<activity-alias>` MUST have `android:exported="true"`, because the application has one activity with the screen protection of its window ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)). A library manifest that adds a second exported activity, for example `androidx.activity.ComponentActivity` of `compose-ui-test-manifest` or the `PreviewActivity` of `ui-tooling` in the debug build, fails the build. The debug manifest of `:app` removes these two activities. The same tasks depend on it, and the tests of `build-logic` cover it.

## 5. iOS

### 5.1. Tools

| Tool | Version | Use |
| --- | --- | --- |
| Swift compiler | 6.4.2 (Xcode 27.2) | Compiler diagnostics |
| `swift format` | 6.4.4 (in the Xcode 27.2 toolchain) | Formatting and lint |
| SwiftLint | 0.65.1, through the `SwiftLintPlugins` package 0.65.1 | Rules that `swift format` does not have ([§5.4](#54-swiftlint)) |
| Xcode sanitizers | Xcode 27.2 | Address Sanitizer and Thread Sanitizer in a test plan |

### 5.2. Swift compiler

The Xcode targets and the Swift packages use the same settings:

| Setting | Xcode build setting | SwiftPM |
| --- | --- | --- |
| Warnings are errors | `SWIFT_TREAT_WARNINGS_AS_ERRORS = YES` | `.treatAllWarnings(as: .error)` |
| Strict memory safety (SE-0458) | `SWIFT_STRICT_MEMORY_SAFETY = YES` | `.strictMemorySafety()` |
| `ExistentialAny` | `SWIFT_UPCOMING_FEATURE_EXISTENTIAL_ANY = YES` | `.enableUpcomingFeature("ExistentialAny")` |
| `MemberImportVisibility` | `SWIFT_UPCOMING_FEATURE_MEMBER_IMPORT_VISIBILITY = YES` | `.enableUpcomingFeature("MemberImportVisibility")` |
| `InternalImportsByDefault` | `SWIFT_UPCOMING_FEATURE_INTERNAL_IMPORTS_BY_DEFAULT = YES` | `.enableUpcomingFeature("InternalImportsByDefault")` |

- The Swift 6 language mode, the strict concurrency checks, and `SWIFT_APPROACHABLE_CONCURRENCY` are in [PLATFORM-STACK.md §4.3](PLATFORM-STACK.md#43-language-and-concurrency).
- Strict memory safety gives a warning for each unsafe construct that is not marked with `unsafe`. This is the Swift side of invariant 11. Some system APIs take unsafe pointers, for example the Keychain function `SecItemCopyMatching` in `PactPlatform`. Each such call is marked with `unsafe` and has a comment that states why it is safe.
- **The generated target.** The `PactCoreFFI` package has three targets: the `binaryTarget` with the Rust XCFramework, a source target that contains only the generated UniFFI Swift file, and the target with the hand-written wrapper. A `binaryTarget` has no Swift settings, and the generated file uses unsafe pointers without the `unsafe` marker. In the generated target only, the diagnostic group `StrictMemorySafety` stays a warning: `.treatWarning("StrictMemorySafety", as: .warning)` after `.treatAllWarnings(as: .error)`. The later setting wins, so the order is important. The generated file also exposes the types of its C module in public API, so it does not compile with `InternalImportsByDefault`: the feature is off in the generated target only. The generated file names the protocol of a foreign trait (`SecureStorageProvider`) without `any`, so it does not compile with `ExistentialAny`: that feature is also off in the generated target only. `MemberImportVisibility` is on there. The wrapper target has no exception.
- Each upcoming feature is checked against the generated UniFFI code before it is turned on. If the generated code does not compile, the feature stays off in the generated target only, and [§10](#10-open-items) records it.
- The exact names of the Xcode build settings come from the Xcode 27 build settings reference. In Xcode 27.2, the compiler command of the application target has `-warnings-as-errors`, `-strict-memory-safety`, and `-enable-upcoming-feature` with each of the three features.

### 5.3. swift format

- `swift format lint --strict` runs in CI. `--strict` makes each lint finding an error.
- `.swift-format` turns on these opt-in rules: `NeverForceUnwrap`, `NeverUseForceTry`, `NeverUseImplicitlyUnwrappedOptionals`, `AllPublicDeclarationsHaveDocumentation`, `ValidateDocumentationComments`.
- `AllPublicDeclarationsHaveDocumentation` applies to the `public` API of the local packages. The application target has no `public` declarations.
- The generated UniFFI Swift file is excluded.

### 5.4. SwiftLint

The user selected SwiftLint 0.65.1. It adds rules that `swift format` and the compiler do not have.

- **Installation.** The `SwiftLintPlugins` package at `exact: "0.65.1"` gives a command plugin. The package `apps/ios/Tools` depends on it, and `apps/ios/lint.sh` runs the plugin. CI runs it ([§7.2](#72-ci-gates)). No lefthook hook runs SwiftLint. It is not a build-tool plugin, so a SwiftLint failure does not stop a local build.
- **Rules.** `.swiftlint.yml` uses `only_rules`. A rule that `swift format` also has, or a style rule that can conflict with the formatter, is not in the list. `swift format` `NeverForceUnwrap` also reports force casts, so `force_cast` is not in the list.
- **Custom rules.** `only_rules` contains `custom_rules`; without it, the custom rules do not run. Each custom rule is a regular expression with the severity `error`:
  - no `print(`, `debugPrint(`, `dump(`, or `NSLog(` in non-test code;
  - no `privacy: .public` in a `Logger` call, and no `Logger` interpolation without an explicit `privacy:` argument. The rule recognizes a call on a name that ends with `logger` or `Logger`, so a logger has such a name. `os.Logger` shows a scalar value, such as an amount, as public by default, so each interpolation states its privacy ([PLATFORM-STACK.md §4.7](PLATFORM-STACK.md#47-platform-frameworks): release builds log no request data). A regular expression checks one line only, so review checks a multi-line call;
  - no `UserDefaults` and no `@AppStorage`, because the Rust vault owns the state ([ARCHITECTURE.md §10](ARCHITECTURE.md#10-local-storage));
  - no `fatalError(` in non-test code, except in the composition root with a reason.
- **Built-in rules:** `fatal_error_message`, `discouraged_optional_boolean`, `weak_delegate`, `unowned_variable_capture`, and the size and complexity rules of [§8](#8-size-and-complexity-limits): `type_body_length`, `function_body_length`, `closure_body_length`, `function_parameter_count`, `cyclomatic_complexity`, `nesting`, `large_tuple`. `file_length` and `line_length` are not in the list ([§8.1](#81-limits)).
- **Analyzer rules:** the `analyzer_rules` key lists `unused_import` and `unused_declaration`. `swiftlint analyze` runs them in CI with the compiler log of the CI build.
- **`apps/ios/analyze.sh`** does a clean `build-for-testing` of the scheme `Pact` in the test plan configuration `Default` on a simulator, then runs `swiftlint analyze --strict` with that log through the SwiftLint command plugin. A generic simulator destination also builds x86_64, and the XCFramework has only the arm64 simulator slice, so the script uses a concrete simulator. On 1 December 2026, the command plugin ran the analyzer on 18 files, and an unused import in a probe file made it fail. The log does not contain the tests of the Swift packages and the package manifests, so the analyzer does not check them.
- **Swift 6.4 support.** SwiftLint 0.65.1 was released on 2026-08-21, before Xcode 27. Its parser is SwiftSyntax. It parses the Swift 6.4 sources of the application skeleton, and each custom rule reports a probe file. If a later Swift 6.4 source does not parse correctly, the job is advisory until a SwiftLint release supports Swift 6.4 ([§10](#10-open-items)).
- **Custom rules and line feeds.** SwiftLint compiles a custom regular expression with "dot matches line separators". A rule that checks one line excludes the line feed explicitly, for example with `[^\n]*` in place of `.*`.

### 5.5. Sanitizers

- A test plan configuration runs the unit tests with Address Sanitizer. A second configuration runs them with Thread Sanitizer.
- `apps/ios/Pact.xctestplan` is the test plan of the scheme `Pact`. It has three configurations: `Default`, `Address Sanitizer`, and `Thread Sanitizer`. `apps/ios/test.sh` runs `Default`. `apps/ios/sanitize.sh address|thread` runs one sanitizer configuration for the application target. A Swift package has no test plan, so the script runs the tests of each package with `-enableAddressSanitizer YES` or `-enableThreadSanitizer YES`. On 1 December 2026, both sanitizer runs passed on the simulator.
- The Rust static library is not instrumented. The sanitizers check the Swift code and the calls into the generated bindings. Miri checks the Rust code without FFI and the Rust tests of the slot ABI ([§3.6](#36-dynamic-analysis-in-ci)).
- The Clang static analyzer (`xcodebuild analyze`) is not used. It checks C and Objective-C code, and Pact has no such code in the application.

### 5.6. Enhanced Security

The application target enables Enhanced Security with enforced memory tagging ([ARCHITECTURE.md §13.5](ARCHITECTURE.md#135-process-protection)). Soft mode MUST NOT stay in the release configuration by accident, so a check refuses it.

- `tools/check_enhanced_security.py` reads `apps/ios/Pact/Pact.entitlements`. Each key of the table in ARCHITECTURE.md §13.5 MUST have its exact value. Each other key that starts with `com.apple.security.hardened-process`, for example the soft-mode key, is refused with each value. Keys of other areas are permitted.
- The script refuses a conditional value of a checked build setting in `project.pbxproj`, for example `CODE_SIGN_ENTITLEMENTS[sdk=iphonesimulator*]` or `[arch=arm64]`. The project has no `.xcconfig` file.
- The script reads the configurations of the project from `xcodebuild -list -json`. Debug and Release MUST be present. For each configuration and for the SDKs `iphoneos` and `iphonesimulator`, it reads the build settings of the target `Pact` from `xcodebuild -showBuildSettings -json`. `ENABLE_ENHANCED_SECURITY` MUST be `YES`, `CODE_SIGN_ENTITLEMENTS` MUST be `Pact/Pact.entitlements`, and `CODE_SIGN_ALLOW_ENTITLEMENTS_MODIFICATION` MUST NOT be `YES`.
- `apps/ios/check-enhanced-security.sh` runs the script, then builds the configuration Release for a generic iOS device without signing. The build shows that the application links with the prebuilt Rust XCFramework. The executable MUST have only the `arm64` slice, because the XCFramework has no `arm64e` slice. A signed device build needs a provisioning profile, so the check does not read the signed entitlements of a device build.
- The unit tests of the script are in `tools/test_check_enhanced_security.py`. The `repo` job runs them on Linux without Xcode.
- The check does not show that a device enforces memory tagging. The device tests of [ARCHITECTURE.md §17.4](ARCHITECTURE.md#174-device-tests) do that.

## 6. Repository

The tools in this section run on GitHub and on the computers of contributors. They are development tools, not product endpoints. The applications do not connect to them, so invariant 13 does not apply.

### 6.1. Licenses

- `reuse lint` (REUSE tool 6.3.0) checks that each file has license and copyright information. CI runs the `fsfe/reuse` container image by its digest, because the image of `fsfe/reuse-action` 6.0.0 has only the major version 6 tag. Dependabot does not update this digest, so a REUSE update changes it by hand.
- The change that adds the check also adds `LICENSES/MPL-2.0.txt` and `REUSE.toml`. `LICENSE` stays for the repository host.
- `REUSE.toml` gives the license for files that cannot carry a comment: the JSON files, `Cargo.lock`, `Package.resolved`, the JSON test vectors, images, and screenshot references. It does the same for the files that Xcode and Gradle write (the project file, the scheme, the wrapper properties, and the dependency verification files) and for the generated UniFFI bindings, because `tools/packaging/generate-bindings.sh --check` compares them byte for byte. It also gives the copyright text for all files, so a source file needs only the `SPDX-License-Identifier` line of [AGENTS.md](../AGENTS.md#conventions). A file that can carry a comment and has no such line fails `reuse lint`. A Markdown file has the line in an HTML comment. The copyright text is `2026 The Pact contributors`.
- The Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`) is a copy from Gradle under Apache-2.0. `REUSE.toml` states this, and `LICENSES/Apache-2.0.txt` has the license text.
- A source file that contains the license line as test data puts it between `REUSE-IgnoreStart` and `REUSE-IgnoreEnd` comments.
- `AGENTS.md`, `README.md`, and this document quote the `SPDX-License-Identifier` line as an example. REUSE cannot parse the quote as a license expression. For these three files, `REUSE.toml` overrides the information in the file text.

### 6.2. Spelling and links

- `typos` 1.52.2 checks each text file. `_typos.toml` excludes the test vectors, the armored PGP keys of Gradle dependency verification, and the hexadecimal strings, and it lists the cryptographic terms.
- lychee 0.24.2 checks the relative links and the section anchors of the Markdown documents ([AGENTS.md](../AGENTS.md#verification)). The blocking job is offline. A scheduled job checks the external links and is not blocking.
- lychee 0.24.2 with `--offline` and `--include-fragments` checks the anchors of local Markdown files: a test on 30 November 2026 found a missing anchor, a missing file, and a missing anchor in the same file. No separate check script is necessary. lychee compares an anchor without case.

### 6.3. Workflows

- `actionlint` 1.7.12 checks the syntax and the expressions of the GitHub Actions workflows.
- `zizmor` 1.33.1 checks their security: template injection, unpinned actions, excessive permissions, dangerous triggers, and cache poisoning.
- The `repo` job installs typos, lychee, actionlint, and zizmor from their GitHub release archives. It checks the SHA-256 digest of each archive before it uses the tool.
- zizmor runs with `--offline`. The audits that need the GitHub API do not run.
- Each workflow sets `permissions: {}` at the top and gives each job only the permissions that it needs. Signing credentials are not available to these jobs ([ARCHITECTURE.md §17.6](ARCHITECTURE.md#176-supply-chain)).
- A job that uploads SARIF has `security-events: write`, with an inline comment that states the reason. zizmor with `--persona=pedantic` reports a permission without such a comment.
- `.github/actionlint.yaml` declares the runner label `xcode-27`. actionlint 1.7.12 is older than this GitHub-hosted label and reports it as unknown.
- Each `gradle/actions/setup-gradle` step sets `cache-provider: basic`, the MIT-licensed cache provider. The default provider uses a library that is not open source.
- The `codeql` job restores the Gradle cache with `cache-read-only: true`. It does not save the cache. Fewer downloads from Maven Central decrease the HTTP 429 answers.

### 6.4. Secrets

GitHub secret scanning and push protection are on for the repository. The repository is public, so these features are available without a separate tool. Pact does not use `gitleaks-action`, because its license is not an open-source license.

### 6.5. CodeQL

`github/codeql-action` 4.39.5 analyzes:

- **Rust.** CodeQL supports the Rust editions 2021 and 2024. It does not support nightly features.
- **Kotlin.** CodeQL supports Kotlin 1.8.0 to 2.4.2x. `build-mode: none` does not analyze Kotlin, so the job builds the application with `build-mode: manual`.
- **GitHub Actions** workflows.
- **Swift is not analyzed yet.** CodeQL lists Swift 5.4 to 6.3, and Pact uses Swift 6.4 ([§10](#10-open-items)).

An open CodeQL alert of high or critical severity blocks a release.

`.github/workflows/codeql.yml` runs on each pull request, on `main`, and weekly. It has one matrix entry for each language. Rust and the workflows use `build-mode: none`. For Kotlin, the job compiles `compileDebugKotlin` and `compileDebugUnitTestKotlin` with the Gradle cache off, so CodeQL sees each compilation. These tasks do not need cargo-ndk.

### 6.6. Dependency updates

Dependabot opens pull requests for Cargo, Gradle, Swift packages, and GitHub Actions. A Dependabot pull request is a proposal. A merge is a dependency change: it needs the approval of the user, and a cryptographic dependency needs the evaluation of [CRYPTOGRAPHY.md §14.1](CRYPTOGRAPHY.md#141-selection-criteria). Dependabot is part of GitHub, so it adds no third-party service. Dependabot proposes a release only 7 days after its publication (`cooldown`). `.github/dependabot.yml` has the ecosystem of each build file that exists: `github-actions`, `cargo` at the root, `gradle` in `apps/android`, and `swift` in `apps/ios/Tools`, which has the only remote Swift package. A Gradle update also needs new dependency verification entries, and a Cargo update needs a `cargo vet` audit, so a Dependabot pull request fails CI until a contributor adds them.

### 6.7. Comments

The code has no comments. A name, a type, a test, or a document says what a comment would say. A decision goes into an architecture decision record in `docs/adr/` and into the register of [ARCHITECTURE.md §20](ARCHITECTURE.md#20-architecture-decision-register). A defect or a workaround goes into an issue. `tools/check_comments.py` enforces the rule in each source and configuration file that git tracks: Rust, Swift, Kotlin, Gradle scripts, Go, C headers, Python, shell, TOML, YAML, XML, ProGuard rules, and properties files. The generated bindings and the files that tools write are not checked.

These comments are permitted, because a tool or a rule needs them:

- Documentation comments (`///`, `//!`, `/** */`) and Python docstrings. `missing_docs` requires them in three crates ([§3.2](#32-compiler-and-rustdoc-lints)).
- The SPDX license line, and the change notice of an Apache-2.0 file ([§6.1](#61-licenses)).
- A `SAFETY:` comment before an `unsafe` block ([§3.3](#33-clippy)).
- A tool directive, for example `swiftlint:`, `swift-tools-version`, `check-size:`, `noqa`, or `zizmor:`.
- The reason of a suppression ([§1](#1-rules-for-checks), rule 3): a comment on the line of the suppression or directly above it, and each comment in `_typos.toml`.
- The version comment of a GitHub Action that is pinned by its commit SHA ([§1](#1-rules-for-checks), rule 5).

The comments that existed before the rule are in `tools/comment_budget.json`, as a count of comment lines for each file. The check fails when a file has more comment lines than its budget; a file that is not in the budget has a budget of 0. The check also fails when a file has fewer comment lines than its budget, so the budget only goes down: `python3 tools/check_comments.py --update` writes the lower counts and refuses to raise one. `python3 tools/check_comments.py --list` prints each counted comment. The project skill `/delete-comment` removes the remaining comments in steps.

## 7. Local hooks and CI gates

### 7.1. Local hooks

The user selected lefthook 2.2.4. `lefthook.yml` at the root sets `min_version: 2.2.4` and `no_auto_install: true`, so only `lefthook install` changes the git hooks. A contributor installs lefthook 2.2.4 and runs `lefthook install` once. A command of the table that needs the Rust, Kotlin, or Swift tools goes into `lefthook.yml` with the first code of that language.

| Hook | Commands | Files |
| --- | --- | --- |
| `pre-commit` | `typos` and `tools/check_size.py` on the staged files; `tools/check_comments.py`; `cargo fmt --all --check`, the ktfmt check, and `apps/ios/format.sh --check` when a staged file is in their language | The staged files; each formatter checks the whole project of its language |
| `pre-push` | The two `cargo clippy` runs of `rust-lint` when a pushed file is a Rust source, a TOML file, or `Cargo.lock`; `reuse lint`; the offline link check | The workspace |

The hooks run only fast checks. Android Lint, the iOS build, Miri, and CodeQL run only in CI.

`lefthook.yml` has each command of the table. A pre-commit job runs only when a staged file matches its glob: `cargo fmt --all --check` for `*.rs`, `./gradlew --quiet -Ppact.ktfmt=true ktfmtCheck` in `apps/android` for `*.kt` and `*.kts`, and `./format.sh --check` in `apps/ios` for `*.swift`. The formatters check the whole project of their language. The pre-push hook runs the two `cargo clippy` runs of the `rust-lint` job when a pushed file matches `*.{rs,toml,lock}`.

### 7.2. CI gates

The `repo` job also runs the [capsule and quorum reference tests](CAPSULE-FORMAT.md#reproduce-the-reference-capsule) and the [second-device exchange](RECIPIENT-KEY-LIFECYCLE.md#second-device-introduction) with Go 1.27.4.

| Job | Runner | Commands | Blocking |
| --- | --- | --- | --- |
| `rust-lint` | Linux | `cargo fmt --check`; `cargo clippy` with `-D warnings` ([§3.3](#33-clippy)); `cargo doc` with `RUSTDOCFLAGS="-D warnings"` | Yes |
| `rust-test` | Linux | `cargo test --workspace --locked`, format, Clippy and tests of the isolated Stage B exchange, `tools/packaging/generate-bindings.sh --check`, and a check of the vault provider exports in the host library | Yes |
| `rust-supply-chain` | Linux | Cargo deny for the workspace and the separate Stage B graph, `cargo vet --locked`; `cargo shear`; the release feature check ([§3.5](#35-supply-chain)) | Yes |
| `rust-miri` | Linux, pinned nightly | Miri on the crates of [§3.6](#36-dynamic-analysis-in-ci) | Yes |
| `rust-fuzz-smoke` | Linux, pinned nightly | A short run of each fuzz target | Yes |
| `android-lint` | Linux | Stage B debug and test builds, unit tests and Lint. Both apps use the ktfmt check with `-Ppact.ktfmt=true`; `:app:lintRelease`; the build with `allWarningsAsErrors` and `--warning-mode=fail`; the module rules | Yes |
| `android-test` | Linux | `testDebugUnitTest`; `verifyRoborazziDebug`; `assembleRelease` and `bundleRelease` with R8, the 16 KB alignment check of the APK and of the APKs that bundletool makes from the App Bundle, and the MTE mode and exported activity checks ([§4.7](#47-mte-mode-and-exported-activities)); the tests of `build-logic` | Yes |
| `android-detekt` | Linux | detekt with type resolution | No |
| `ios-lint` | macOS, Xcode 27.2 | `swift format lint --strict`; the build with warnings as errors; `swiftlint lint --strict`; `swiftlint analyze`; the Enhanced Security check ([§5.6](#56-enhanced-security)) | Yes, after the check of [§5.4](#54-swiftlint) |
| `ios-test` | macOS, Xcode 27.2 | Stage B simulator tests, `apps/ios/test.sh`; `apps/ios/sanitize.sh address`; `apps/ios/sanitize.sh thread` ([§5.5](#55-sanitizers)) | Yes |
| `repo` | Linux | `reuse lint`; `typos`; the offline link check; `actionlint`; `zizmor`; `tools/check_size.py`; `tools/check_comments.py` ([§6.7](#67-comments)); the unit tests of `tools/` ([§8.2](#82-file-length-check), [§5.6](#56-enhanced-security)); the unit tests of the agent hooks ([AGENTS.md](../AGENTS.md#agent-hooks-and-subagents)) | Yes |
| `codeql` | Linux | Rust, Kotlin, and GitHub Actions | Alerts are triaged; high and critical alerts block a release |
| `fuzz`, `links-external` | Linux, schedule | Long fuzzing; external links | No |

The workflows are in `.github/workflows/`: `rust.yml` (`rust-lint`, `rust-test`, `rust-supply-chain`, `rust-miri`, `rust-fuzz-smoke`), `android.yml` (`android-lint`, `android-test`, `android-detekt`), `ios.yml` (`ios-lint`, `ios-test`), `repo.yml`, `codeql.yml`, and `scheduled.yml` (`fuzz` daily, `links-external`). Facts of the implementation:

- The stable toolchain comes from `rust-toolchain.toml` (`rustup toolchain install`). The Cargo tools are installed with `cargo install --locked --version`. The Rust jobs have no cache action.
- A new push cancels the older run of the same pull request. A run on `main`, a scheduled run, and a manual run are not cancelled.
- A pull request from a fork has a read-only token, so its SARIF upload fails. The upload steps have `continue-on-error: true`, so the upload does not decide the result of `android-lint`.
- The Kotlin build of the `codeql` job runs with `--no-daemon` and the in-process Kotlin compiler, so the CodeQL tracer sees each compilation.
- Clippy runs for the Linux host target only. The workspace has no code under `cfg(target_os = …)` on 1 December 2026; the change that adds such code also lints it for its target.
- `android-lint` runs `./gradlew --warning-mode=fail assembleDebug :app:lintRelease checkModuleRules` after the ktfmt step. It installs JDK 21 with `actions/setup-java` 6.3.0, Gradle caching with `gradle/actions/setup-gradle` 6.4.1, the platform `android-37.1` and the NDK with `sdkmanager`, and cargo-ndk 4.1.2. The user approved the two actions. The Lint and detekt SARIF reports go to code scanning with `github/codeql-action/upload-sarif`.
- `android-test` installs the same tools as `android-lint`. It first runs the build logic tests with `--refresh-dependencies` to refresh the cached plugin metadata. Both builds report verification failures in detail and keep strict dependency verification. The job runs `testDebugUnitTest`, `verifyRoborazziDebug`, `assembleRelease`, and `./gradlew -p build-logic test` in four steps, each with `--warning-mode=fail`. A step runs also when an earlier test step failed, so one run reports each result. The committed screenshots were not recorded on Linux. On 1 December 2026, `verifyRoborazziDebug` passed with them on Linux in CI.
- `android-detekt` and the two scheduled jobs have `continue-on-error: true`.
- `ios-lint` runs on the GitHub-hosted image `xcode-27` (selected by the user), which has Xcode 27.2 and the iOS 27.2 simulator. It builds the XCFramework, runs `apps/ios/format.sh --check` and `apps/ios/lint.sh`, then `apps/ios/analyze.sh`, whose clean build has warnings as errors, and then `apps/ios/check-enhanced-security.sh`.
- On 1 December 2026, `rust-test`, `android-test`, and `ios-test` passed on `main`. `android-test` passed on its second attempt. The first attempt failed because Maven Central answered HTTP 429 (too many requests) for a Robolectric JAR file, and no test ran. If this occurs again, rerun the failed job.
- `ios-test` runs on the same image. It builds the XCFramework, then runs `apps/ios/test.sh` and the two sanitizer runs in three steps. A step runs also when an earlier test step failed.
- The `fuzz` job runs each target for 600 seconds; `rust-fuzz-smoke` for 30 seconds. They require the local vault CBOR fuzz target.

The change that adds a test suite adds its command to a test job. The release conditions of [ARCHITECTURE.md §17](ARCHITECTURE.md#17-security-verification-and-release-conditions) are separate from these gates.

## 8. Size and complexity limits

Small units are easier to review, to test, and to audit. A security review of a 400-line function is harder than a review of eight 50-line functions. The limits below apply to the three languages in the same way where the tools permit it.

### 8.1. Limits

A line count is the count of **code lines**: blank lines and lines that contain only a comment are not counted. Clippy `too_many_lines`, detekt `LongMethod` and `LargeClass`, the SwiftLint body-length rules, and `tools/check_size.py` count this way. Documentation comments therefore do not count against a limit.

Each tool reports a value that is greater than its configured value. The configured value is therefore the largest permitted value.

| Measure | Limit | Rust | Kotlin | Swift |
| --- | --- | --- | --- | --- |
| Line width | 100 characters | rustfmt `max_width` (default 100) | ktfmt (width 100) | `swift format` `lineLength` (default 100) |
| File | 400 code lines; 600 in a test file | `tools/check_size.py` ([§8.2](#82-file-length-check)) | `tools/check_size.py` | `tools/check_size.py` |
| Type body | 300 code lines | No tool; the file limit applies | detekt `LargeClass`, `allowedLines: 300` | SwiftLint `type_body_length`, warning 300 |
| Function body | 50 code lines | Clippy `too_many_lines`, `too-many-lines-threshold = 50` | detekt `LongMethod`, `allowedLines: 50` | SwiftLint `function_body_length`, warning 50 |
| Closure body | 40 code lines | No tool; the function limit applies | No tool; the function limit applies | SwiftLint `closure_body_length` (opt-in), warning 40 |
| Parameters | 5; 6 in a Kotlin constructor; parameters with a default value are not counted | Clippy `too_many_arguments`, `too-many-arguments-threshold = 6`, because the count includes `self` | detekt `LongParameterList`, `allowedFunctionParameters: 5`, `allowedConstructorParameters: 6`, `ignoreDefaultParameters: true` | SwiftLint `function_parameter_count`, warning 5, `ignores_default_parameters: true` |
| Complexity | Cognitive 15; cyclomatic 14 in Kotlin and 10 in Swift | Clippy `cognitive_complexity` (restriction), `cognitive-complexity-threshold = 15` | detekt `CognitiveComplexMethod` (turned on), `allowedComplexity: 15`; `CyclomaticComplexMethod`, `allowedComplexity: 14`, `ignoreSimpleWhenEntries: true` | SwiftLint `cyclomatic_complexity`, warning 10, `ignores_case_statements: true` |
| Block nesting in a function | 4 levels | Clippy `excessive_nesting`, `excessive-nesting-threshold = 6` (see below) | detekt `NestedBlockDepth`, `allowedDepth: 4` | SwiftLint `nesting` (declarations: type level 1, function level 2); no statement rule |
| Conditions in one expression | 3 | No tool | detekt `ComplexCondition`, `allowedConditions: 3` | No tool |
| Boolean fields or parameters | 3 | Clippy `struct_excessive_bools`, `fn_params_excessive_bools` (default 3) | No tool | No tool |
| Tuple members | 2 | No tool | No tool | SwiftLint `large_tuple`, warning 2 |

- **Warnings are errors.** `swiftlint lint --strict` and `-D warnings` make each warning value a limit. SwiftLint uses only the warning value. Clippy `too_many_lines` is in the pedantic group, which CI treats as errors ([§3.3](#33-clippy)).
- **Rust nesting.** `excessive_nesting` counts each block: a function body, a closure, an `unsafe` or `async` block, and a block in a `match` arm. It also counts each `impl`, `trait`, and inline `mod`. With the threshold 6, the body of a method in a top-level `impl` is at level 2 and permits 4 nested blocks. A free function permits 5. detekt and Rust therefore do not count the same way, and the limit is approximate.
- **Rust unit tests.** Unit tests MUST be in a separate file (`#[cfg(test)] mod tests;`). An inline `mod tests` adds a level of nesting and makes the source file longer.
- **Exhaustive `match` and `switch`.** A `match` over each message type or each error case is one decision, not many. Swift ignores `case` statements in the cyclomatic count, and Kotlin ignores simple `when` entries. How Clippy counts a large `match` is not verified. The first protocol code shows whether such a `match` needs an exception ([§10](#10-open-items), "Size limits on real code").
- **Rust lint levels.** `cognitive_complexity` is in the restriction group, so `[workspace.lints]` sets it to `deny` by name. `excessive_nesting` does nothing while its threshold is 0, so `clippy.toml` sets the threshold. The other Rust lints of the table are in groups that [§3.3](#33-clippy) already turns on.
- **Line width.** The formatter owns the line width. SwiftLint `line_length` and detekt `MaxLineLength` are off, because they duplicate the formatter and detekt's default (120) conflicts with it. rustfmt does not break long string literals, and it can leave long lines in macro calls and comments.
- **Kotlin is advisory.** detekt is the only tool that has the Kotlin limits for types, functions, parameters, complexity, and nesting, and detekt is advisory ([§4.5](#45-detekt-advisory)). Until it is blocking, review checks these limits in Kotlin. The file limit is blocking in Kotlin too.
- **Rust type sizes.** These Clippy lints keep their default limits: `large_enum_variant` (200 bytes), `result_large_err` (128 bytes), `large_types_passed_by_value` (256 bytes), `large_stack_arrays` and `large_futures` (16 KiB), `type_complexity` (250). `large_stack_frames` is renamed `large_unopt_stack_frames` in Rust 1.100. Its group, its configuration key, and its limit are an open item ([§10](#10-open-items)).

### 8.2. File length check

No Clippy lint, rustfmt option, or detekt rule limits the length of a file. SwiftLint `file_length` counts comment lines and has no separate limit for tests. One script does the check for the three languages, so the rule has one home, and SwiftLint `file_length` is off.

- `tools/check_size.py` uses the Python standard library only, like the agent hooks. It reads the `.rs`, `.kt`, and `.swift` files that git tracks. Its unit tests are next to it and run with `python3 -m unittest discover -s tools`.
- **Counting.** The script skips blank lines and lines that start with `//` after leading whitespace. A block comment counts only when `/*` starts a line after leading whitespace. The script follows nested block comments to the matching `*/`. A line that has code and a comment is a code line. With these rules, a `/*` in a string literal does not start a comment. If a block comment is still open at the end of the file, the script fails, so an error in the count cannot hide the rest of a file.
- **Test files.** A file has the test limit if a directory in its path is `tests` or `Tests`, or has a name that ends with `Tests`, or starts with `test` under `src/` (`src/test/`, `src/testFixtures/`), or is `src/androidTest/`. A file named `tests.rs` is also a test file. The match is exact, with case.
- **Generated code** is excluded by path: the UniFFI bindings in `:core:ffi` and in the generated Swift target ([§5.2](#52-swift-compiler)), and the build directories. The change that adds a generated source adds its path to the script.

### 8.3. Exceptions

An exception follows [§1](#1-rules-for-checks), rule 3: it applies to one item and states its reason in the source. Each lint of [§8.1](#81-limits) uses the form of its tool:

| Tool | Form of an exception |
| --- | --- |
| Clippy | `#[expect(clippy::<lint>, reason = "…")]` on the item. `expect` fails when the item no longer breaks the limit, so the exception does not stay after a refactor |
| detekt | `@Suppress("detekt:<RuleName>")` on the item, with a comment that states the reason. detekt 2.0.0-alpha.7 accepts the rule name with or without the prefix `detekt:`; the prefix shows the tool |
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
| Clang static analyzer | No C or Objective-C code in the applications |

## 10. Open items

| Item | What must be decided or checked |
| --- | --- |
| detekt 2.0 stable | Make `android-detekt` blocking when detekt 2.0 has a stable release; until then, check each alpha update for configuration changes |
| SwiftLint and Swift 6.4 | SwiftLint 0.65.1 parses the sources of the skeleton. Check again when the sources use newer Swift 6.4 syntax; if a source does not parse, the job is advisory until a later release |
| Kotlin return value checker | Turn on `-Xreturn-value-checker=check` when it is stable (announced for Kotlin 2.5) |
| ktfmt plugin and Gradle deprecations | Apply the ktfmt plugin in each build when a release no longer calls a deprecated Gradle API ([§4.4](#44-ktfmt)) |
| Miri and the cryptographic crates | Whether Miri runs the selected cryptographic crates (SIMD intrinsics, CPU feature detection) in an acceptable time; tests that Miri cannot run use `#[cfg_attr(miri, ignore)]` with a reason |
| SwiftLint analyze of the package tests | The command plugin runs `swiftlint analyze` with the compiler log of the Xcode project ([§5.4](#54-swiftlint)). The tests of the Swift packages are not in that log. Add them to the analysis with the logs of the package test builds, or accept the gap |
| `ExistentialAny` in the generated Swift | Turn the feature on in the generated target when a UniFFI release writes `any` for the protocol of a foreign trait ([§5.2](#52-swift-compiler)) |
| CodeQL for Swift | Add Swift when CodeQL supports Swift 6.4 |
| `cargo vet` exemptions | Replace the exemptions of the initial 86 crates with audits, first for the crates in the dependency graph of `pact-ffi` ([§3.5](#35-supply-chain)) |
| RUSTSEC-2026-0374 | The exception for `basic-toml` ends on 28 February 2027. Check whether a UniFFI release no longer depends on `basic-toml` ([§3.5](#35-supply-chain)) |
| Imported `cargo vet` audits | Which audit sets of other organizations Pact imports, if any; an import is a trust decision of the user |
| Android security lints | Add `com.android.security.lint:lint` if its maintenance continues |
| Custom Android Lint checks | A `:lint` module for Pact rules, for example no `android.util.Log` in release code |
| Rust stack frame limit | The group and the configuration key of `large_unopt_stack_frames` after the rename in Rust 1.100, and its limit. A frame of about 512000 bytes uses almost all of the 512 KiB stack of a secondary thread on iOS. Select the limit from the stack use of the selected ML-DSA and ML-KEM crates on the thread that calls Rust |
| Size limits on real code | Check the limits of [§8](#8-size-and-complexity-limits) on the first crates, features, and screens: a large `match`, the count of `self` by `too_many_arguments`, and Compose and SwiftUI views. A change of a limit is a change of this document |
| Kotlin size limits without detekt | If detekt 2.0 stays alpha, move the function and class limits to the custom Android Lint checks |

## 11. Sources

### 11.1. Rust

- [Rust stable channel](https://static.rust-lang.org/dist/channel-rust-stable.toml) and [Rust 2024: `unsafe_op_in_unsafe_fn`](https://doc.rust-lang.org/edition-guide/rust-2024/unsafe-op-in-unsafe-fn.html).
- [rustc lints allowed by default](https://doc.rust-lang.org/rustc/lints/listing/allowed-by-default.html) and [Cargo workspace lints](https://doc.rust-lang.org/cargo/reference/workspaces.html).
- [Clippy lints](https://github.com/rust-lang/rust-clippy/tree/main/clippy_lints/src) and [Clippy configuration](https://github.com/rust-lang/rust-clippy/blob/main/book/src/lint_configuration.md).
- [cargo-deny](https://crates.io/crates/cargo-deny), [cargo-vet](https://crates.io/crates/cargo-vet), [cargo-shear](https://crates.io/crates/cargo-shear), [cargo-geiger](https://github.com/geiger-rs/cargo-geiger), and [cargo-fuzz](https://github.com/rust-fuzz/cargo-fuzz/blob/main/README.md).
- Clippy size lints: [`too_many_lines`](https://github.com/rust-lang/rust/blob/1.100.1/src/tools/clippy/clippy_lints/src/functions/too_many_lines.rs), [`excessive_nesting`](https://github.com/rust-lang/rust/blob/1.100.1/src/tools/clippy/clippy_lints/src/excessive_nesting.rs), and [rustfmt configuration](https://github.com/rust-lang/rustfmt/blob/main/Configurations.md).
- [Miri README](https://github.com/rust-lang/miri/blob/master/README.md) and [cargo-careful README](https://github.com/RalfJung/cargo-careful/blob/master/README.md).

### 11.2. Android

- [Android Lint configuration](https://developer.android.com/studio/write/lint) and [Lint DSL reference](https://developer.android.com/reference/tools/gradle-api/9.0/com/android/build/api/dsl/Lint).
- [Kotlin compiler options](https://kotlinlang.org/docs/gradle-compiler-options.html) and [unused return value checker](https://kotlinlang.org/docs/unused-return-value-checker.html).
- [ktfmt releases](https://github.com/Kotlin/ktfmt/releases) and [ktfmt-gradle releases](https://github.com/cortinico/ktfmt-gradle/releases).
- [Compose lint checks](https://repo1.maven.org/maven2/com/slack/lint/compose/compose-lint-checks/) and [Android security lints](https://github.com/google/android-security-lints).
- [detekt releases](https://github.com/detekt/detekt/releases), [detekt compatibility](https://detekt.dev/docs/introduction/compatibility/), [detekt 2.0 migration](https://detekt.dev/docs/next/introduction/migration), and [detekt issue 8865](https://github.com/detekt/detekt/issues/8865).
- [detekt 2.0.0-alpha.7 default configuration](https://github.com/detekt/detekt/blob/v2.0.0-alpha.7/detekt-core/src/main/resources/default-detekt-config.yml).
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
