<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Platform Stack

- **Document version:** 0.1
- **Date:** 30 November 2026
- **Status:** selected stack of the native applications. See [implementation status](IMPLEMENTATION-STATUS.md) for the build that uses each feature.
- **Platforms:** iOS 26.0+ and Android 17 / API 37+

This document selects the frameworks, libraries, tools, and versions of the iOS and Android applications. [ARCHITECTURE.md](ARCHITECTURE.md) describes what the applications do. [CRYPTOGRAPHY.md](CRYPTOGRAPHY.md) selects the cryptographic libraries ([CRYPTOGRAPHY.md §14](CRYPTOGRAPHY.md#14-cryptographic-libraries-and-trusted-code-base)). This document does not select a cryptographic library.

The versions were checked against primary sources on the date of this document. For the current pins, see the [Android catalog](../apps/android/gradle/libs.versions.toml), the [iOS build instructions](../apps/ios/README.md) and the manifests of the local packages. A later update of a version is a dependency change ([INVARIANTS.md](INVARIANTS.md#conventions)).

## Contents

1. [Rules for dependencies](#1-rules-for-dependencies)
2. [Shared toolchain and the FFI boundary](#2-shared-toolchain-and-the-ffi-boundary)
3. [Android](#3-android)
4. [iOS](#4-ios)
5. [Excluded technologies](#5-excluded-technologies)
6. [Open items](#6-open-items)
7. [Sources](#7-sources)

## 1. Rules for dependencies

1. **Stable releases only.** A release build MUST NOT use an alpha, beta, release-candidate, or snapshot version. An API that its library marks experimental MUST NOT be used in release code. One exception has the approval of the owner (24 December 2026): the user interface code of the Android application can use experimental APIs, for example `ExperimentalMaterial3Api`. The library itself is a stable release with an exact pin. The rule also applies to each tool that builds or checks the release artifact. Two pre-release tools never build a release artifact: the advisory detekt job, with the approval of the user, and the pinned Rust nightly toolchain for Miri and fuzzing ([STATIC-ANALYSIS.md §1](STATIC-ANALYSIS.md#1-rules-for-checks), rule 6).
2. **Exact pins.** Each dependency has an exact version. Gradle uses a version catalog and dependency verification. Swift Package Manager uses `exact:` requirements and a committed `Package.resolved`. Cargo uses a committed `Cargo.lock`.
3. **Platform API first.** When the minimum OS level gives a platform API, Pact uses it and adds no compatibility library. The minimum levels are iOS 26.0 and API 37, so most compatibility layers are not necessary.
4. **No backend and no data collection.** A dependency MUST NOT add a server that Pact operates, an account, a paid service, analytics, or crash reporting. A free service of the Apple or Google platform is permitted only under the conditions of [ARCHITECTURE.md §1.4](ARCHITECTURE.md#14-autonomy-no-backend-of-its-own) and [§16.1](ARCHITECTURE.md#161-no-backend-of-its-own). One exception has the approval of the user: the ML Kit barcode scanner on Android, which by default sends diagnostics and usage data to Google ([§3.9](#39-camera-and-qr-decoding)). Google's data disclosure does not list the decoded content. The debug build blocks this connection ([ADR-047](adr/0047-android-qr-decoders.md)). Scanning without the connection is verified on the emulator, but not on a physical device ([§6](#6-open-items)).
5. **Rust decides.** No application library takes a protocol or a trust decision. The Rust core owns the state, so the applications have no database library ([ARCHITECTURE.md §4.2](ARCHITECTURE.md#42-what-rust-owns), [§10](ARCHITECTURE.md#10-local-storage)).

## 2. Shared toolchain and the FFI boundary

The Rust version is in `rust-toolchain.toml`. The UniFFI version is in `Cargo.toml`. UniFFI generates the Swift and Kotlin bindings ([ARCHITECTURE.md §15.3](ARCHITECTURE.md#153-uniffi)). The cargo-ndk version is in `apps/android/gradle/libs.versions.toml`. cargo-ndk builds the Android `.so` files for each ABI. `xcodebuild -create-xcframework` (Xcode 27.2) builds the iOS XCFramework from the device and simulator slices. Both Rust build scripts set `IPHONEOS_DEPLOYMENT_TARGET=26.0` for both slices.

The [Stage B applications](../tools/compatibility/approval-exchange/README.md) build a separate Rust library and generate their own bindings. Both generated interfaces and the one-use slot ABI MUST link to the same Rust image. The build reuses the platform storage sources. Each app has its own sandbox and vault. The Android module is opt-in and debug-only. The iOS development project is separate. Only test targets can use software signing keys. The release applications MUST NOT link this library.

UniFFI facts that affect the applications:

- The Kotlin bindings call native code through JNA. UniFFI also has an experimental JNI backend. Pact does not use it ([§1](#1-rules-for-dependencies), rule 1).
- UniFFI has no built-in cancellation of a future. Pact uses the `OperationToken` mechanism ([ARCHITECTURE.md §15.4](ARCHITECTURE.md#154-asynchrony-and-cancellation)).
- Issue 2448 (Swift 6 and `Sendable` for traits and callbacks) is open. A thin hand-written Swift layer wraps the generated code ([§4.3](#43-language-and-concurrency)).
- From 0.33.0, the binding module name is the library name by default. Xcode 27 rejects two Clang modules with the same name. The packaging check verifies that the module name is unique.

## 3. Android

### 3.1. Platform levels

The levels are in `apps/android/gradle/libs.versions.toml` (`android-minSdk`, `android-targetSdk`, `android-compileSdk`, `android-compileSdkMinor`).

- `minSdk` is the level that has hardware ML-DSA in Android Keystore. It starts with Android 17 ([ARCHITECTURE.md §14.1](ARCHITECTURE.md#141-hardware-ml-dsa)).
- `compileSdk` has a minor API level, because Compose UI 1.13.0 needs the APIs of platform 37.1 or later.

API 37 has these effects on the UI:

- **Edge-to-edge is mandatory.** The opt-out is disabled from target SDK 36.
- **Predictive back is on.** The system does not call `onBackPressed` and does not dispatch `KEYCODE_BACK`.
- **Large screens.** On displays of `sw600dp` or more, the system ignores orientation, resizability, and aspect-ratio restrictions. The opt-out `PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY` is removed. Each screen MUST work in each window size.

### 3.2. Build

The versions of the Android Gradle Plugin, bundletool (build-logic, `compileOnly`; the version that the AGP uses), the JVM bytecode target, and the Android NDK are in `apps/android/gradle/libs.versions.toml`. The Gradle version is in `apps/android/gradle/wrapper/gradle-wrapper.properties`. `gradle/gradle-daemon-jvm.properties` pins the level of the JDK that runs Gradle. The build is verified with JDK 21.0.13.1.

- Gradle uses the Kotlin DSL, one version catalog (`gradle/libs.versions.toml`), and convention plugins in an included build `build-logic`.
- AGP 9 has built-in Kotlin support. The build does not apply `org.jetbrains.kotlin.android`.
- The default NDK of AGP 9.5 is 28.2. The build sets `ndkVersion` explicitly to the LTS release (`android-ndk` in the catalog).
- A Gradle task calls `cargo ndk` and puts the `.so` files into `jniLibs`. The build verifies the 16 KB alignment of each `.so` file in each APK and, after each `bundle<Variant>` task, in the APKs that bundletool makes from the App Bundle, including the files of JNA ([ARCHITECTURE.md §14.11](ARCHITECTURE.md#1411-delivery-and-compatibility)). The `libjnidispatch.so` files of the JNA version of the catalog for `arm64-v8a` and `x86_64` pass this check.
- R8 runs in full mode. The keep rules cover the UniFFI bindings and JNA.
- The manifest of `:app` sets `android:memtagMode="sync"` on `<application>` for each build type ([ARCHITECTURE.md §14.10](ARCHITECTURE.md#1410-parser-and-mte)). No source set overrides it. The Rust libraries are not built with `-fsanitize=memtag`.

### 3.3. Language and concurrency

The versions and coordinates of Kotlin (K2) with the Compose compiler plugin, KSP, coroutines, serialization, immutable collections, and JNA are in `apps/android/gradle/libs.versions.toml`.

- The UI uses unidirectional data flow. A `ViewModel` calls the Rust API, holds a `StateFlow<UiState>`, and gets user events as method calls. `UiState` contains the immutable models from Rust ([ARCHITECTURE.md §15.5](ARCHITECTURE.md#155-ui-model)).
- Compose collects state with `collectAsStateWithLifecycle`. Lists in `UiState` use the immutable collections, so Compose can skip stable parameters.
- The UniFFI `suspend` functions run on a dispatcher that the `:core:ffi` module owns. No code holds a Rust lock while the biometric prompt is open ([ARCHITECTURE.md §15.4](ARCHITECTURE.md#154-asynchrony-and-cancellation)).
- Kotlin serialization is used only for the navigation keys ([§3.5](#35-navigation)).

### 3.4. UI and design

The versions of the Compose BOM, Activity, and Lifecycle are in `apps/android/gradle/libs.versions.toml`. Material 3, the Material 3 navigation suite (`androidx.compose.material3:material3-adaptive-navigation-suite`), and Compose UI come from the BOM. The catalog has no entry yet for the libraries below:

| Library | Coordinates | Version |
| --- | --- | --- |
| Material 3 Adaptive | `androidx.compose.material3.adaptive:adaptive`, `adaptive-layout`, `adaptive-navigation3` | 1.3.0 |
| Core | `androidx.core:core-ktx` | 1.19.1 |
| Splash screen | `androidx.core:core-splashscreen` | 1.2.0 |
| Baseline profiles | Plugin `androidx.baselineprofile`; `androidx.profileinstaller:profileinstaller` | 1.5.0; 1.4.1 |

Design rules ([DESIGN.md](DESIGN.md) gives the principles, the components, and the screen patterns):

- The UI follows Material 3. Material 3 1.5.0 has the stable Expressive components: split button, button group, toggle buttons, the FAB menu, the flexible app bars, and the Expressive menus. The loading indicator and `MaterialShapes` are experimental and are not used.
- The theme uses `MaterialExpressiveTheme` with a fixed neutral light scheme, a fixed neutral dark scheme, and `MotionScheme.standard()`. Pact does not use dynamic color, because wallpaper colors can give the scheme a green or a red tone that looks like a trust status (decision of the project owner, 3 December 2026; [DESIGN.md §2.1](DESIGN.md#21-color)). `PactTheme.kt` uses the fixed schemes of `PactColorScheme.kt` ([DESIGN.md §9.3](DESIGN.md#93-android-and-material-3)).
- The trust status colors are fixed extended color roles. They do not change with the wallpaper. Each status also has a text label and an icon, so color is never the only signal ([ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results), [§16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).
- Icons are Material Symbols, added as vector drawables. The `material-icons-core` and `material-icons-extended` artifacts are not maintained and are not used.
- The selected overload for text fields is `TextFieldState`. At this time only the archive key field uses it. The other text fields use the `value` and `onValueChange` overload.
- Motion: in Material 3 1.5.0, `MaterialExpressiveTheme` and `MotionScheme` have no opt-in annotation, so they are stable (checked in the class files of `material3-android-1.5.0.aar` on 16 December 2026). Each animation takes its spec from `MaterialTheme.motionScheme`: a spatial spec for position, size, and scale, and an effects spec for opacity and color ([DESIGN.md §2.5.1](DESIGN.md#251-motion-tokens)). No source file calls `tween`, `spring`, or `keyframes`. When the animator duration scale is 0, `PactTheme.motionEnabled` is `false`, and custom motion snaps to its end. A release of a drag passes the velocity of the gesture to `Animatable.animateTo(initialVelocity = …)`.
- Adaptive layouts use the window size classes of Material 3 Adaptive. The navigation suite changes between a navigation bar and a navigation rail. The selected pattern for list and detail screens is the list-detail scene ([§3.5](#35-navigation)). No screen uses it yet: the vault screen and the **About** screen with its profiles show two panes from the available width (`maxWidth`).

### 3.5. Navigation

The versions of Navigation 3 and of the `ViewModel` scope of an entry (`lifecycle-viewmodel-navigation3`) are in `apps/android/gradle/libs.versions.toml`. The selected source of the list-detail and supporting-pane scenes is `adaptive-navigation3` ([§3.4](#34-ui-and-design)). The build does not include it yet.

- The application owns the back stack as state: `rememberNavBackStack` with `NavKey` types. `NavDisplay` shows it.
- Each `NavDisplay` uses `rememberSaveableStateHolderNavEntryDecorator()` and `rememberViewModelStoreNavEntryDecorator()`. Each entry gets its own `ViewModel` scope.
- `NavDisplay` uses a shared axis on the X axis for `transitionSpec`, `popTransitionSpec`, and `predictivePopTransitionSpec`, with the specs of `MaterialTheme.motionScheme` (`NavMotion.kt`). With Remove animations on, the transitions are empty. A pane that the gesture closes (the profile pane, the wide vault detail pane) uses `PaneBackHandler` and `Modifier.backPreview` of `:core:designsystem`. The compact vault layout uses `PactBackHandler` and moves its `SeekableTransitionState` with the gesture. When the user cancels the gesture, the pane returns with the fast spatial spec, and the compact transition returns with its own `AnimatedContent` specs. Each time the vault opens, the overview fades in with the default effects spec; locking removes it in the same frame.
- Each `NavKey` is a `@Serializable` type, because `rememberNavBackStack` saves the back stack.
- **A navigation key MUST contain only opaque identifiers**, for example a contact ID or an `OperationId`. The saved state can go to disk when the system stops the process. Intent terms, names, amounts, and other request data MUST NOT be in a key. The entry gets this data from Rust.
- After the process restarts, Rust decides if a restored entry is still valid. If the vault is locked or the operation is not current, the application shows the lock screen or the root screen. It does not show a restored review screen ([ARCHITECTURE.md §15.4](ARCHITECTURE.md#154-asynchrony-and-cancellation)).
- A deep link or a file open creates a back stack with the inspection entry only. It does not skip the review, the freshness policy, or the key authorization ([ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)).

### 3.6. Dependency injection

The versions of Hilt and of Hilt ViewModel for Compose are in `apps/android/gradle/libs.versions.toml`.

- The annotation processors run with KSP. The build has no kapt, because KSP cannot see the types that kapt generates.
- `apps/android/gradle.properties` sets `ksp.classloader.cache.processors` to `false`, so each KSP task loads the processors in its own class loader. With one shared class loader, the default of KSP 2.3.16, two parallel Hilt tasks can deadlock in class initialization, and the build never ends. Dagger recommends this setting ([google/dagger#5467](https://github.com/google/dagger/issues/5467)).
- `hiltViewModel()` comes from `hilt-lifecycle-viewmodel-compose`. `hilt-navigation-compose` is for Navigation 2 and is not used.
- A `ViewModel` that needs its navigation key uses assisted injection: `@HiltViewModel(assistedFactory = …)`, an `@AssistedInject` constructor with an `@Assisted` key, and `hiltViewModel<VM, VM.Factory>(creationCallback = { it.create(key) })` in the entry.
- Hilt modules in `:core:platform` provide the native providers of [ARCHITECTURE.md §15.2](ARCHITECTURE.md#152-native-interfaces). A provider that cannot work on the device is not replaced by a weaker one. It reports the unsupported capability.

### 3.7. Module structure

The Android project is in `apps/android/` ([ARCHITECTURE.md §4.5](ARCHITECTURE.md#45-native-projects-and-build)).

| Module | Content |
| --- | --- |
| `:benchmark` | [Optional motion measurements](PERFORMANCE.md#2-optional-android-benchmarks) on the benchmark variant |
| `:exchange`, `:exchange:bindings` | Separate [Stage B app](../apps/android/README.md#stage-b-test-exchange) and bindings. The [settings file](../apps/android/settings.gradle.kts) includes both with `-Ppact.exchange=true`. |
| `:app` | `Application`, the single `Activity` and the screen protection of its window, the top-level `NavDisplay`, the Hilt entry point |
| `:core:ffi` | The dispatcher, the mapping of typed errors, the hand-written provider interfaces |
| `:core:ffi:bindings` | The generated UniFFI bindings and the `.so` files. Only `:core:ffi` depends on it |
| `:core:platform` | Keystore, biometric prompt, device capability checks, lifecycle and clock. The [Stage B app](../tools/compatibility/approval-exchange/ATTESTATION.md) tests Protected Confirmation. |
| `:core:designsystem` | Theme, status colors, typography, shared components |
| `:feature:about`, `:feature:vault`, `:feature:request` | Feature screens and state. The request module includes the debug exchange, file and Bluetooth LE adapters. |

A feature module depends on `:core:*` modules only. It does not depend on another feature module.

`:core:platform` depends on `:core:ffi` for the hand-written provider interfaces, such as `SecureStorage`. It does not use the generated bindings: the module rules ([STATIC-ANALYSIS.md §4.6](STATIC-ANALYSIS.md#46-module-rules)) permit only `:core:ffi` to depend on `:core:ffi:bindings`.

### 3.8. Platform APIs without a library

| Capability | API |
| --- | --- |
| Biometric authorization | `android.hardware.biometrics.BiometricPrompt` with `CryptoObject` ([ARCHITECTURE.md §14.3](ARCHITECTURE.md#143-authorization-of-each-operation)) |
| Keys | `AndroidKeyStore`, `KeyGenParameterSpec` |
| Optional biometric approval key | `AUTH_BIOMETRIC_STRONG` with `setInvalidatedByBiometricEnrollment(true)` in `:core:platform` ([ADR-054](adr/0054-biometric-approval-key.md#platform-layers)). Only the trial build uses it |
| Trusted display | `ConfirmationPrompt` ([ARCHITECTURE.md §14.4](ARCHITECTURE.md#144-protected-confirmation)) |
| Bluetooth LE | `android.bluetooth.le` |
| Screen protection | `FLAG_SECURE` and `setHideOverlayWindows` on the window of the single activity, and `ACCESSIBILITY_DATA_SENSITIVE_YES` on its decor view; the semantics property `isSensitiveData` on each node that shows the data of a request, of a contact, or of the vault ([ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility)) |
| Files and sharing | Storage Access Framework, `Intent.ACTION_SEND` |
| Revocation data download | `HttpsURLConnection` (Android) and `URLSession` (iOS); the native interface that does the download is an open item ([§6](#6-open-items)). On Android, a release build can have the `INTERNET` permission only for this download (decision of the owner, 24 December 2026) |

`androidx.biometric` is not used. With `minSdk` 37, the platform `BiometricPrompt` has all the necessary functions. The last stable `androidx.biometric` release is 1.1.0, and its Compose API is a release candidate only.

### 3.9. Camera and QR decoding

The table and the byte checks below describe the selected release design. The current release has no pairing scanner. The debug scanner uses CameraX, ML Kit, and ZXing as described below.

| Library | Coordinates | Version |
| --- | --- | --- |
| CameraX | `androidx.camera:camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-compose` | 1.7.0 |
| ZXing core | `com.google.zxing:core` | 3.5.4 |
| ML Kit barcode scanning, bundled model | `com.google.mlkit:barcode-scanning` | 17.3.0 |

The main Release app has no camera scanner. The [trial camera](../apps/android/app/src/debug/kotlin/dev/po4yka/pact/TrialQrSlots.kt) passes the luminance plane of a CameraX frame to the [QR decoders](../apps/android/app/src/debug/kotlin/dev/po4yka/pact/QrDecoders.kt).

When Google Play Services is available, the debug scanner tries the bundled ML Kit model. Otherwise it uses ZXing. If ML Kit cannot start, fails during a scan or exceeds the five-second limit, ZXing takes over until the camera stops. The trial uses QR text. See [ADR-047 for Android](adr/0047-android-qr-decoders.md) for image generation, the manifest and the limits of the telemetry checks.

The trial does not download a model or use Google Code Scanner. Check the [Android catalog](../apps/android/gradle/libs.versions.toml) for the versions in the app.

Properties of the bundled dependency before the debug app applies its controls:

- The model and the native library `libbarhopper_v3.so` are in the debug APK. The library is closed source. The ML Kit terms forbid reverse engineering.
- Unless the scanner runs in an isolated process ([§6](#6-open-items)), the library runs in the application process. That process holds the open vault key and decrypted requests ([ARCHITECTURE.md §4.3](ARCHITECTURE.md#43-what-the-native-platform-owns)). The library is therefore part of the trusted code base of the Android application.
- The selected version is 17.3.0. Its arm64-v8a and x86_64 libraries have 16 KB aligned segments.
- The artifact adds client libraries of Google Play Services and Firebase datatransport to the APK. The device does not need the Google Play Services application.
- The default ML Kit configuration includes diagnostic reporting. For the debug build, see the [network controls](adr/0047-android-qr-decoders.md#network-access-and-telemetry). Do not assume that a different build has the same behavior.
- The reference documentation of `Barcode.getRawBytes()` does not state if byte-mode data comes back exactly. Public issues report lost ECI data and changed bytes for other formats.

Release conditions:

1. Device tests decode QR codes that contain each of the 256 byte values, at each QR version that the capsule framing uses, and compare the bytes with the cross-platform vectors. A failure blocks the release of the QR carrier on Android.
2. The tests include dense codes shown on a phone screen, inverted codes, and an animated sequence, if the framing uses one.
3. Check the final manifest, network behavior and SDK configuration. Match the Play Data safety form and the privacy text to the observed data flows ([ARCHITECTURE.md §16.2](ARCHITECTURE.md#162-metadata)).
4. The 16 KB alignment check of [§3.2](#32-build) and the MTE device tests ([ARCHITECTURE.md §14.10](ARCHITECTURE.md#1410-parser-and-mte), [§17.4](ARCHITECTURE.md#174-device-tests)) include `libbarhopper_v3.so`.
5. A crash of the scanner does not change the state of the vault. The scanner gives bytes only; it calls no Rust operation that commits a state.

For the proposed binary capsule path, ML Kit gives the decoded payload bytes on Android. On iOS, the platform gives the error-corrected codewords, and Rust decodes the segments ([§4.8](#48-camera-and-qr-decoding)). The cross-platform vectors for this path must cover both forms. In both cases, the Rust core parses the payload with its limits ([CRYPTOGRAPHY.md §5](CRYPTOGRAPHY.md#5-data-format)). The QR framing of a capsule is an open decision ([ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production), "Capsule representations").

### 3.10. Tests

The versions of JUnit 4, AndroidX Test, Robolectric, Roborazzi, the coroutines test library, and Turbine are in `apps/android/gradle/libs.versions.toml`. The Compose UI test library comes from the BOM.

- All tests use JUnit 4. Robolectric and AndroidX Test have no stable JUnit 5 or 6 support.
- Compose UI tests use the v2 rules in `androidx.compose.ui.test.junit4.v2`. They use `StandardTestDispatcher`.
- Roborazzi records screenshot tests on the JVM. The screenshots cover the light and dark themes, the font scales, the window size classes, and right-to-left layouts.
- The screen tests run the checks of the Accessibility Test Framework (ATF) with `roborazzi-accessibility-check`, before each screenshot and at the other full-screen states. The checks use the `LATEST` preset, and a warning fails the test. The tests do not use `enableAccessibilityChecks()` of Compose, because it does not operate on Robolectric. Compose gives a node with sensitive data only to an accessibility tool, so a Robolectric shadow of `AccessibilityManager` marks the requests of the checks as tool requests. The only exemption is the text contrast of a disabled control (WCAG 2.2 success criterion 1.4.3). A test sets it only for a state that shows such a control. The contrast check estimates the colors from the pixels, so a test that measures small text uses a phone density, for example `xxhdpi`.
- Tests use fakes of the Rust API and of the platform providers. The project does not use a mocking library.
- Keystore, biometric, Protected Confirmation, and backup behavior need real devices ([ARCHITECTURE.md §17.4](ARCHITECTURE.md#174-device-tests)). Robolectric does not replace these tests.
- The instrumented tests of `:core:platform` use the real Keystore and the system prompt on a device or an emulator with a secure lock screen. A person or a script answers each prompt, so the CI test jobs do not run them.
- The instrumented test of `:app`, `AccessibilityRestrictionDeviceTest`, proves the accessibility restriction of [ARCHITECTURE.md §14.9](ARCHITECTURE.md#149-screen-overlay-and-accessibility) on a device or an emulator. Its automation service is not an accessibility tool. The test shows no prompt. The CI test jobs have no device, so they do not run it.
- The instrumented test of `:app`, `TrialQrDecoderDeviceTest`, reads each part of the core QR vectors with the ML Kit decoder and the ZXing decoder of the debug scanner, and checks the selection of the decoder on the device ([ADR-047](adr/0047-android-qr-decoders.md)). The CI builds it but does not run it.

### 3.11. Static analysis and supply chain

- [STATIC-ANALYSIS.md §4](STATIC-ANALYSIS.md#4-android) selects the checks: the Kotlin compiler options, Android Lint 32.5.3 with the Compose lint checks, ktfmt, and the advisory detekt job (the ktfmt and detekt versions are in `apps/android/gradle/libs.versions.toml`).
- Gradle dependency verification checks the SHA-256 checksum and the PGP signature of each artifact ([ARCHITECTURE.md §17.6](ARCHITECTURE.md#176-supply-chain)).
- Gradle gets artifacts from these repositories, in this order: Google Maven, the Google Cloud mirror of Maven Central, Maven Central, and the Gradle Plugin Portal. The Plugin Portal is last, so Gradle takes from it only what the other repositories do not have: the plugin markers and the groups `com.ncorti.ktfmt.gradle` and `org.gradle.kotlin`. For an artifact of Maven Central, the Portal sends a redirect to Maven Central or serves a copy, so the order alone keeps these artifacts on the mirror and on Maven Central. The Kotlin DSL and ktfmt plugin groups resolve only through the Portal. A Central error cannot prevent a lookup of those groups. The mirror is first, because Maven Central answers CI runners with HTTP 429. When Gradle disables the mirror after an error, it continues with Maven Central. Dependency verification is the same for each repository.
- `gradle.properties` sets the internal Gradle properties `org.gradle.internal.repository.max.tentatives` to 6 and `org.gradle.internal.repository.initial.backoff` to 2000 ms. Gradle tries a failed request up to 6 times and doubles the wait after each attempt. After the last attempt, Gradle disables the repository for the rest of the build. A new Gradle version can change or remove these properties.

## 4. iOS

### 4.1. Platform levels and tools

| Setting | Value | Reason |
| --- | --- | --- |
| Deployment target | iOS 26.0 for Pact, the share extension, Stage B and all local iOS packages | Secure Enclave supports the required signing API from iOS 26 ([ARCHITECTURE.md §13](ARCHITECTURE.md#13-ios-native-implementation)). The optional one-time KEM key types start with iOS 27 ([CRYPTOGRAPHY.md §11.5](CRYPTOGRAPHY.md#115-one-time-native-keys)) |
| Xcode | 27.2 (27B52) | Runs only on Apple silicon with macOS Tahoe 26.6 or later |
| Swift | 6.4.2, the version in Xcode 27.2 (27B52) | Swift 6 language mode |

The iOS 27 SDK has these effects on the application:

- The iOS 27 SDK does not launch an application without the scene-based life cycle. Pact MUST use scenes.
- The debug app uses [TransferFile](../apps/ios/Packages/PactRequests/Sources/PactRequests/TransferFile.swift), a SwiftUI `FileDocument`, for trial file exchange.
- `@State` is a macro in Xcode 27. It does not evaluate its initializer again.
- The Xcode 27 compiler gives a warning when the default value of an `@Entry` key is a class instance or a closure ([§4.6](#46-dependency-injection)).

The local vault bundles SQLite through rusqlite (`crates/pact-vault/Cargo.toml`). On the iOS ARM64 build the linked binary imports `statfs` and `fstatfs`. SQLite uses filesystem metadata to select VFS behavior. Apple lists these functions in the Disk Space required-reason API category. The privacy manifest declares this use with reason E174.1 ([§4.10](#410-formatting-and-supply-chain)). Review this reason before the App Store submission. [Apple required-reason API categories](https://developer.apple.com/documentation/bundleresources/app-privacy-configuration/nsprivacyaccessedapitypes/nsprivacyaccessedapitype)

### 4.2. Project structure

The iOS project is in `apps/ios/` ([ARCHITECTURE.md §4.5](ARCHITECTURE.md#45-native-projects-and-build)). It has one Xcode project with synchronized folders and local Swift packages:

| Package or target | Content |
| --- | --- |
| `Pact` (application target) | `App`, the scenes, the composition root, the top-level navigation |
| `PactCoreFFI` | The [package](../apps/ios/Packages/PactCoreFFI/Package.swift) includes the Rust XCFramework, separate generated targets for the core and trial bindings, the hand-written wrapper and tests ([STATIC-ANALYSIS.md §5.2](STATIC-ANALYSIS.md#52-swift-compiler)) |
| `PactPlatform` | Keychain access, authentication prompts, boot clock and vault directory |
| `PactDesign` | Colors, typography, status views, shared components, the privacy cover ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)) |
| `PactAbout`, `PactVault`, `PactRequests` | Feature views and models. The app supplies the trial session and camera. The debug code in `PactRequests` includes the file and Core Bluetooth adapters. |

`PactPlatform` depends on `PactCoreFFI` for the hand-written provider protocols, such as `SecureStorage`. It does not import `PactCoreBindings`.

The project uses no project generator such as Tuist or XcodeGen. Synchronized folders remove most merge conflicts in the project file.

The application target enables Enhanced Security and signs with `Pact/Pact.entitlements` in each configuration ([ARCHITECTURE.md §13.5](ARCHITECTURE.md#135-process-protection)). The file has the `com.apple.security.hardened-process` keys with enforced memory tagging and no soft mode. The [optional iCloud trial](../apps/ios/README.md#optional-icloud-trial) uses a separate entitlement file for a provisioned Debug build. The build settings are in `apps/ios/Pact.xcodeproj/project.pbxproj`. Pointer authentication is off, because the Rust XCFramework has no `arm64e` slice. `apps/ios/check-enhanced-security.sh` checks this configuration ([STATIC-ANALYSIS.md §5.6](STATIC-ANALYSIS.md#56-enhanced-security)).

### 4.3. Language and concurrency

- The project uses the Swift 6 language mode with complete strict concurrency checking and approachable concurrency. The settings are in `apps/ios/Pact.xcodeproj/project.pbxproj` and in each `Package.swift`.
- The default actor isolation is `MainActor` for the application target, the feature packages, and `PactDesign`. It is `nonisolated` for `PactCoreFFI` and `PactPlatform`, which call Rust and the system frameworks from other executors.
- The hand-written wrapper in `PactCoreFFI` exposes `Sendable` value types and `async` functions. It hides the generated types that issue 2448 affects. It maps each UniFFI error to a typed Swift error ([ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries)).
- `PactCoreFFI` runs blocking UniFFI calls on dedicated dispatch queues. A checked continuation suspends the Swift caller. Session invalidation runs synchronously outside these queues ([ARCHITECTURE.md §15.4](ARCHITECTURE.md#154-asynchrony-and-cancellation)).
- State uses the Observation framework: `@Observable` models and the `@State` macro. A stream from Rust becomes an `AsyncStream`. `Observations` observes model changes outside a view.
- New code does not use Combine.

### 4.4. UI and design

- The UI is SwiftUI and follows the Apple Human Interface Guidelines. [DESIGN.md](DESIGN.md) gives the principles, the components, and the screen patterns.
- The design uses Liquid Glass through the standard components: navigation bars, toolbars, tab bars, sheets, and the `.glass` button styles. The content layer does not use custom glass effects.
- Icons are SF Symbols. Colors are semantic system colors plus fixed status colors in `PactDesign`. Each status also has a text label and a symbol ([ARCHITECTURE.md §16.5](ARCHITECTURE.md#165-clear-results)).
- Text uses the system text styles, so Dynamic Type works on each screen. Each control has a VoiceOver label ([ARCHITECTURE.md §16.7](ARCHITECTURE.md#167-accessibility-and-error-prevention)).
- Motion: each custom animation uses a token of `PactMotion` in `PactDesign` ([DESIGN.md §2.5.1](DESIGN.md#251-motion-tokens)). A token is a SwiftUI `Spring` with the stiffness and the damping ratio of the Material 3 standard motion scheme. A view reads `accessibilityReduceMotion` and calls `PactMotion.animation(reduceMotion:)`, which gives `nil` when Reduce Motion is on. A release of a drag uses `PactMotion.release(initialVelocity:)` with the velocity of the gesture. A count uses the `countTransition(_:reduceMotion:)` modifier; a code or an amount uses no content transition. Navigation uses the system transitions, for example the zoom transition from a list row.
- A destructive or irreversible action uses `confirmationDialog(_:item:…)` or an alert with a "Cancel" button, as the HIG specifies. The decisions of the review screen are the exception ([DESIGN.md §5.2](DESIGN.md#52-review)). The confirmation step of an approval is a sheet with the privacy cover on its root, because it shows the terms and the privacy cover does not hide a system dialog. For the same reason, the confirmation that revokes a contact is such a sheet: it shows the name of the device. A decline has only the system authorization prompt.
- The design uses UIKit for the camera preview layer, the `sceneCaptureState` trait, and the read-only text view of a fingerprint row. The text selection of SwiftUI has no control of the clip or of the edit menu, and the clip of a selected part must stay on this device ([ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)). This does not permit a UIKit text field. SwiftUI has `isSceneCaptured`, but only the trait distinguishes an unspecified state from an inactive capture ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)).
- The privacy cover of [ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background) is an opaque SwiftUI view on the root of each scene and of each sheet or full-screen cover with sensitive data. It does not hide an alert, a confirmation dialog, a popover, a menu, or the keyboard. Pact uses no cover window of UIKit. Each text field uses the `sensitiveTextEntry()` modifier of `PactDesign`: under the conditions of the cover, the field removes its focus and the system dismisses the keyboard. Pact uses no `searchable` field and no text field in an alert.

### 4.5. Navigation

- The [app root](../apps/ios/Pact/RootView.swift) owns tab selection and the return destination of a guided exercise. In local mode, the practice tabs are **Examples** and **Codes**. In the trial, they are **Requests** and **Contacts**.
- [About](../apps/ios/Packages/PactAbout/Sources/PactAbout/AboutFlow.swift) uses a router. The [request host](../apps/ios/Packages/PactRequests/Sources/PactRequests/RequestsHost.swift) derives its path from the model. The route holds no packet or request terms.
- [Vault](../apps/ios/Packages/PactVault/Sources/PactVault/VaultOverview.swift) and About can use `NavigationSplitView` for the list and details. The [pairing view](../apps/ios/Packages/PactRequests/Sources/PactRequests/PairingScreen.swift) checks the available space on both sides of a display division on iOS 27.1 or later.
- The presenting view owns payment and proposal drafts and the input for a remote check. Rebuilding a sheet on a display change must not discard that input. The archive key remains local to its sheet.
- **A route MUST contain only opaque identifiers**, as on Android ([§3.5](#35-navigation)). Pact does not store a path in `@SceneStorage`. After a relaunch, the application starts at the lock screen or at the root screen.

### 4.6. Dependency injection

Pact uses no DI library. The composition root in the application target creates each service once and passes it down:

- An initializer of a model receives its services as parameters.
- An `@Observable` model goes into the view hierarchy with `.environment(_:)`. A view reads it with `@Environment(ModelType.self)`.
- A service that has a protocol type goes into the environment through an `@Entry` key. The default value of the key is a value type that fails closed: each call returns the "unsupported capability" error. It is not a class instance, so the Xcode 27 warning does not apply. A missing injection then rejects the operation and does not use a weaker service ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 3).
- Tests and previews create their own composition root with fakes.

### 4.7. Platform frameworks

| Capability | Framework |
| --- | --- |
| Hardware keys | CryptoKit `SecureEnclave` and Security (`SecAccessControl`, Keychain) ([ARCHITECTURE.md §13.2](ARCHITECTURE.md#132-secure-enclave-provider), [§13.3](ARCHITECTURE.md#133-keychain-and-biometrics)) |
| Biometric authorization | LocalAuthentication `LAContext`. The SwiftUI `LocalAuthenticationView` is macOS only |
| Optional biometric approval key | Secure Enclave keys with `.biometryCurrentSet` in `PactPlatform` ([ADR-054](adr/0054-biometric-approval-key.md#platform-layers)). Only the trial build uses it |
| Bluetooth LE | Core Bluetooth |
| Files and sharing | `UniformTypeIdentifiers`, `fileImporter`, `ShareLink` |
| File protection | `FileProtectionType`. The entitlement `com.apple.developer.default-data-protection` sets the default class to Complete ([ARCHITECTURE.md §13.4](ARCHITECTURE.md#134-data-protection)) |
| Screen capture state | `UITraitCollection.sceneCaptureState`, read by a UIKit view of the privacy cover and of the sensitive text field in `PactDesign` ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)) |
| Remote push | CloudKit `CKQuerySubscription` on the public database of the Pact container, opt-in, between two iOS devices only; no capsule content in a record ([ARCHITECTURE.md §16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)) |
| Attestation | Proposed for release. DeviceCheck `DCAppAttestService` ([ARCHITECTURE.md §13.7](ARCHITECTURE.md#137-app-attest)) |
| Logging | `os.Logger` with private interpolation; release builds log no request data |

### 4.8. Camera and QR decoding

The [Debug scanner](../apps/ios/Pact/PairingCamera.swift) uses VisionKit `DataScannerViewController` to read QR text on supported devices. [Core Image](../apps/ios/Packages/PactRequests/Sources/PactRequests/PairingQrImage.swift) draws the pairing frames. Rust assembles the multipart text. The main app does not scan binary request capsules.

The following rules describe the proposed release path for binary payloads. Device verification is open.

- The scanner uses AVFoundation: an `AVCaptureSession` with an `AVCaptureMetadataOutput` for the `.qr` type. VisionKit `DataScannerViewController` is not used, because it adds a device support check and gives no more control of the payload.
- A capsule is binary data, so the scanner does not use `stringValue`. It reads `descriptor` as `CIQRCodeDescriptor`. If `descriptor` is nil, the scan is rejected. The scanner gives `errorCorrectedPayload` and `symbolVersion` to Rust, because the length of a character-count field depends on the symbol version.
- Rust decodes the QR segments with its limits. The segment decoder is a new parser of untrusted input. It is fuzzed ([ARCHITECTURE.md §17.5](ARCHITECTURE.md#175-fuzzing-and-negative-tests)). The choice of implementation is an open item ([§6](#6-open-items)).
- Apple does not document this path for byte-mode capsules. A device test MUST confirm the bytes against the cross-platform vectors before the QR carrier is released on iOS.

### 4.9. Tests

Swift Testing comes with the Swift 6.4.2 toolchain. XCTest and XCUITest come with Xcode 27.2. The swift-snapshot-testing version (Point-Free) is in the `Package.swift` of `PactAbout`, `PactDesign`, `PactRequests` and `PactVault`.

- Unit tests use Swift Testing. The cross-platform vectors use parameterized tests.
- UI tests use XCUITest. Accessibility tests use `XCUIVoiceOverService` (iOS 27) and the accessibility audit of XCUITest (`performAccessibilityAudit()`).
- CI runs the audit, but not the VoiceOver tests. On the GitHub runner image `xcode-27`, VoiceOver starts in the simulator, but it refuses each navigation command (observed on 1 December 2026). The test plan `Pact.xctestplan` skips the three VoiceOver tests, and `apps/ios/voiceover.sh` runs them on a Mac with the test plan `PactVoiceOver.xctestplan`.
- A UI test launches the application with a fake of the Rust API. The launch argument `-PactUITestFakeCore` selects it in the composition root. Only a debug build compiles the fake, so a release build ignores the argument ([INVARIANTS.md](INVARIANTS.md#invariants), invariant 10).
- Snapshot tests use swift-snapshot-testing in the test targets only, with an `exact:` version. SwiftPM also resolves swift-custom-dump, swift-issue-reporting (a dependency of swift-custom-dump), and swift-syntax, and the `Package.resolved` file of each of these four packages pins them. The product `SnapshotTesting` has no dependency, so the build does not compile these packages. The snapshots cover the light and dark appearances, the default text size and the accessibility text size AX2, English and Russian, and the iPhone layout. The change that adds iPad support also adds the iPad snapshots ([§4.5](#45-navigation)).
- The [CI workflow](../.github/workflows/ios.yml) uses iPhone 17 Pro with iOS 26.0 for compatibility and iPhone 18 Pro Max with iOS 27.2 for the full suite. Four light confirmation references use a separate `ios27_0` name on iOS 27.0. See the [snapshot instructions](../apps/ios/README.md#tests) before recording an image.
- Previews use `#Preview`, with `#Preview(arguments:)` for variants.
- Secure Enclave, Face ID, Data Protection, and backup behavior need real devices ([ARCHITECTURE.md §17.4](ARCHITECTURE.md#174-device-tests)).
- The Keychain tests run in `PactTests`, inside the application: a test bundle without a host application gets `errSecMissingEntitlement`. The tests that open an item with `userPresence` run only with `PACT_KEYCHAIN_PROMPT_TESTS=1`. The simulator returns the data without a prompt, so only a device proves the prompt.

### 4.10. Formatting and supply chain

- [STATIC-ANALYSIS.md §5](STATIC-ANALYSIS.md#5-ios) selects the checks: the Swift compiler settings, `swift format` from the toolchain (swift-format 6.4.4, the version in Xcode 27.2), and SwiftLint (the version is in `apps/ios/Tools/Package.swift`).
- Each Swift package dependency has an `exact:` version. `Package.resolved` is committed.
- The iOS vault measures the receive interval with the system boot clock (reason 35F9.1). The boot marker and readings stay on the device.
- The application has a privacy manifest `PrivacyInfo.xcprivacy`. It declares the required-reason APIs of the application and of the Rust library.
- The SQLite library that rusqlite bundles into the Rust core calls `statfs` and `fstatfs` on Apple platforms when it opens a database file. The privacy manifest declares the disk space category with reason E174.1. `tools/test_ios_store_compliance.py` checks the declaration in the manifests of the application and of the Stage B exchange application.
- The Debug build settings supply the camera and Bluetooth purpose strings. `Trial-Info.plist` declares the exported types and registers the capsule and invitation files. Both configurations supply the Face ID purpose string. `tools/test_ios_info_plist.py` checks the Swift patterns in its rule list against the project settings and the plist. It also requires a translated purpose string in the String Catalog for each language of `tools/languages.json`. This source check cannot verify the final binary. See the [draft privacy policy and store answers](PRIVACY-POLICY.md).

## 5. Excluded technologies

| Technology | Reason |
| --- | --- |
| Firebase services, FCM, Play Integrity, the Google Play Services application as a requirement | Each needs a server of the developer, or a function would depend on it ([ARCHITECTURE.md §14.6](ARCHITECTURE.md#146-play-integrity), [§16.3](ARCHITECTURE.md#163-notifications-widgets-and-shortcuts)). The ML Kit client libraries are the one exception ([§3.9](#39-camera-and-qr-decoding)) |
| ML Kit unbundled model, Google Code Scanner | They need the Google Play Services application on the device |
| Analytics and crash reporting SDKs (Crashlytics, Sentry, and others) | Data collection; a crash log can contain request data ([ARCHITECTURE.md §15.6](ARCHITECTURE.md#156-errors-and-panic-boundaries)) |
| Room, DataStore, SwiftData, Core Data | The Rust vault owns the state ([ARCHITECTURE.md §10](ARCHITECTURE.md#10-local-storage)) |
| `androidx.security:security-crypto` | Deprecated; the Rust vault and Keystore replace it |
| Retrofit, OkHttp, Ktor, Alamofire | Pact has no backend |
| Navigation 2, `hilt-navigation-compose` | Replaced by Navigation 3 and `hilt-lifecycle-viewmodel-compose` |
| kapt | KSP replaces it |
| `androidx.biometric` | The platform `BiometricPrompt` is sufficient at API 37 |
| `material-icons-core`, `material-icons-extended` | Not maintained |
| The Composable Architecture, Combine for new code | Observation and plain models are sufficient |
| UIKit application life cycle without scenes | The iOS 27 SDK does not launch it |

## 6. Open items

| Item | What must be decided or checked |
| --- | --- |
| ML Kit byte fidelity | The device tests of [§3.9](#39-camera-and-qr-decoding), release condition 1; if they fail, select a different decoder |
| ML Kit without network | Scanning with no network permission and with the telemetry transport blocked: verified on the emulator for the debug build ([ADR-047](adr/0047-android-qr-decoders.md)); not verified on a physical device |
| ML Kit in an isolated process | If the scanner can run in the isolated parser process of [ARCHITECTURE.md §14.10](ARCHITECTURE.md#1410-parser-and-mte); not verified |
| iOS QR payload | The device test of [§4.8](#48-camera-and-qr-decoding); the Rust segment decoder (own code or a crate) and its fuzzing; not verified |
| Revocation data download | Which native interface of [ARCHITECTURE.md §15.2](ARCHITECTURE.md#152-native-interfaces) downloads the revocation data of [§14.5](ARCHITECTURE.md#145-verification-of-hardware-attestation). No application has this download yet, so the [build check](STATIC-ANALYSIS.md#47-mte-mode-and-exported-activities) still refuses `INTERNET` in each variant. The change that adds the download also changes the check and the [privacy policy](PRIVACY-POLICY.md) |
| Stable status of the Compose UI test v2 rules | That these rules are not experimental in the selected version ([§1](#1-rules-for-dependencies), rule 1) |
| QR generation | Generation of the module matrix in Rust or on each platform; tied to "Capsule representations" in [ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production). For the trial path: per platform, candidate (Android ZXing core 3.5.4 in debug builds, iOS Core Image; [ADR-038](adr/0038-candidate-decisions-and-trial-path.md)). Open for release |
| Bluetooth LE profile | The platform APIs are selected. The profile is open in [ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production), "Local channel" |
| UniFFI Swift 6 | Remove the wrapper workarounds when issue 2448 is closed |
| Privacy manifest of the Rust library | The required-reason APIs that the Rust library calls. Declared: file timestamp (the Rust standard library and SQLite), system boot time, and disk space (SQLite). Open: a symbol check of the iOS static library against the list of Apple |
| CloudKit push | The record schema and security roles, the deletion of triggers, the rotation of notification tags, the rate limits, the quotas, and device tests of delivery ([ARCHITECTURE.md §19](ARCHITECTURE.md#19-decisions-to-finalize-before-production), "Infrastructure") |
| Edit menu and inline predictions on iOS | Whether a sensitive text field removes items of the system edit menu, for example Share and Translate, and turns off inline predictions. SwiftUI has no modifier for this, so it needs a UIKit text field and a change of the UIKit rule of [§4.4](#44-ui-and-design) ([ARCHITECTURE.md §13.8](ARCHITECTURE.md#138-screen-and-background)) |

## 7. Sources

### 7.1. Android

- [AGP 9.5.0 release notes](https://developer.android.com/build/releases/agp-9-5-0-release-notes) and [AGP 9.0.0 release notes (built-in Kotlin)](https://developer.android.com/build/releases/agp-9-0-0-release-notes).
- [Gradle releases](https://gradle.org/releases/) and [Gradle dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html).
- [NDK downloads](https://developer.android.com/ndk/downloads) and [16 KB page sizes](https://developer.android.com/guide/practices/page-sizes).
- [Kotlin releases](https://github.com/JetBrains/kotlin/releases) and [KSP releases](https://github.com/google/ksp/releases).
- [Compose BOM mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping), [Material 3 releases](https://developer.android.com/jetpack/androidx/releases/compose-material3), and [Material 3 Adaptive releases](https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive).
- [Material icons in Compose](https://developer.android.com/develop/ui/compose/graphics/images/material).
- [Navigation 3 releases](https://developer.android.com/jetpack/androidx/releases/navigation3), [Lifecycle releases](https://developer.android.com/jetpack/androidx/releases/lifecycle), and [Navigation 3 recipe: passing arguments](https://developer.android.com/guide/navigation/navigation-3/recipes/passingarguments).
- [Dagger releases](https://github.com/google/dagger/releases), [Dagger KSP guide](https://dagger.dev/dev-guide/ksp), and [AndroidX Hilt releases](https://developer.android.com/jetpack/androidx/releases/hilt).
- [CameraX releases](https://developer.android.com/jetpack/androidx/releases/camera) and [Biometric releases](https://developer.android.com/jetpack/androidx/releases/biometric).
- [ML Kit barcode scanning on Android](https://developers.google.com/ml-kit/vision/barcode-scanning/android), [ML Kit release notes](https://developers.google.com/ml-kit/release-notes), [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure), [ML Kit terms](https://developers.google.com/ml-kit/terms), and [`Barcode` reference](https://developers.google.com/android/reference/com/google/mlkit/vision/barcode/common/Barcode).
- [Google Code Scanner](https://developers.google.com/ml-kit/code-scanner).
- [Compose screenshot testing status](https://developer.android.com/studio/preview/compose-screenshot-testing).
- [Android 17 behavior changes](https://developer.android.com/about/versions/17/behavior-changes-17) and [Android 16 behavior changes](https://developer.android.com/about/versions/16/behavior-changes-16).
- [JNA changes](https://github.com/java-native-access/jna/blob/master/CHANGES.md).

### 7.2. Apple

- [Xcode 27.2 release notes](https://developer.apple.com/documentation/Xcode-Release-Notes/xcode-27_2-release-notes) and [Xcode 27 release notes](https://developer.apple.com/documentation/Xcode-Release-Notes/xcode-27-release-notes).
- [iOS and iPadOS 27 release notes](https://developer.apple.com/documentation/ios-ipados-release-notes/ios-ipados-27-release-notes).
- [Swift 6.4 released](https://swift.org/blog/swift-6.4-released/) and [Swift releases](https://github.com/swiftlang/swift/releases).
- [Build settings reference](https://developer.apple.com/documentation/xcode/build-settings-reference).
- [SwiftUI updates](https://developer.apple.com/documentation/updates/swiftui) and [Observations](https://developer.apple.com/documentation/observation/observations).
- Human Interface Guidelines: [materials](https://developer.apple.com/design/human-interface-guidelines/materials), [navigation and search](https://developer.apple.com/design/human-interface-guidelines/navigation-and-search), [alerts](https://developer.apple.com/design/human-interface-guidelines/alerts), [privacy](https://developer.apple.com/design/human-interface-guidelines/privacy), [accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility).
- [AVMetadataObject.ObjectType.qr](https://developer.apple.com/documentation/avfoundation/avmetadataobject/objecttype/qr) and [CIQRCodeDescriptor](https://developer.apple.com/documentation/coreimage/ciqrcodedescriptor).
- [LocalAuthenticationView](https://developer.apple.com/documentation/localauthentication/localauthenticationview) and [sceneCaptureState](https://developer.apple.com/documentation/uikit/uitraitcollection/scenecapturestate).
- The keyboard and text input, checked on 3 December 2026: [WWDC23: Keep up with the keyboard](https://developer.apple.com/videos/play/wwdc2023/10281/), [FocusState](https://developer.apple.com/documentation/swiftui/focusstate), [UITextInputTraits](https://developer.apple.com/documentation/uikit/uitextinputtraits), [writingToolsBehavior](https://developer.apple.com/documentation/swiftui/view/writingtoolsbehavior(_:)), [SecureField](https://developer.apple.com/documentation/swiftui/securefield), and [custom keyboards](https://developer.apple.com/library/archive/documentation/General/Conceptual/ExtensibilityPG/CustomKeyboard.html).
- [Privacy manifest files](https://developer.apple.com/documentation/bundleresources/privacy-manifest-files).
- [swift-snapshot-testing releases](https://github.com/pointfreeco/swift-snapshot-testing/releases) and [swift-format](https://github.com/swiftlang/swift-format).

### 7.3. Rust and the boundary

- [Rust stable channel](https://static.rust-lang.org/dist/channel-rust-stable.toml).
- [UniFFI changelog at v0.33.0](https://github.com/mozilla/uniffi-rs/blob/v0.33.0/CHANGELOG.md), [UniFFI Swift 6 issue 2448](https://github.com/mozilla/uniffi-rs/issues/2448), and [UniFFI Gradle integration](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html).
- [cargo-ndk](https://crates.io/crates/cargo-ndk).
