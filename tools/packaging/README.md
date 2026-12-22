<!-- SPDX-License-Identifier: MPL-2.0 -->

# Packaging

These tools give the Rust core to the two applications (`docs/ARCHITECTURE.md` §4.5, `docs/PLATFORM-STACK.md` §2).

| Tool | Purpose |
| --- | --- |
| `uniffi-bindgen/` | The UniFFI binding generator as a workspace binary. It has the `uniffi` version of the committed `Cargo.lock`, the same as `pact-ffi`. Do not install a global `uniffi-bindgen` |
| `generate-bindings.sh` | Generates the Kotlin file, the Swift file, the C header, and the module map from the host library of `pact-ffi`. It also generates the separate bindings of the trial path (namespace `pact_trial`, [ADR-038](../../docs/adr/0038-candidate-decisions-and-trial-path.md)) from a second host library with the feature `trial`. `--check` (the default) fails if a committed file is not current. `--write` replaces the committed files |
| `build-xcframework.sh` | Builds `PactCoreRust.xcframework` from the device slice and the simulator slice. It first checks that the committed bindings are current and that the name of the Clang module is unique. Without an argument, it builds the release XCFramework and fails when a slice exports a symbol with the prefix `_uniffi_pact_trial_` (ADR-038). With `--trial`, it builds the XCFramework of the debug and trial builds: `pact-ffi` with the feature `trial` (target directory `target/ios-trial`), and the module `PactTrialRustFFI` next to `PactCoreRustFFI`. It then fails when a slice has no symbol of the trial path. The iOS tests use the trial XCFramework |

The Android application does not use a script of this directory to build the native libraries. The Gradle tasks `:core:ffi:bindings:cargoNdkBuildDebug` and `:core:ffi:bindings:cargoNdkBuildRelease` call `cargo ndk` and fill the generated `jniLibs` directory of each build type. The debug build adds the feature `trial`. The release build has no feature, and it fails when the library exports a symbol with the prefix `uniffi_pact_trial_`.

## Choose the iOS framework

The two commands below replace the same local artifact. Run one at a time from the repository root. Select the framework before opening the Xcode project.

| Command | Intended use |
| --- | --- |
| `tools/packaging/build-xcframework.sh` | Main Release build with the normal core |
| `tools/packaging/build-xcframework.sh --trial` | Main Debug trial, package tests and simulator tests |

The [iOS checks](../../apps/ios/README.md#scripts) also build the Release app with the trial framework to test exclusion. Restore the intended framework before a manual build. The [Stage B app](../../apps/ios/Exchange/README.md#build) has its own build procedure.

## Release products

After the Android release build, run `python3 tools/check_release_artifacts.py --android apps/android/app/build/outputs` from the repository root. The check requires both the APK and the AAB. It reads the contents of each archive and requires the core for both ABIs. On iOS, `apps/ios/check-enhanced-security.sh` checks the unsigned Release app, including embedded files. CI and `python3 tools/check.py --all --slow` run these checks.

The [artifact check](../check_release_artifacts.py) looks for known markers of the trial, Stage B, test builds of the vault, and test assets. The production core must have the expected FFI identifiers. A marker scan cannot detect arbitrary changes to a binary. Keep the [feature graph check](../check_release_features.py) and the platform symbol checks.

## Generated files

`generate-bindings.sh --write` writes these files. They are committed. Do not edit them by hand, and commit them together with the Rust change that causes them.

| File | Consumer |
| --- | --- |
| `apps/android/core/ffi/bindings/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/pact_ffi.kt` | `:core:ffi:bindings` |
| `apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/PactCoreBindings.swift` | The `PactCoreBindings` target |
| `apps/ios/Packages/PactCoreFFI/Headers/PactCoreRustFFI/PactCoreRustFFI.h` and `module.modulemap` | `build-xcframework.sh` |
| `apps/android/core/ffi/bindings/src/debug/kotlin/dev/po4yka/pact/core/ffi/generated/trial/pact_trial.kt` | The debug build of `:core:ffi:bindings` |
| `apps/ios/Packages/PactCoreFFI/Sources/PactTrialBindings/PactTrialBindings.swift` | The `PactTrialBindings` target of the debug and trial builds. `generate-bindings.sh` puts the file in `#if DEBUG && canImport(PactTrialRustFFI)`, so a release build and a build with the release XCFramework compile no code of the trial path. `apps/ios/check-enhanced-security.sh` checks that the Release executable has no symbol of the trial path |
| `apps/ios/Packages/PactCoreFFI/Headers/PactTrialRustFFI/PactTrialRustFFI.h` and `module.modulemap` | The trial build of the XCFramework |

## Build outputs

These files are not in the repository. The build creates them from the current revision.

| File | Created by |
| --- | --- |
| `apps/ios/Packages/PactCoreFFI/Artifacts/PactCoreRust.xcframework` | `build-xcframework.sh` |
| `apps/android/core/ffi/bindings/build/generated/jniLibs/<build type>/<abi>/libpact_ffi.so` | `:core:ffi:bindings:cargoNdkBuildDebug` and `cargoNdkBuildRelease` |

## Rule for a change of the FFI

A change of a record, an enumeration, or an error that crosses the boundary does not change a UniFFI checksum. The bindings and the libraries of such a change MUST be regenerated, rebuilt, and shipped together. The `--check` mode is the gate.
