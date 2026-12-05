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

## Stage B test exchange

The opt-in `:exchange` module builds a separate debug app for one in-person contact check. It uses the candidate protocol in `tools/compatibility/approval-exchange`. Use only test devices and a trusted USB host. A debug host has access to the app sandbox. The app needs ARM64, Android 17, a secure screen lock and hardware ML-DSA-87 and P-256 keys with authentication for each use.

Run these commands in `apps/android` with the tools from `AGENTS.md`.

```sh
CARGO_BUILD_JOBS=2 ./gradlew --warning-mode=fail -Ppact.exchange=true :exchange:assembleDebug :exchange:testDebugUnitTest
apk=exchange/build/outputs/apk/debug/exchange-debug.apk
apksigner verify --print-certs "$apk"
adb install "$apk"
```

For Android Protected Confirmation, the iPhone tester MUST run `apksigner verify --print-certs` on an independently trusted copy of the Stage B APK. Use its SHA-256 signing certificate digest. Reject a digest supplied by the peer. Select registration on Android before you start. Registration or confirmation failure ends the test. Use Android as the responder to test this proof.

Keep both test screens open. Transfer the offers in both directions. Compare every character of the first code on both screens. If the codes match, transfer the introductions and compare the second code. End the session on either mismatch. Choose which device sends the request. Transfer the request, review it, then transfer and verify the signed answer before the deadline.

Use the following commands in a private host directory. After the app says that a packet is ready, copy it to the peer. Rename the file from the peer to `incoming.packet` and publish it before you tap the button to read it. Repeat these steps for each packet.

```sh
umask 077
adb exec-out run-as dev.po4yka.pact.exchange cat no_backup/exchange/out > outgoing.packet
adb shell -T 'run-as dev.po4yka.pact.exchange sh -c "cd no_backup/exchange && cat > in.tmp && mv in.tmp in"' < incoming.packet
```

Leaving the screen ends the session and cancels active prompts. The app deletes the test keys, packets and journal at session end and before it starts another session. Delete packet copies from the host after the test.

### Android emulator test

Connect an Android 17 ARM64 emulator. Set `ANDROID_SERIAL` to its serial number. Run `./gradlew --warning-mode=fail -Ppact.exchange=true :exchange:connectedDebugAndroidTest`. The instrumentation APK creates two sessions with temporary JCA keys. It checks the two pairing codes, the encrypted exchange, exact redelivery and rejection of a replay. On a device without KeyMint 5 it also checks that the app refuses to generate signing keys. Hardware authorization and Android Protected Confirmation require separate device tests.
