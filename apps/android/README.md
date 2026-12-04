<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact for Android

The native Android application: Kotlin, Jetpack Compose, and the Rust core through UniFFI. `docs/PLATFORM-STACK.md` §3 selects each library, tool, and version. The commands to build, test, and lint are in `AGENTS.md`, section "Verification".

## Modules

| Module | Content |
| --- | --- |
| `:app` | `PactApplication`, the single activity and the screen protection of its window, and the top-level navigation display |
| `:core:ffi` | The generated UniFFI bindings, the `.so` files of the Rust core, the dispatcher of the calls into Rust, and the mapping of the typed errors |
| `:core:platform` | The native adapters: `KeystoreSecureStorage` (Keystore key, system biometric prompt, files in `noBackupFilesDir`) |
| `:core:designsystem` | The theme, the fixed status colors, the Material Symbols that it uses, the shared components of `docs/DESIGN.md` §4 (status view, fact list, terms row, contact header), and the presentation of the trust states with its string resources |
| `:feature:vault` | The local vault screen and its foreground session |
| `:feature:about` | The screens that show the version of the Rust core and its cryptographic profiles |

A feature module depends on `:core:*` modules only.

## Build logic

`build-logic/convention` has the convention plugins. A module applies them and has no build logic of its own.

| Plugin | Purpose |
| --- | --- |
| `pact.android.application`, `pact.android.library` | The SDK levels, the JVM target, Android Lint with `warningsAsErrors`, and, for the application, R8 and the 16 KB alignment check |
| `pact.android.compose` | The Compose compiler plugin, the Compose BOM, the `@Preview` annotation, and, in debug builds only, the preview renderer `ui-tooling` |
| `pact.android.hilt` | Hilt with KSP |
| `pact.android.feature` | The plugins and the dependencies of a feature module |
| `pact.android.test` | The libraries of the JVM tests |
| `pact.android.screenshot` | The Compose UI test libraries and the Roborazzi screenshot tests, which `check` verifies |
| `pact.android.rust` | The task that calls `cargo ndk` and gives the libraries to each variant as generated `jniLibs` |
| `pact.ktfmt` | The `ktfmtCheck` and `ktfmtFormat` tasks |
| `pact.detekt` | Advisory detekt with type resolution and the merged SARIF report. Only with `-Ppact.detekt=true`; its source is `build-logic/convention/src/detekt/kotlin` |

`gradle/libs.versions.toml` is the one version catalog. An entry exists only if a module or the build logic uses it.

## Rules

- A screen shows the immutable models of `:core:ffi`. It takes no protocol or trust decision (`AGENTS.md`, invariant 1).
- `UniffiPactCore.kt`, `VaultSession.kt`, and `SecureStorageBridge.kt` are the production sources that use the generated package `dev.po4yka.pact.core.ffi.generated`. Their tests also use the package. An adapter in `:core:platform` implements the hand-written interface `SecureStorage`, not a generated one.
- A navigation key contains only opaque identifiers (`docs/PLATFORM-STACK.md` §3.5).
- The application excludes its state from each backup and transfer direction (`docs/ARCHITECTURE.md` §14.8).
