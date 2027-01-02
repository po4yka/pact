<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact for Android

For a first exchange, see the [user guide](../../docs/USER-GUIDE.md). Check the [build comparison](../../docs/IMPLEMENTATION-STATUS.md) before you use the [device test plan](../../docs/DEVICE-TEST-PLAN.md). The [Stage B test exchange](#stage-b-test-exchange) uses a separate app.

The native Android application: Kotlin, Jetpack Compose, and the Rust core through UniFFI. `docs/PLATFORM-STACK.md` §3 selects each library, tool, and version. `python3 tools/check.py --area android --list` prints the commands to build, test, and lint.

## Select a build

From `apps/android`, run `./gradlew :app:assembleDebug` for the trial or `./gradlew :app:assembleRelease` for the unsigned release APK. A physical device needs a signed copy of that build. The benchmark variant uses debug signing and does not validate the Release signing process. See [build and check notes](#build-and-check-notes) for prerequisites. Use test data only. Keep both phones on the same trial version. An older build can reject an updated journal or archive.

## Open the app

Pact checks the local store without an authentication prompt. An empty store starts the welcome guide. Select **Go to vault** to continue to setup. An existing vault opens the entry screen. If the check fails, select **Check again**. Pact offers **Create vault** only for an empty store.

The navigation bar moves to a side rail in a wide window. When you leave **Vault**, Pact locks it and clears the draft name. In the vault, select a row to see its details. The list stays next to the details in a wide window. A key check or a key change keeps the draft. In **Settings**, you can turn off haptic feedback until you restart Pact.

In a release build, **Examples** and **Codes** offer practice exercises in each [language of the application](../../docs/DESIGN.md#61-languages-and-formats). Select **Preview a payment request** to check example details with the Rust core. The draft stays in memory and closes when the app enters the background. The release application has no trial engine and cannot pair, sign, or send a request. The welcome guide opens practice exercises even in a debug build.

In a debug build, open **Contacts** or **Requests**. The **New request** launcher shortcut also opens **Requests**. It cannot select a contact or sign a request. Select **Unlock contacts and requests** and use a strong biometric or the device credential. Opening a tab does not start a prompt. Pair in person with the [five QR codes](../../docs/USER-GUIDE.md#pair-two-phones-in-person). In **Contacts**, select **Open requests** on the card of a contact to restore its current request, review, or signed reply. In **Requests**, send a contact check or a payment request. Use test data only. Check all terms before signing. Pact does not transfer money. Send the text through a messenger and paste the reply in Pact. **Requests** also accepts a pasted message when no contact is selected: Pact finds the saved contact by the [route of the capsule](../../docs/adr/0051-delivery-hints.md), and you start the check. Cancellation blocks the reply on this phone. It cannot remove a message from the other device.

In **Contacts**, select **Add a contact remotely** or **Review received file**. Use one private chat for files and a different, previously verified chat for both Pact codes. The steps include instructions for Signal, Telegram secret chats and iMessage. On Android, iMessage requires a separate Apple device. You can also ask a mutual in-person contact to act as a witness. To resume, unlock Contacts and select **Resume remote pairing**. Before you close the exchange, check that both people received the signed confirmations. Only contact checks are available until you pair in person. See [Remote contacts](../../docs/adr/0046-remote-contacts.md) for both roles and recovery.

Use **Request history** to check or clear completed records. To block a lost peer device on this phone, open **Contact details and history** of the contact in **Contacts** and select **Block this device**. The device moves to **Blocked devices**. To delete a saved device, select **Remove from this phone**. See [Remove or unblock a device](../../docs/USER-GUIDE.md#remove-or-unblock-a-device). To prepare for loss of this phone, select **Prepare a revocation code**. Sign and save the `.pact` file away from the phone. Anyone with that code can revoke this device. Each contact must apply the code on their own phone. **End session** closes the directory and clears the screens. The debug session also ends on screen lock, capture, or five minutes in the background.

Open **Settings** → **How Pact works** to replay the example. Start either exercise from **Settings**. **Finish practice** returns there even after a switch between exercises. In the trial, use **Open contacts** or **Open requests** to continue to the corresponding protected area. These actions do not unlock it.

The [local journal](../../docs/USER-GUIDE.md#local-journal-and-diagnostics) is available in both builds. Preparation upgrades the vault to format 3. The trial directory uses separate storage. Open **Settings** → **Diagnostics** to inspect the build report before sharing it.

Select **Settings** → **About Pact** to see how Pact uses each profile.

### Foldable screens

Pact uses the fold bounds that Android reports for the app window. In book mode, each list and its details can use a separate side. The vault, profiles and trial directory use one side if either pane is too narrow. In tabletop mode the navigation bar stays at the bottom. QR codes and the camera preview use one side. Instructions and actions use the other side if there is space.

Changing the window size keeps the active task. A change that stops the activity still locks the vault. If the screen turns off, the trial session ends. If two Pact windows are active at the same time, leave one active before you authorize a trial operation.

The Android workflow runs the Fold and Flip jobs on pull requests and pushes to main that change Android, the Rust core, or the checks. Both jobs use the debug APKs from the same build. Each job checks both fold directions, the flat display and five QR decoder cases. It marks a row in the practice example and checks the code and mark after each posture change. Fold also checks the cover display. The [device test plan](../../docs/DEVICE-TEST-PLAN.md#android-foldable-phones) covers the remaining hardware tests.

To repeat the checks from `apps/android`, set `ANDROID_HOME` and install the emulator, platform tools, command-line tools 23.0 or later and the Android 37.0 Google APIs 16 KB image for the host ABI. Enable hardware acceleration. The script creates and removes a temporary AVD on port 5582 for Fold or 5584 for Flip.

```sh
./gradlew --warning-mode=fail :app:assembleDebug :app:assembleDebugAndroidTest
python3 ../../tools/android_foldables.py Fold
python3 ../../tools/android_foldables.py Flip
```

### Layout and navigation checks

- In local mode, the second and third destinations are **Examples** and **Codes**. In the trial they are **Requests** and **Contacts**. Open each trial destination without a screen lock. The selected tab and the heading must agree. Access still requires the lock.
- Check the payment confirmation in Russian at 320 and 390 dp with a font scale of 2. The payee appears first. Scroll to the account and purpose. Check the scroll indicator and both actions.
- Check the request and reply rows in the inbox. **Send this request** and **Send this answer** must identify the saved item.

See the [navigation tests](app/src/test/kotlin/dev/po4yka/pact/TaskScreenNavigationTest.kt), [review tests](feature/request/src/test/kotlin/dev/po4yka/pact/feature/request/ReviewScreenTest.kt) and [benchmark limitations](../../docs/PERFORMANCE.md#android-selector-compatibility).

### Consent in debug builds

In **Contacts**, select **Open requests** on the card of a verified contact, then **Ask for approval**. To propose a family action, select **Pick up a child** or **Hand over keys**. Enter the name, place and UTC minute. The requester proposes to do this action. To propose a device change, select **Consent to add a device** or **Consent to revoke a device**. Select the target from your paired devices. Compare the device ID and full key bundle fingerprint with its owner.

Review the exact terms before signing. The recipient can approve or decline. The signed reply records consent only. It cannot complete an action, add a key or block a device. Use the separate device workflows for changes to trust. The request history and recovered records keep the proposal type when the full terms expire.

### Request notifications in debug builds

Unlock the saved contacts and open **Requests**. At the bottom, select **Enable request notifications** to create a local notification channel and request Android permission. Use **Manage request notifications** to change or disable it in system settings. Pact does not need this permission to receive a request.

After Rust verifies and saves a new incoming request, the default notice says only “New Pact request”. Tap it to open Pact with the usual lock checks. A notice cannot sign a response. Reopening a saved request, a rejected packet and a reply do not trigger notices. Android has no remote push or background listener.

With notifications on, select **Enable the count for this session** in **Requests**. The next request uses a separate notification channel. The alert can show the number of incoming requests that need a decision on the app icon. Some launchers show only a dot. Pact updates the count while the alert is active. It can become stale. A lock clears the alert and turns the option off.

### Offline transfer and recovery in debug builds

Open a `.pact` file in **Requests**, or share one packet or its text with Pact from another app. Pact finds the saved contact by the [route of the capsule](../../docs/adr/0051-delivery-hints.md) and shows it. Check the contact, then start the check. Check the terms before you answer. Use **Save a .pact file** or **Share a .pact file** to send a packet or a signed revocation code. Revocation files are public. A transfer does not approve a request.

To transfer a request or reply by camera, select **Show QR code** on the send screen. On the other phone, select **Open requests** on the card of the contact in **Contacts**, then **Scan the request QR code** or **Scan the reply QR code**. The second option appears when you have an outgoing request. Keep both apps open until the scan completes. Check the selected contact before import. A background interruption clears the scan.

After you sign the revocation of your phone, the **Revocation code** screen shows the ways to save and to send the code. It also shows the fingerprint of this phone under **This phone**. To print the code, select **Save printable emergency copy**. Keep the pages separate from the archive and recovery key. To check them, unlock **Contacts**, select **Manage devices and recovery**, then **Scan emergency copy**. Scan all codes from the same set. Compare the device ID with a trusted record kept separately from the printout. Cancel at this step for a test. After a loss, you can use a new installation to share the recovered revocation file with each contact, or select **Save a .pact file**. Each recipient must check and apply it.

For Bluetooth LE, select **Send via Bluetooth · Show code** on the sending Android phone and **Receive from Android · Scan code** on the receiving Android phone. You can also show the code on the receiving phone and scan it on the sender. With an iPhone, show the code on Android. Allow nearby devices and camera access when requested. Keep the code private and both apps open. Each invitation has a separate service identifier and expires after 90 seconds. If the transfer stops, start again with a new code.

Pair your own phones in person. On each phone, open **Contacts** and select **Open requests** for the other phone. Return to **Contacts**. Select **Manage devices and recovery**, then **Link my devices**. On the new phone, create a proof. Approve both key pairs, then send the `.pactdevice` file to the primary phone. On the primary phone, open the proof and sign the link. Return the signed file and open it on the new phone. To verify a link, another contact must first pair with each phone. Each phone keeps its own keys. The primary phone can sign changes to the permissions of the second phone.

In **Link my devices**, select **Trust history and permissions**. The primary phone can limit the second phone to contact checks, permit the actions of its existing pairings or revoke it permanently. Check both device IDs before you sign. Only the primary phone can export a signed permission change from history. Either linked phone can export the original link. Share each file only with phones that know both devices. Each recipient must first use **Open a signed link** for version 2. For each later file, select **Check a trust update**, read the proposed change and confirm. Ask for any missing versions. Filling a gap can activate saved changes. A local block does not send an update.

In **Contacts** → **Manage devices and recovery**, select **Create encrypted archive** to save a `.pactarchive` file. After Pact saves the file, the **Recovery key** screen shows the 64-character key in four numbered rows. Write it down and store it separately from the file. The Back gesture does not close the screen: Pact first asks if you stored the key. Anyone with the file and key can read the archived data. On a new installation, open **Contacts** → **Manage devices and recovery** and select **Restore archive** before you pair a device. Open the directory again after restoration. **Recovered data** shows historical contacts and completed records. You can apply the saved haptic setting for this session or delete the recovered data. Pair with each contact again. The archive cannot restore signing authority, pending requests or device keys.

### Deferred requests and device changes in debug builds

In **Contacts**, select **Open requests** on the card of a saved contact. Use the [24-hour option](../../docs/USER-GUIDE.md#send-a-question-and-check-the-answer) for a contact check or a payment request. Family and device proposals keep the five-minute deadline.

For an [introduction](../../docs/USER-GUIDE.md#introduce-one-contact-to-the-linked-phone), select the phone with **Open requests** in **Contacts** before you open **Manage devices and recovery** → **Introduce a linked phone**. For a [receive key change](../../docs/USER-GUIDE.md#change-a-receive-key), select the contact inside **Change receive key**. Before a planned change, complete all pending challenges for offers from other phones. Pact refuses the planned change until you finish these exchanges. To change the key on all routes, select **Change the key for all contacts**. Complete the offer, challenge and proof for each waiting device. **Emergency key change** also closes the old routes immediately and cancels pending exchanges. In **Manage devices and recovery** → **Trust circle**, include only people who know one another. A member can ask for a signed revocation or forward one. Delivery is manual.

After a restore, open **Contacts** → **Manage devices and recovery** → **Recovered data**. If the archive includes the old device card, follow [Replace a lost phone](../../docs/USER-GUIDE.md#replace-a-lost-phone) to check the separate revocation file before you share it. Pair again in person.

### QR scanner in debug builds

The pairing scanner of debug builds reads QR codes with ML Kit barcode scanning (bundled model) on a device with Google Play Services, and with ZXing on all other devices. If ML Kit fails, the scanner continues with ZXing ([ADR-047](../../docs/adr/0047-android-qr-decoders.md)). The debug manifest removes the network permissions and the upload components of the ML Kit analytics transport, so the scan does not use the network. A release build has no scanner.

To check the telemetry block on an emulator with Google APIs, run `TrialQrDecoderDeviceTest` and read the log: the application process must show `unable to connect to service: com.google.android.gms.common.telemetry.service.START`, and no `BoundBrokerSvc` line of the Google Play Services process may name `telemetry.service`.

`TrialQrDecoderDeviceTest` reads the core vectors with both decoders on a device. To test the ZXing path on an emulator with Google APIs, disable Google Play Services before the test with `adb shell pm disable-user --user 0 com.google.android.gms`, and enable it again after the test with `adb shell pm enable com.google.android.gms`.

### Local request storage

The candidate request store accepts up to 4 MiB of snapshot data in credential-protected, non-backup storage. Each session uses a separate journal key. The system prompt authorizes a Keystore cipher operation that protects or opens this key. A lock cancels the prompt and clears the key from the session. The first authorized open of an earlier trial snapshot adds this protection through the same atomic file update. If a protected snapshot loses its key, Pact does not create a replacement.

The outer file uses two rotating Android Keystore slots with hardware AES-256-GCM keys that work only on an unlocked device. A separate slot holds only the authenticated empty state during the first write. Each commit compares the previous bytes under the process lock, writes and syncs a new file, replaces the old file, syncs the directory, verifies the new snapshot, and deletes the old key. A missing file with a key, a missing key, a wrong tag or a stale write causes an error. A failure after the rename can leave a new snapshot and two keys. The next successful open or commit removes the unused key after a directory sync. The store cannot detect rollback of both Keystore and the file.

The debug adapter calls the persistent Rust engine. It keeps the existing approval and management key pairs in Android Keystore. Each key must pass the hardware and per-use authentication checks on creation and reuse. A device without the required TEE or StrongBox support cannot sign. The system prompt names the action for each signature. The management keys sign device revocations, proofs of control and device links. The release adapter does not create a trial engine.

## Modules

| Module | Content |
| --- | --- |
| `:app` | `PactApplication`, the single activity and the screen protection of its window, and the top-level navigation display |
| `:core:ffi` | The dispatcher of the calls into Rust, the mapping of the typed errors, and the hand-written provider interfaces |
| `:core:ffi:bindings` | The generated UniFFI bindings and the `.so` files of the Rust core. Only `:core:ffi` depends on it |
| `:core:platform` | [Keystore, biometric prompts, device capabilities, clock and journal storage](core/platform/README.md) |
| `:core:designsystem` | The theme, the fixed status colors, the Material Symbols that it uses, the shared components of `docs/DESIGN.md` §4 (status view, fact list, terms row, contact header, fingerprint), and the presentation of the trust states with its string resources |
| `:feature:vault` | The local vault screen and its foreground session |
| `:feature:request` | The contact directory, payment form, pairing, decisions, history, transfers, alerts, device changes and recovery |
| `:feature:about` | The practice exercises, the version of the Rust core, and the cryptographic profiles |
| `:exchange` and `:exchange:bindings` | Separate Stage B app and its Rust bindings. Only with `-Ppact.exchange=true` |
| `:benchmark` | Optional Macrobenchmark tests for motion. They measure the `benchmark` build type of `:app` on a device (`docs/PERFORMANCE.md`) |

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
| `pact.android.benchmark` | A `com.android.test` module that has only the `benchmark` variant and tests `:app` |
| `pact.android.screenshot` | The Compose UI test libraries and the Roborazzi screenshot tests, which `check` verifies |
| `pact.android.rust` | The task that calls `cargo ndk` and gives the libraries to each variant as generated `jniLibs` |
| `pact.module-rules` | The `checkModuleRules` task, which checks the dependencies between the modules. `check` runs it |
| `pact.ktfmt` | The `ktfmtCheck` and `ktfmtFormat` tasks |
| `pact.detekt` | Advisory detekt with type resolution and the merged SARIF report. Only with `-Ppact.detekt=true`; its source is `build-logic/convention/src/detekt/kotlin` |

`gradle/libs.versions.toml` is the one version catalog. An entry exists only if a module or the build logic uses it.

## Rules

- A screen shows the immutable models of `:core:ffi`. It takes no protocol or trust decision (`docs/INVARIANTS.md`, invariant 1).
- Only `:core:ffi` uses the generated package `dev.po4yka.pact.core.ffi.generated`. Its debug source set contains the trial adapter. An adapter in `:core:platform` implements the hand-written interface `SecureStorage`, not a generated one.
- A navigation key contains only opaque identifiers (`docs/PLATFORM-STACK.md` §3.5).
- The application excludes its state from each backup and transfer direction (`docs/ARCHITECTURE.md` §14.8).

## Stage B test exchange

The opt-in `:exchange` module builds a separate debug app. Its module `:exchange:bindings` builds `libapproval_exchange.so` and generates the UniFFI bindings. Choose an in-person contact check, a four-device quorum test or a three-device admission. It uses the candidate protocol in `tools/compatibility/approval-exchange`. Use only test devices and a trusted USB host. A debug host has access to the app sandbox. The test vault uses device-bound Keystore slots and a separate no-backup directory. A new contact or quorum session replaces its old test key and routes. The admission has its own vault and Keystore aliases. The app needs ARM64, Android 17, a secure screen lock and hardware ML-DSA-87 and P-256 keys with authentication for each use.

Run these commands in `apps/android` with the toolchain of section "Build and check notes".

```sh
CARGO_BUILD_JOBS=2 ./gradlew --warning-mode=fail -Ppact.exchange=true :exchange:assembleDebug :exchange:testDebugUnitTest
apk=exchange/build/outputs/apk/debug/exchange-debug.apk
apksigner verify --print-certs "$apk"
adb install "$apk"
```

For Android Protected Confirmation, the iPhone tester MUST run `apksigner verify --print-certs` on an independently trusted copy of the Stage B APK. Use its SHA-256 signing certificate digest. Reject a digest supplied by the peer. Select registration on Android before you start. Registration or confirmation failure ends the test. Use Android as the responder to test this proof.

The upper half of the seal marks the first comparison. The lower half marks the second. Only a full manual comparison can establish a match. The result shows the decision, the signature checks, the time check and the presence or absence of trusted display evidence separately.

Keep both test screens open. Transfer the offers in both directions. Compare every character of the first code on both screens. If the codes match, transfer the introductions and compare the second code. End the session on either mismatch. Choose which device sends the request. Transfer the request, review it, then transfer and verify the signed answer before the deadline.

Use the following commands in a private host directory. After the app says that a packet is ready, copy it to the peer. Rename the file from the peer to `incoming.packet` and publish it before you tap the button to read it. Repeat these steps for each packet.

```sh
umask 077
adb exec-out run-as dev.po4yka.pact.exchange cat no_backup/exchange/out > outgoing.packet
adb shell -T 'run-as dev.po4yka.pact.exchange sh -c "cd no_backup/exchange && cat > in.tmp && mv in.tmp in"' < incoming.packet
```

Leaving a contact or quorum test ends the session and cancels active prompts. The app locks that test vault and deletes its signing keys, packets and session journal. Delete packet copies from the host after the test.

### Admit a second device

Select **Add a second test device** on three devices. Choose D1 (existing device), D2 (new device) and Carol (existing contact). For the USB commands above, use `no_backup/admission-exchange` in both directions. Transfer only the current `out` file to the intended peer.

1. D1 and Carol exchange public cards. Compare the full fingerprints before confirming. Exchange the encrypted setup packets and compare the second fingerprints. Repeat both comparisons between D1 and D2. Carol and D2 do not pair in person.
2. D2 sends its proof to D1. D1 reviews and signs the admission for contact checks only. Transfer the admission to Carol. Carol reviews it and explicitly permits disclosure of her contact data. Return Carol’s signed consent to D1.
3. D1 sends Carol’s pin to D2. D2 returns its addressed offer through D1. D1 introduces D2 to Carol. Carol sends her reply directly to D2. Each endpoint now sends its own challenge and answers the peer’s challenge. Transfer each acknowledgment directly to the other endpoint. Complete the test contact check over the new link.
4. To check recovery, keep a copy of an exported encrypted packet on the trusted host. Close and restart the app on the same OS boot. Select **Unlock and resume saved admission**, then **Export the saved packet again**. Compare the files with `cmp`. Deliver the saved copy. A receiver can select **Read an exact copy of an earlier incoming packet** to retry the stored delivery. Use the original five-minute deadline.
5. **Lock this device** closes the foreground handle and clears the local transport files. **Cancel saved admission** closes the exchange in the vault and removes its admission signing aliases. Confirm cancellation on each device.

### Update a paired recipient key

Before the request, either device can rotate its X-Wing key. Use the same USB commands for all three encrypted packets. Each update step removes the previous `out` packet. Each device uses its separate management signing keys.

1. On the device that owns the key, select **Rotate my test recipient key** and confirm. Copy its offer to the peer.
2. On the peer, expand **Contact key update** during a review. Check the offer and sign a challenge. A verified offer blocks exports to the previous key immediately. Copy the challenge to the owner.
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

Run `./gradlew --warning-mode=fail :core:ffi:connectedDebugAndroidTest` for the pairing in person of the trial path. It pairs two trial sessions through the QR parts and the QR reader, starts each session again after each step, and completes a contact check. A second test sends the code of a third phone, which must not change the saved step. The keys are temporary JCA keys and the journals are in memory.

The quorum tests run four separate sessions on the same emulator. They exercise the Android file transfer and the Rust bindings with temporary keys. They check permitted forwarding, duplicate delivery and both restrictions on forwarding.

The admission test runs D1, D2 and Carol with three vaults. Before D1 introduces D2 to Carol, the test locks D2 and removes its transport files and session journal. It constructs a fresh controller, rejects different signing keys, unlocks the vault with its original test keys and checks the saved packet byte for byte. D2 and Carol then complete the direct contact check. The test APK supplies software signing keys and test storage slots.

## Connected test results

Set `ANDROID_SERIAL` to select one test device. Without it, each online device must report results. Wait for the system and its package manager to start. The Gradle convention checks readiness before each `connectedDebugAndroidTest` task of `:app`, `:core:ffi`, `:core:platform`, `:feature:about` and `:exchange`. After the task it requires a fresh XML report from each device. A missing suite, incomplete run, duplicate case, failure or skipped test fails the task. A class or method filter must produce results for each selection. Update the suite counts in `ConnectedTests.kt` when you change the device tests.

A full platform run needs a [physical device with the required key protection](core/platform/README.md). An emulator can run the app and exchange suites. The exchange test keys do not prove hardware support.

## Build and check notes

The build needs JDK 21, the Android SDK package `platforms;android-37.1` and NDK `30.0.16248370`, and `cargo-ndk` 4.1.2. `python3 tools/check.py --area android --slow --list` prints the check commands, with the release build and advisory detekt checks. See the [version catalog](gradle/libs.versions.toml) for the detekt version.

- The Kotlin compiler treats warnings as errors (`docs/STATIC-ANALYSIS.md` §4.2). `lint.xml` lists the disabled Lint checks with their reasons.
- The ktfmt plugin is applied only with `-Ppact.ktfmt=true`, because it calls a deprecated Gradle API (`docs/STATIC-ANALYSIS.md` §4.4). `./gradlew -Ppact.ktfmt=true ktfmtFormat` formats the Kotlin sources, the Gradle scripts of each project, and `build-logic/convention`. `./gradlew recordRoborazziDebug` records the screenshots again after an intended change of the UI.
- After `./gradlew --warning-mode=fail assembleRelease bundleRelease`, run `python3 ../../tools/check_release_artifacts.py --android app/build/outputs`. CI checks the DEX files, both ABIs and the other archive entries in the APK and AAB for [known trial and test markers](../../tools/packaging/README.md#release-products).
- `:core:ffi:bindings:cargoNdkBuildDebug` and `:core:ffi:bindings:cargoNdkBuildRelease` call `cargo ndk` for `arm64-v8a` and `x86_64`, and they reject a cargo-ndk version that is not the pinned one. The debug build adds the Cargo feature `trial` of [ADR-038](../../docs/adr/0038-candidate-decisions-and-trial-path.md), and it fails when `libpact_ffi.so` does not export the trial constructors of `TRIAL_REQUIRED_EXPORTS`. The release build fails when `libpact_ffi.so` exports a symbol with the prefix `uniffi_pact_trial_`. `:app:verifyDebugPageAlignment` and `:app:verifyReleasePageAlignment` run after each task that packages an APK. They check each `.so` file in the APK, including the files of JNA, and they require `libpact_ffi.so` for each ABI. `:app:verifyDebugBundlePageAlignment` and `:app:verifyReleaseBundlePageAlignment` run after each `bundle<Variant>` task. bundletool 1.18.3 makes the APKs of the App Bundle with the `aapt2` of AGP, and the task checks each `.so` file in them. The task fails if the plugin classpath has a bundletool version that is not the version of the catalog. Together, these APKs must have `libpact_ffi.so` for each ABI. The reports are in `app/build/reports/page-alignment/`.
- `:app:verifyDebugMemtagMode`, `:app:verifyReleaseMemtagMode`, `:app:verifyDebugExportedActivities`, and `:app:verifyReleaseExportedActivities` run before `package<Variant>`, `bundle<Variant>`, and `assemble<Variant>`. They require `android:memtagMode="sync"` and exactly one exported activity in the merged manifest (`docs/STATIC-ANALYSIS.md` §4.7). The reports are `app/build/reports/memtag-mode/` and `app/build/reports/exported-activities/`. `:app:verifyDebugForbiddenPermissions` and `:app:verifyReleaseForbiddenPermissions` run before the same tasks. They fail if the merged manifest asks for the `INTERNET` permission. The reports are in `app/build/reports/forbidden-permissions/`.
- detekt is advisory and runs only with `-Ppact.detekt=true` (`docs/STATIC-ANALYSIS.md` §4.5). Without the property, `build-logic` does not compile the plugin `pact.detekt` and the detekt plugin is not on the classpath. `config/detekt/detekt.yml` has the limits of `docs/STATIC-ANALYSIS.md` §8.1. The findings do not fail the build. Read the report, and fix a new finding of a size or complexity limit, or add a suppression with a reason (`docs/STATIC-ANALYSIS.md` §8.3). Run `./gradlew -Ppact.detekt=true detektMain detektTest` to merge all variants, including release and release unit tests, into `build/reports/detekt/detekt.sarif`. Then run `python3 ../../tools/android_sarif.py --detekt` to make `build/reports/detekt/detekt-github.sarif`. This step removes only identical results in the same run.
- The screenshots cover the light theme, the dark theme, a font scale of 2, and an expanded window. Robolectric downloads its Android runtime JAR files when a test runs: Gradle dependency verification does not cover this download.
- `gradle/verification-metadata.xml` has the SHA-256 checksum of each artifact and the trusted PGP keys; `gradle/verification-keyring.keys` has the keys. The key servers did not give some of the signing keys, so the artifacts of those keys are checked by checksum only. `build-logic/gradle/` has the same files for the build of `build-logic` alone (`./gradlew -p build-logic test`).
- After an approved dependency change, update the metadata in two steps, because `--write-verification-metadata` in the root build does not record the artifacts that the included build `build-logic` resolves:
  1. `./gradlew -p build-logic -Ppact.detekt=true --write-verification-metadata pgp,sha256 --export-keys build`
  2. `./gradlew -Ppact.detekt=true --write-verification-metadata pgp,sha256 --export-keys` with the Gradle tasks that `python3 tools/check.py --area android --slow --list` prints, then copy the new entries of `build-logic/gradle/verification-metadata.xml` into `gradle/verification-metadata.xml`.

  `-Ppact.detekt=true` makes Gradle resolve the detekt artifacts too. Gradle writes `"/>` and `"` in the XML declaration; the committed root file uses ` />` and `'`, so change the root file back to that form before you review the diff.

  Delete the `verification-keyring.gpg` files (the build reads the armored `.keys` files) and review the diff.

  CI runs on Linux. Its Gradle home is empty when no cache entry exists. A local run does not record two kinds of entries that CI needs: the Linux variant of a platform-specific artifact (for example `aapt2-<version>-linux.jar`, where macOS resolves the `osx` variant), and the metadata of a version that conflict resolution replaces, when the local Gradle home already has it in its cache. Add such an entry with the SHA-256 of the file from its repository, and let CI confirm it.
