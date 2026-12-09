<!-- SPDX-License-Identifier: MPL-2.0 -->

# Packaging

These tools give the Rust core to the two applications (`docs/ARCHITECTURE.md` §4.5, `docs/PLATFORM-STACK.md` §2).

| Tool | Purpose |
| --- | --- |
| `uniffi-bindgen/` | The UniFFI binding generator as a workspace binary. It has the `uniffi` version of the committed `Cargo.lock`, the same as `pact-ffi`. Do not install a global `uniffi-bindgen` |
| `generate-bindings.sh` | Generates the Kotlin file, the Swift file, the C header, and the module map from the host library of `pact-ffi`. `--check` (the default) fails if a committed file is not current. `--write` replaces the committed files |
| `build-xcframework.sh` | Builds `PactCoreRust.xcframework` from the device slice and the simulator slice. It first checks that the committed bindings are current and that the name of the Clang module is unique |

The Android application does not use a script of this directory to build the native libraries. The Gradle task `:core:ffi:bindings:cargoNdkBuild` calls `cargo ndk` and fills the generated `jniLibs` directory.

## Generated files

`generate-bindings.sh --write` writes these files. They are committed. Do not edit them by hand, and commit them together with the Rust change that causes them.

| File | Consumer |
| --- | --- |
| `apps/android/core/ffi/bindings/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/pact_ffi.kt` | `:core:ffi:bindings` |
| `apps/ios/Packages/PactCoreFFI/Sources/PactCoreBindings/PactCoreBindings.swift` | The `PactCoreBindings` target |
| `apps/ios/Packages/PactCoreFFI/Headers/PactCoreRustFFI/PactCoreRustFFI.h` and `module.modulemap` | `build-xcframework.sh` |

## Build outputs

These files are not in the repository. The build creates them from the current revision.

| File | Created by |
| --- | --- |
| `apps/ios/Packages/PactCoreFFI/Artifacts/PactCoreRust.xcframework` | `build-xcframework.sh` |
| `apps/android/core/ffi/bindings/build/generated/jniLibs/<abi>/libpact_ffi.so` | `:core:ffi:bindings:cargoNdkBuild` |

## Rule for a change of the FFI

A change of a record, an enumeration, or an error that crosses the boundary does not change a UniFFI checksum. The bindings and the libraries of such a change MUST be regenerated, rebuilt, and shipped together. The `--check` mode is the gate.
