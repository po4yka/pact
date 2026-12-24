<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-027: Android build rules, manifest facts, and pinned test and preview libraries

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The Android build has rules that no specification section states with their reason. They concern the debug manifest, the module graph check, the detekt report, the R8 rules of the JNA bindings, the cargo-ndk pin, the biometric permission, and three libraries that the owner approved.

## Decision

- The debug manifest of `:app` removes the exported activities of two debug libraries. `ui-tooling` declares `PreviewActivity`, and the previews of Android Studio do not need it. `compose-ui-test-manifest` declares `ComponentActivity`. The screenshot tests of the feature modules and of `:core:designsystem` add it to their debug builds. The JVM tests of those modules use their own merged manifests, so they keep it. The reason is the single exported activity with the screen protection of its window. `verifyDebugExportedActivities` fails the build if a second exported activity comes back.
- The module rules count each configuration of a module, also the variant and test configurations such as `debugImplementation` and `testImplementation`. A test dependency on a forbidden module breaks the graph in the same way as a main dependency.
- The module rules ignore a plugin that adds the module itself to one of its configurations. That is not a dependency on a different module.
- The merged detekt report takes only the reports of the debug variant. `detektDebug` and `detektRelease` both analyze `src/main`, so the use of both reports would list each finding twice. No module has a source set of the release build type, so no finding is lost.
- The R8 consumer rules of `:core:ffi:bindings` keep the names and members of the JNA structures, callbacks, and library methods that the generated UniFFI bindings use. JNA finds them by reflection, so R8 MUST NOT rename or remove them.
- The Gradle tasks `cargoNdkBuildDebug` and `cargoNdkBuildRelease` of `:core:ffi:bindings` reject a `cargo-ndk` version that is not the shared toolchain version of the version catalog. The two Rust-for-Android builds of a contributor and of CI then use the same tool.
- The manifest of `:core:platform` declares the install-time permission for the platform `BiometricPrompt` of the secure storage. The prompt needs it also when the user answers with the device credential.
- The instrumented test runner of `:core:platform` was approved by the owner on 2026-12-01.
- The `@Preview` annotation and the preview renderer were approved by the owner on 2026-12-02.
- `androidx.annotation` 1.7.1 was approved by the owner on 2026-12-09. `:core:ffi:bindings` uses it as `compileOnly`, because the generated UniFFI file uses `@RequiresApi`. Before the split, the same version came to `:core:ffi` through Hilt. The catalog now pins 1.11.0, and the owner approved it on 2026-12-24.
- Compose UI 1.13.0 needs the APIs of platform 37.1, so the catalog sets `android-compileSdkMinor` to 1.
- A test of the page alignment check builds a ZIP entry with an extra field. An extra field has a header of four bytes, so the padding of the entry is at least that long.

## Consequences

- A change of the debug manifest, a debug library, or a test library MUST keep exactly one exported activity in the merged debug manifest.
- A change of `ModuleRules` MUST keep the count of the variant and test configurations.
- A change of a keep rule for the UniFFI bindings or JNA MUST be checked with the release build (R8 full mode).
- A new test or preview library needs the approval of the owner and an exact pin.
- A reviewer checks that a change to the cargo-ndk version changes the version catalog, the `cargo install` steps of `.github/workflows/android.yml`, and `apps/android/README.md` together.

## Code

- `apps/android/app/src/debug/AndroidManifest.xml`: the removal of `PreviewActivity` and `ComponentActivity`.
- `apps/android/build-logic/convention/src/main/kotlin/ModuleRules.kt`: the module graph check.
- `apps/android/build-logic/convention/src/main/kotlin/pact.module-rules.gradle.kts`: the count of each configuration.
- `apps/android/build-logic/convention/src/detekt/kotlin/PactDetektPlugin.kt`: the merged report of the debug variant.
- `apps/android/build-logic/convention/src/test/kotlin/PageAlignmentTest.kt`: the extra field of the ZIP entry.
- `apps/android/core/ffi/bindings/consumer-rules.pro`: the keep rules for JNA.
- `apps/android/core/platform/src/main/AndroidManifest.xml`: the biometric permission.
- `apps/android/gradle/libs.versions.toml`: the platform 37.1 level, the cargo-ndk pin, the instrumented test runner, the `@Preview` renderer, and `androidx.annotation`.
