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

The opt-in `:exchange` module builds a separate debug app. Choose one in-person contact check or one four-device quorum test. It uses the candidate protocol in `tools/compatibility/approval-exchange`. Use only test devices and a trusted USB host. A debug host has access to the app sandbox. The test vault uses device-bound Keystore slots and a separate no-backup directory. A new session replaces the old test key and routes. The app needs ARM64, Android 17, a secure screen lock and hardware ML-DSA-87 and P-256 keys with authentication for each use.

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

Leaving the screen ends the session and cancels active prompts. The app locks the test vault and deletes the signing keys, packets and session journal. Delete packet copies from the host after the test.

### Update a paired recipient key

Before the request, either device can rotate its X-Wing key. Use the same USB commands for all three encrypted packets. Each update step removes the previous `out` packet. Each device uses its separate management signing keys.

1. On the device that owns the key, select **Rotate my test recipient key** and confirm. Copy its offer to the peer.
2. On the peer, check the offer and sign a challenge. A verified offer blocks exports to the previous key immediately. Copy the challenge to the owner.
3. On the owner, check the challenge and sign the proof. Copy the proof to the peer. Select **I copied the proof** on the owner.
4. On the peer, verify the proof and accept the new key. The owner cannot confirm that the peer completed this step. Wait for the peer to finish before sending a new request.

To test a delayed reply, first send the request and export its reply. Select **Export saved reply again** to check that the bytes match. Keep a copy under a separate name on the host. Rotate the requester's recipient key with the steps above. The responder now blocks further exports of the old reply. Send the saved copy to the requester before the original deadline. The previous key can only receive for up to 24 hours. A restart, an uncertain clock or another rotation ends that period early. An export is a local handoff. Pact cannot recall a copy.

If the responder checks a key offer while reviewing the request, Pact closes that request. End the session and pair again to make another request. If the outcome of a key change is uncertain, Pact ends the session. Start a new test on both devices.

### Four-device quorum test

Select **Set up a four-device quorum test**. Use the USB commands above with `adb -s SERIAL` for each Android device. Keep all four screens open. This trial changes one test permission. It cannot authorize a payment and does not use Android Protected Confirmation.

1. Assign one role to each device. Collector and Voter belong to the same test identity. Relay and Reader are contacts. Select the same scope and common circle setting on all four devices.
2. Copy each public card to the three other devices. Read one card at a time. In person, compare the roles, scope, circle and the entire first code on all four screens. End the test if anything differs.
3. Confirm the match. Repeat the transfer and comparison with the encrypted introductions and the second code.
4. Review the proposed change. Version 2 removes the test approval permission from Voter in the selected scope. Both devices retain management permission. Sign on Collector and Voter. Copy the encrypted vote from Voter to Collector. Select **Verify vote and apply event**.
5. On Collector, export the complete event separately for Voter and Relay. Copy `out` to the named recipient before the next export. Verify on each recipient. A repeat gives a duplicate result without another policy change.
6. Relay can forward the event to Reader only for the whole identity and only if Relay groups the test identity and Reader in the same circle. Forwarding discloses the identity and its change to Reader. Reader verifies both original votes. A change limited to the relationship with Relay cannot be forwarded.

A conflict blocks further operations. End that test on all four devices. For the candidate encoding, see the [Stage B quorum trial](../../tools/compatibility/approval-exchange/QUORUM.md).

### Android emulator test

Connect an Android 17 ARM64 emulator. Set `ANDROID_SERIAL` to its serial number. Run `./gradlew --warning-mode=fail -Ppact.exchange=true :exchange:connectedDebugAndroidTest`. The instrumentation APK pairs two sessions with temporary JCA keys and in-memory key slots. It checks a new request after rotation, exact redelivery before the update, rejection of redelivery after the update, acceptance of an earlier copy and rejection of a replay. On a device without KeyMint 5 it also checks that the app refuses to generate signing keys. Hardware authorization and Android Protected Confirmation require separate device tests.

The quorum tests run four separate sessions on the same emulator. They exercise the Android file transfer and the Rust bindings with temporary keys. They check permitted forwarding, duplicate delivery and both restrictions on forwarding.
