<!-- SPDX-License-Identifier: MPL-2.0 -->

# Physical device test plan

Use this plan to collect evidence for [release readiness](RELEASE-READINESS.md). It contains no test results. Check the [implementation status](IMPLEMENTATION-STATUS.md) before you select the build. A host test with software keys, a simulator test or an emulator test cannot establish a hardware property.

## Prepare the run

1. Use dedicated test phones, test accounts and invented data. Use the same source revision on all phones. Keep a screen lock on each phone. Use a separate test installation for a restore, a credential removal or a storage fault. Do not downgrade an installation with trial data.
2. Record the build and roles before each run. Use an iPhone with iOS 27 or later and a phone with Android 17 (API 37) or later. For a two-party trial, send from iOS to Android, then from Android to iOS. Return the reply in each run. Repeat the carrier tests with two iPhones and with two Android phones. Record each direction separately.
3. For three-phone tests, use a primary phone (D1), a second phone (D2) and a contact (C). Repeat with the platforms of D2 and C reversed. For a replacement, use a fresh installation. Do not reuse a pairing from another test application.
4. Start with the normal build settings. Follow the [iOS](../apps/ios/README.md) and [Android](../apps/android/README.md) instructions. For Release, install signed test copies. Use the normal iOS framework. The default Android Release APK is unsigned. Test offline first. Use a network only for a case that needs one. Record unavailable capabilities separately.

| Installation | What to test | Limit |
| --- | --- | --- |
| Main app, Release | Vault, local journal, diagnostics, practice and payment preview | Production exchange is closed under [ADR-040](adr/0040-release-payment-preview.md). |
| Main app, Debug with trial support | Persistent contacts, requests, recovery and device changes | Use the trial XCFramework on iOS. The [optional iCloud build](../apps/ios/README.md#optional-icloud-trial) needs separate provisioning. |
| Separate Stage B Exchange apps | Device compatibility and candidate protocol tests | Use the [Stage B setup](../tools/compatibility/approval-exchange/README.md) and a trusted USB host. Keep these files and results separate from the main app. |

## Device and release checks

| ID | Procedure | Expected result |
| --- | --- | --- |
| H1 | Create a test vault. Save a name, lock, unlock, change the data encryption key and restart. Repeat with cancellation and with a lock during an operation. | The same vault opens after authentication. A cancelled authorization releases no data. A failed open does not offer to replace an existing vault. |
| H2 | On Android run the [hardware KeyMint probe and manual vault check](ARCHITECTURE.md#1741-android-biometric-enrollment-and-the-vault-wrapping-key) on the same device and commit. | Both tests and the manual check pass with the original vault. Record the result in the architecture table. A skip is incomplete. See [issue 60](https://github.com/po4yka/pact/issues/60). |
| H3 | On iOS check Secure Enclave support and key access rules. On Android record the KeyMint version and security level. Test supported and unsupported configurations. Change biometric enrollment and the device credential. Test credential removal separately. | Record which keys remain available after each change. No operation bypasses its access rule. Unsupported hardware does not produce a claim of hardware protection. |
| H4 | With a sensitive field in focus on iOS, start recording or mirroring. Separately, switch apps. On Android, try a screenshot, recording and an application overlay. Check recent apps on both phones. | No sensitive content or keyboard appears in the app preview. On iOS, check the cover and keyboard dismissal after capture detection. Record any exposure before dismissal. [iOS cannot prevent screenshots](ARCHITECTURE.md#138-screen-and-background). Android hides the secure window in captures and excludes ordinary app overlays. |
| H4a | In the trial, review a request and open approval confirmation. Interrupt authorization with a lock. Resume. Repeat with VoiceOver or TalkBack, large text, English, Russian and Arabic or Hebrew. | No interrupted decision is committed or released. The user can read all terms and distinguish approval from refusal. |
| H5 | Run Release practice and preview. Enter valid test terms, edit them, then try an invalid amount. Try a trial file. | The preview clears on edit. Invalid terms cannot produce a preview. No signing operation, trusted contact or exchange results from any step. |
| H6 | In both builds unlock **Vault**. Record the data and recipient key generations. Under **Key for incoming requests**, select **Check recipient key storage**, then **Rotate recipient key**. Confirm, restart, unlock and check storage again. | The check alone changes neither generation. After rotation only the recipient generation advances. The new generation persists and the check succeeds. |
| H7 | Use a dedicated iPhone. Create a test vault, delete the app and install it again. Open **Vault**. Cancel **Delete old keys**, then confirm it and create a vault. Repeat the new installation on Android. | iOS states that it cannot find the earlier vault data. Cancellation deletes nothing. After the confirmation, a new vault opens. No earlier record appears. Android starts the first setup. |

### Interface and continuity checks

Run each applicable case in English and Russian. Repeat UI2 to UI4 in Arabic or Hebrew, and in one language with long words, for example German or Finnish. Record the text size, window size, orientation and screen reader state. Use the [evidence rules](#evidence-for-each-run). Keep capture protection enabled.

| ID | Procedure | Expected result |
| --- | --- | --- |
| UI1 | Start the guide on an empty store. Replay it from Settings. Pause, go back, switch exercises and finish. Repeat with reduced motion. | Navigation remains available. The exercise returns to its entry point. Practice creates no contact or request. Opening a trial area preserves its lock. |
| UI2 | Use the largest text size on iPhone Duo. Compare sample codes on the outer screen. On both platforms, make a wrong choice and try new codes. | The first pair fits on the outer screen. The result identifies the different row. Starting again clears the marks and the previous answer. |
| UI3 | Pair in person. On Duo repeat with the device closed, partially open and open. On Android change the window size during scanning. | The QR code and its white margin stay together. The scan action remains reachable. After pairing, read the new contact mark, the full device name label and fingerprint. |
| UI4 | Change the display while entering a payment or a remote check on Duo. In a separate run, review a payment with large text. On Android use 200% text and a narrow window. | The display change preserves input. The user can read the amount and currency and scroll to all terms. Approval requires a second review. Decline opens authorization directly. |
| UI5 | Resume an outgoing request and a signed reply. Send each again while permitted. Check the selected destination separately on a dedicated Android test phone without a screen lock. Do not remove the lock from a phone with saved data. | The action names the correct packet. A retry cannot extend the deadline. The lock screen heading matches the selected destination. |
| UI6 | On a separate vault, inspect format 2, cancel preparation, then confirm preparation and reopen. Preview a build report and cancel sharing. | Only confirmation upgrades the vault to format 3. Trial contacts do not appear. The report excludes vault contents and device check results. |
| UI7 | Set one phone to Arabic or Hebrew and the other phone to English. Pair, then send a payment claim. Change the language of the app in the system settings and open the request again. | The fingerprints, accounts and amounts have the same characters in the same order on both phones. The digits are 0 to 9. No screen mixes two languages of Pact text. |

### Android foldable phones

Use one book-style phone and one clamshell phone. Record the posture and the fold bounds that Android reports. Test the cover display when the device permits apps there. Repeat UI2 through UI5 with a flat display, a vertical fold and a horizontal fold. Check both reading directions, TalkBack and 200% text. Keep the evidence for the emulator and each phone separate.

| ID | Procedure | Expected result |
| --- | --- | --- |
| F1 | Open a journal contact and expand a record. Resize the window across 720 dp of content width in both directions. Repeat with a profile, a filtered contact list and a payment draft with the keyboard open. | The selection and expanded record survive a resize. The active field and submit action remain reachable. Selecting a contact for inspection does not change the request recipient. |
| F2 | Change posture during each of the five pairing codes, a packet transfer and Bluetooth setup. Rotate by 90 and 180 degrees. | The full white margin and preview stay on one side. The camera reads the other phone in each orientation. A paused transfer follows its cancellation rule. No part is accepted twice. |
| F3 | Move the fold during a comparison and during approval. Try the action immediately after the change. Repeat with two resumed windows. | The comparison marks remain. The terms and both actions are readable. The approval delay starts again. The shared session cannot start a prompt with two possible owners. |
| F4 | Resize without a stop. In separate runs close the device until the activity stops, turn off the screen and recreate the activity. | A resize alone keeps the task. A stop locks the vault and clears its draft. Screen off ends the trial. No interrupted decision is sent. |

Use the [platform matrix](ARCHITECTURE.md#174-device-tests) for the remaining device coverage. Record file protection and backup exclusions, reboot and restore, native page sizes, memory tagging and attestation separately. Mark a planned feature without an implementation as blocked. Keep [motion measurements](PERFORMANCE.md) separate from protocol results.

Use the [simulator follow-up](ROADMAP.md#follow-up-to-the-simulator-checks) for the original display and pairing cases. Test the archive key field separately. Do not include the key in the evidence.

## Stage B

| ID | Procedure | Expected result |
| --- | --- | --- |
| B1 | Run the [contact check](../tools/compatibility/approval-exchange/README.md#run-one-check) both ways. Compare both full fingerprints. Test approval, decline, a mismatch, a cancelled prompt, a lock and an expired reply in separate sessions. | Only a matching pair proceeds. Check both signatures per decision, the bound terms and timing. Record prompt count and duration on each phone. Lock ends the contact check session. |
| B2 | With a supported Android responder and iOS verifier, follow [Protected Confirmation](../tools/compatibility/approval-exchange/ATTESTATION.md). Repeat with unavailable or stale evidence. | Record the proof status. A failed required proof cannot yield a trusted decision. Record a run without enrollment separately. |
| B3 | Hold a signed reply on the host. Follow the [recipient key change](../tools/compatibility/approval-exchange/README.md#change-a-recipient-key). | The sender stops exports to the old route. A previously exported reply can pass only within its original deadline and the permitted overlap. |
| B4 | Run [admission](../tools/compatibility/approval-exchange/ADMISSION.md) with three installations. Restart before direct confirmation and resume. Run [quorum](../tools/compatibility/approval-exchange/QUORUM.md) separately with four participants. | D2 cannot send an ordinary request before direct confirmation. One vote cannot complete the two-vote change. A duplicate cannot count twice. Record these separate experiments independently of the main app. |
| B5 | On each phone, run the [signing and boot check](#signing-and-boot-check-b5): two ML-DSA-87 signatures of one message, a signature with a non-empty context, and the boot identifier before and after a restart. | Record whether the two signatures are different and valid in Rust, whether the provider accepts the context, and whether the identifier changes only at a restart. |

[ADR-049](adr/0049-protocol-freeze.md#results-of-b1-to-b4) has the results of B1 to B4 of 29 December 2026.

## Main app trial

Follow the [user guide](USER-GUIDE.md) for the normal path. Start each negative case from the last valid state or repeat setup with fresh test data. Check the displayed recipient, device fingerprint and terms before each signature. Verify the saved result after reopening the directory.

| ID | Procedure | Expected result |
| --- | --- | --- |
| P0.1 | [Pair in person](adr/0038-candidate-decisions-and-trial-path.md#pairing-sequence) with the five QR codes. Count the prompts and record the time. In separate runs: scan code 1 again in place of code 3, scan a code of a third phone, cancel a prompt, lock each phone after each code, and force-stop the application after each code. Then complete the pairing, send a check and restart on the same boot before signing. | The first phone has four prompts and then two. The other phone has six. A wrong code or a cancelled prompt shows the same step again. Each phone continues from its saved step after a lock or a restart. No phone shows a contact before the last message of the other phone is verified. The saved request keeps its original five-minute limit when boot evidence is available. A reboot closes it. |
| P0.1a | Pair with a contact again: one time as **A contact with the same phone**, one time as **A contact who has a new phone** with a fresh installation, and one time with the wrong answer. Close a pairing at each step before the end, and one time on the first phone while it shows code 5. | The same phone keeps one entry and its history. The replaced phone is blocked and the new phone is a new entry. A wrong answer stops at the first code or at the first confirmation, and changes no contact. A pairing that is closed before code 5 changes no contact. Code 5 is there again when the first phone opens the pairing again. |
| P0.2 | Send a payment claim. Compare currency, amount, account, payee and purpose. In separate runs approve, decline, cancel locally and deliver a late reply. Clear completed history and replay a request. | The signed decision matches the displayed terms. A refusal differs from an invalid reply. Cancellation and expiry prevent acceptance. Clearing history cannot enable a second decision. |
| P0.3 | Block one device locally. With fresh pairs, import a signed self-revocation. Cancel, then confirm. Test an unknown signer and a different paired signer while another contact is selected. | A local block affects only this installation. Cancellation and an unknown signer leave trust unchanged. A valid confirmed event blocks the matching device and closes its open operation, regardless of selection. |
| P0.4 | [Remove a saved device](adr/0050-remove-saved-devices.md) with an open request, then a blocked device. Try to pair before the other phone removes its record. Remove it there and pair again. Import an old packet. Try to remove a linked device and a device with a signed revocation. | Removal deletes the requests and the history of that device on one phone only. Pairing fails until both phones remove the record. The old packet does not open. Pact refuses to remove the linked device and the revoked device. |
| P1.1 | [Link D1 and D2](adr/0041-verified-device-links.md). Exchange the proof and signed event. Restart and deliver it again. Select a wrong phone in a separate run. | The saved association survives restart. A repeat creates no new link. A wrong proof fails. Each phone retains its own keys and permissions. |
| P1.2 | Transfer a check and reply by text and by [file or Bluetooth LE](adr/0042-offline-carriers.md). Try a public revocation by file and Bluetooth. For a mixed pair, show the Bluetooth code on Android and scan on iOS. | The decoded content agrees across carriers. Delivery alone cannot approve or revoke. A duplicate request over a second carrier gives no second authorization. |
| P1.3 | Try a truncated file and mixed pairing QR streams. Test Bluetooth with denied access, the wrong direction, two nearby invitations, the minimum MTU, a disconnect, a damaged final frame, a timeout, screen lock and background entry. | No partial or wrong packet is accepted. Neither phone advertises in the background. A new radio attempt uses a fresh invitation. A later valid packet can still pass. |
| P1.4 | [Export and restore](adr/0043-trial-data-recovery.md) across platforms. Try a wrong key, truncated archive, lock and full storage. Reopen after each attempt. | Import is complete or makes no change. Compare history, names, fingerprints and settings. No old key, live request or trusted route transfers. |
| P1.5 | [Paste and open a message](adr/0051-delivery-hints.md) with no contact selected and with the wrong contact selected. With no contact selected, also use a message from an unknown sender. Also share the text to Pact. On an iPhone, then open Pact, lock it while the message waits, and open it again. Repeat while a receive key change pauses the contact. | Pact shows the matching contact and states that it has not verified the sender. On an iPhone, the message still waits after the lock. It checks the message only after the user starts the check. An unknown sender gives no check. A paused contact gives the reason. The note in the shared text contains no names, terms or deadline. |
| P2.1 | Send each [family action and device proposal](../protocol/schemas/approval-request.md#action-approval). Check the subject, place and UTC minute or the target ID and bundle. Decline and approve in separate runs. | Consent matches one proposal. It does not change device trust or perform an external action. |
| P2.2 | Test [local alerts](adr/0044-request-alerts.md) with permission denied and granted. Tap a notice while locked. Import a reply, a duplicate and a damaged request. | Exchange works without permission. Only a newly saved incoming request can raise a local alert. The notice reveals no terms. Opening it preserves the lock checks. |
| P2.3 | On two provisioned iPhones with different iCloud test accounts, have the receiver enable alerts and the sender scan the code. Test the reverse direction before and after separate opt-in. Inspect public fields. Test delivery in English and Russian, delay, lock and tag rotation. | Each direction requires consent. Only the tag is an application field. No push imports a capsule. Record delivery separately from cleanup. |
| P2.3a | Switch accounts. Test revocation and failed subscription removal followed by restart. Restore the original account. Exchange files offline with alerts off. | The new account cannot use the previous settings. Check cleanup retries under the original account. Exchange still works offline. |

### P3 device changes

Use [ADR-045](adr/0045-device-continuity.md) for the packet order and limits. Repeat with restart, wrong files, lock during authorization and interrupted writes. For storage faults use the [interruption points](ARCHITECTURE.md#173-fault-injection). Reopen after an uncertain write. Check for a committed result before any retry. No partial state can authorize a new decision.

| ID | Procedure | Expected result |
| --- | --- | --- |
| P3.1 | Choose 24 hours for a saved check and a payment. Test delayed delivery, reboot before expiry, a UTC reading more than one minute before the last one and delivery at the deadline in separate runs. | The remaining time cannot increase. The result shows the delay and clock dependence. Backward UTC or expiry closes the request. Actions and device proposals stay interactive. |
| P3.2 | Pair D1 in person with C and separately with D2. Link D1 and D2. Refuse disclosure, then retry with consent. Lose the last file and retry before and after expiry. After success, exchange a request between C and D2. | Refusal stops disclosure. After expiry, fresh consent and challenges are required. Check the introduction in the request review and result. Neither side can use that link as an in-person pairing for a new introduction. |
| P3.3 | On each phone, add the other participant and the subject to the local circle. Ask for a missing event and relay a signed self-revocation. Repeat after member removal and with duplicate evidence. | A report alone cannot clear a block. Applying a verified event needs a separate decision. Missing membership blocks exchange. A repeat has no second effect. |
| P3.4 | Have A send a request to B. Export B's reply and hold it outside the app. Have A send a key change offer to B. Return the challenge. Pause before proof and test a different contact. Complete the exchange, then deliver the reply to A. | B stops exports to the previous route. The unconfirmed route blocks new requests only for that contact. A can accept the saved reply for its pending request within the original deadline and overlap. |
| P3.4a | In a separate run, hold a request from B to A before A sends the offer. Deliver it to A for the first time after the change. Repeat both cases with a deferred request after reboot, after a second rotation by A and at expiry, in separate runs. | A can review a delayed request on the previous route. Both cases require the same boot, less than 24 hours since activation and an unexpired request. The second activation ends the first overlap. |
| P3.5 | Restore on a fresh phone. Compare the old and new IDs. Try the wrong self-revocation, then the correct separate file. Pair again. | The wrong file fails. The new phone cannot use the lost phone's permissions. Each contact must apply the old revocation separately. An empty replacement list proves no delivery. |

### P4 trust and recovery

Use [ADR-052](adr/0052-trust-and-offline-recovery.md) and the [user guide](USER-GUIDE.md). Test each negative case separately. Use only dedicated test identities for permanent revocation. Record the two platform directions independently.

| ID | Procedure | Expected result |
| --- | --- | --- |
| P4.1 | Pair D1, D2 and C. Accept the signed link on D2 and C. Deliver version 4 to C before version 3. Restart, supply 3 and replay 3. In an isolated test use two conflicting signed branches. | C shows the gap and pauses affected requests. The preview of 3 shows the saved successor. Applying 3 also checks the saved successor. Opening a paused contact must not lock the directory. An old event cannot replace a newer state. A fork remains visible after restart. |
| P4.2 | On D1 restrict D2 to checks. Apply on D2 and C. Try a payment and a contact check. Block D2 locally on D1, then sign a permanent revocation and apply it on C. | A payment cannot proceed under the restriction. Only D1 can sign the change. C closes open operations with D2. D1 can still share the saved event. C cannot export the saved link or change. D2 can export only the link. |
| P4.3 | Check refusal during an incoming challenge. Complete the challenge. Stage a change with one contact offline. Confirm with the other. Restart, confirm the late contact and add another contact. Repeat after a second change, reboot and emergency closure. | Each route needs proof. After a planned change, resume a pending request. Accept a delayed reply by QR and by file in separate runs. Test cancellation. A prior request cannot be exported again. Enforce the original deadline and the common cutoff. No old application route works after emergency closure. |
| P4.4 | Print on a trusted printer. Scan on a fresh installation. Mix pages, omit one code and retry with the complete original. Compare the device ID and test the exported file with an existing contact. | No incomplete or mixed data yields a new verified event. Scanning changes no trust. Only the pinned device can be revoked after confirmation. Remove the test copies. |
| P4.5 | Check directory labels for in-person, introduced and remote contacts. Open the shortcut while locked. Test the count off, on, after a reply, on expiry and on lock. Check notification denial, a dismissed alert and launcher behavior. | No shortcut signs or selects a contact. Only incoming reviews contribute to the count. Record number, dot or no badge. Verify that the option resets on lock. |
| P4.6 | Send a payment and a signed refusal by animated QR. Repeat with camera denial, interrupted and repeated frames, the wrong message type and replay by file. | A wrong frame cannot change the decoded message. Restarting the scanner clears the partial set. The reply matches the terms and a replay gives no second decision. |

## Signing and boot check (B5)

This check answers three questions about each phone. Does the hardware sign with the hedged or the deterministic variant of ML-DSA-87? Does the provider accept a non-empty context? Does the boot identifier change only at a restart? The answers can change [decision 2 of ADR-049](adr/0049-protocol-freeze.md#decisions) and the [hybrid signature and freshness rows](ARCHITECTURE.md#19-decisions-to-finalize-before-production), so run the check before the protocol freeze. A simulator or an emulator is not a result. [ADR-049](adr/0049-protocol-freeze.md#results-of-b5) has the results of 28 December 2026. The check makes its own ML-DSA-87 key in the hardware of the phone, with no access rule for the user, so no prompt appears. It does not read or change the vault or the keys of Pact.

### Run the check on an iPhone

The check is the test [SigningBehaviorCheck](../apps/ios/PactTests/SigningBehaviorCheck.swift). Turn on Developer Mode and set a passcode. Do the build steps of the [biometric key check](#iphone-with-face-id). One build serves both checks. Then run this command from the repository root for each case, with the phone unlocked:

```bash
TEST_RUNNER_PACT_SIGNING_CHECK=1 xcodebuild test-without-building -project apps/ios/Pact.xcodeproj -scheme Pact -destination 'platform=iOS,id=DEVICE_ID' -derivedDataPath apps/ios/build/biometric-check -only-testing:PactTests/SigningBehaviorCheck -only-test-configuration Default -parallel-testing-enabled NO > apps/ios/build/b5.log
```

```bash
cargo run --release --locked --manifest-path tools/compatibility/signature-backends/Cargo.toml -- apps/ios/build/b5.log
```

### Run the check on an Android phone

The check is the test [SigningBehaviorCheckDeviceTest](../apps/android/core/platform/src/androidTest/kotlin/dev/po4yka/pact/core/platform/SigningBehaviorCheckDeviceTest.kt). The Gradle connected tests leave it out. Use Android 17 or later with USB debugging and a screen lock. ML-DSA-87 in hardware needs KeyMint 5: `adb shell pm list features | grep hardware_keystore` must show 500 or more. Without it, the test fails at the key generation, and the case is **Blocked**. Build and install the test package as for the [biometric key check](#android-phone). One package serves both checks. Then run this command from the repository root for each case, with the phone unlocked:

```bash
adb shell am instrument -w -e class dev.po4yka.pact.core.platform.SigningBehaviorCheckDeviceTest dev.po4yka.pact.core.platform.test/androidx.test.runner.AndroidJUnitRunner > apps/android/core/platform/build/b5.log
```

```bash
cargo run --release --locked --manifest-path tools/compatibility/signature-backends/Cargo.toml -- apps/android/core/platform/build/b5.log
```

### Cases and results

Run the cases in this order on each phone. The second command verifies the signatures in Rust and shows the `PACT-CHECK` lines. Write down the `boot` line of each case, because the next run replaces the log.

| Case | Before the run | Expected |
| --- | --- | --- |
| B5.1 | None | Rust accepts signatures 1 and 2. The `boot` line has an identifier. Record the other lines |
| B5.2 | Lock the phone for at least 10 minutes. Set the clock one hour forward by hand, then set it back to automatic. | The same identifier. The seconds increase by the real time since B5.1 |
| B5.3 | Restart the phone | A different identifier. The seconds start again |
| B5.4 | Turn the phone off, then on | An identifier different from B5.1 and B5.3 |

| Line | Meaning |
| --- | --- |
| `two signatures differ: true` | The provider does not use the deterministic variant. This does not show the quality of its random values |
| `two signatures differ: false` | The provider signs deterministically. The owner decides the reaction ([CRYPTOGRAPHY.md §3.4](CRYPTOGRAPHY.md#34-ml-dsa-role-and-use)) |
| `context: REFUSED` or `context: FAILED` | The provider does not sign with a context. The empty context of decision 2 stays |
| `context: ACCEPTED`, and Rust shows `wrong []` | The provider signs with the context. Decision 2 can stay |
| `context: ACCEPTED`, and Rust shows `wrong [3]` | The provider ignores the context. The empty context of decision 2 stays |
| `boot: not available` | Fail. The time limit of an interactive request needs this identifier |

One Rust backend has no function for a context and shows signature 3 as `unsupported`. The Android SDK has no parameter class for an ML-DSA context, so the check tries `EdDSAParameterSpec`, its only class with a context.

Record one line for each case with the [table below](#evidence-for-each-run). For the boot identifier, record only **same** or **different**. Then delete both logs.

## Biometric key check (ADR-054, check 1)

This check answers one question: does a key that works only with the current biometric set stop after a change of that set? The answer can change what ADR-054 (optional biometric approval key) offers on an iPhone with Face ID, so run it before the protocol freeze. It has no result until a person runs it on phones. A simulator or an emulator is not a result. The [first results](adr/0054-biometric-approval-key.md#results-of-check-1) are of an iPhone with Face ID, 29 December 2026. The check makes its own test keys: a P-256 key and an ML-DSA-87 key in the hardware of each phone. It does not read or change the vault or the keys of Pact.

Use dedicated test phones. A change of the biometric set can make other applications on the phone ask you to sign in again. A second person (B) helps the owner of the phone (A). Get the consent of B, and remove the face of B after the run.

### iPhone with Face ID

The check is the test [BiometricKeyCheck](../apps/ios/PactTests/BiometricKeyCheck.swift). Turn on Developer Mode, set a passcode and set up Face ID for A only. If the phone has an alternate appearance, select **Reset Face ID** in **Settings** → **Face ID & Passcode**, then set up A again. Build the framework and the test once, from the repository root. `DEVICE_ID` is the identifier that the second command shows. If the third command fails to sign, open the project in Xcode and run the application on the phone once, then repeat it.

```bash
tools/packaging/build-xcframework.sh
```

```bash
xcrun xctrace list devices
```

```bash
xcodebuild build-for-testing -project apps/ios/Pact.xcodeproj -scheme Pact -destination 'platform=iOS,id=DEVICE_ID' -derivedDataPath apps/ios/build/biometric-check -only-test-configuration Default
```

For each case, run this command with `make`, `sign` or `delete` as the value. Keep the phone unlocked. The test prints lines that start with `PACT-CHECK`. Do not delete the application between the cases, because that deletes the keys.

```bash
TEST_RUNNER_PACT_BIOMETRIC_CHECK=make xcodebuild test-without-building -project apps/ios/Pact.xcodeproj -scheme Pact -destination 'platform=iOS,id=DEVICE_ID' -derivedDataPath apps/ios/build/biometric-check -only-testing:PactTests/BiometricKeyCheck -only-test-configuration Default -parallel-testing-enabled NO
```

Keep the last two options. Without the first one, the test runs once for each configuration of the test plan, so `make` makes the keys three times. Without the second one, the `PACT-CHECK` lines can be missing from the output.

| Case | Change before the run | Value | Face at each prompt | Expected |
| --- | --- | --- | --- | --- |
| I1 | None | `make` | A | Both keys are made and both sign |
| I2 | Add B with **Set Up an Alternate Appearance**. Make sure that B can unlock the phone. | `sign` | B only. A does not look at the phone. | Both fail, as on iOS 27.2.1. This case decides the option. |
| I3 | None | `sign` | A | Record |
| I4 | Run `make` again, because the keys of I1 do not sign after I2. Then **Reset Face ID**. Do not set it up. | `sign` | No prompt is expected | Both fail |
| I5 | Set up Face ID for A again | `sign` | A | Both fail |

On an iPhone with Face ID, to add a biometric is to add an alternate appearance. iOS cannot remove one face: **Reset Face ID** [removes each of them](https://support.apple.com/guide/personal-safety/ips037f76104/web), so I4 is the removal of all and I5 is the new enrollment.

Read the result of I2 as follows:

| B signs | `domain state` or `evaluatedPolicyDomainState` shows `CHANGED since make` | Meaning |
| --- | --- | --- |
| No | Either | The key stops at an alternate appearance |
| Yes | Yes | Pact can see the change and stop the use of the key itself |
| Yes | No | ADR-054 says: do not offer the option on an iPhone with Face ID |

If no second person is available, A can scan the own face again as the alternate appearance. If both keys then fail without a prompt, B is not necessary. If a key signs, repeat I2 with B.

For a system update, reset Face ID, set up A only and run `make` before the update. Run `sign` after the update and record both keys and each domain state line: Apple says that the value can change between major versions without a change of the biometrics. Then run I1 to I5 again on the new version. If no update is available, record **Not run**.

After the run, use the value `delete`, reset Face ID and set up A again.

### Android phone

The check is the test [BiometricKeyCheckDeviceTest](../apps/android/core/platform/src/androidTest/kotlin/dev/po4yka/pact/core/platform/BiometricKeyCheckDeviceTest.kt). The Gradle connected tests leave it out. Use Android 17 or later with USB debugging, a screen lock PIN and exactly one enrolled biometric: the fingerprint of A. Build and install the test package once:

```bash
cd apps/android && ./gradlew :core:platform:assembleDebugAndroidTest
```

```bash
adb install -r -t apps/android/core/platform/build/outputs/apk/androidTest/debug/platform-debug-androidTest.apk
```

For each case, run this command with `make`, `sign` or `delete` as the value of `pactPhase`. Keep the phone unlocked. Do not install the package again or run connected tests between the cases, because an uninstall deletes the keys.

```bash
adb shell am instrument -w -e class dev.po4yka.pact.core.platform.BiometricKeyCheckDeviceTest -e pactPhase make dev.po4yka.pact.core.platform.test/androidx.test.runner.AndroidJUnitRunner
```

| Case | Change before the run | Value | Finger at each prompt | Expected |
| --- | --- | --- | --- | --- |
| A1 | None | `make` | A | Both keys are made and both sign. Each `make` line shows security level 1 (TEE) or 2 (StrongBox), authentication types 2, `invalidated by enrollment true`, `enforced by hardware true` and validity 0 or -1 |
| A2 | Add a second fingerprint | `sign` | No prompt is expected | Both fail with `KeyPermanentlyInvalidatedException` |
| A3 | Delete the second fingerprint | `sign` | No prompt is expected | Both still fail |
| A4 | Add the second fingerprint, then run `make`. Then delete only the second fingerprint. | `sign` | A | Record. A removal of one of several is not a documented cause, so a signature is expected |
| A5 | Delete each enrolled biometric. Keep the PIN. | `sign` | No prompt is expected | Both fail |
| A6 | Enroll the fingerprint of A again | `sign` | A | Both fail |

If the phone has a face unlock of Class 3, also run `make`, enroll a face and run `sign`. For a system update, keep only the fingerprint of A and run `make` before the update. Run `sign` after the update, then run A1 to A6 again. If no update is available, record **Not run**. After the run, use the value `delete`, then run `adb uninstall dev.po4yka.pact.core.platform.test`.

### What to record

Record one line for each case with the [table below](#evidence-for-each-run). Add the face or finger at the prompt (A, B or none), if a prompt appeared, and the `PACT-CHECK` lines of both keys, with the full text of each error. On iOS, add both domain state lines. A refusal of the ML-DSA-87 key at `make` is a result: record it. The check is complete when each case of both phones has a result, also after a system update.

## Call check delivery time

ADR-053 (candidate) proposes the type `call_check`: "are you in this call with me now?". The request must reach the other phone, and the signed answer must come back, while the request is open. This procedure measures that time. No build has `call_check`. Use the interactive **contact check** of the trial build as the substitute. It has the same two signatures from each phone, the same five-minute limit and the same carriers. It has no `channel` field and no question about a call on the review screen.

Read the [decision rule](#decision-rule) before the first counted run. Do not change the procedure or the rule after that run.

The five minutes start when the requester taps **Send a contact check**, before the system prompts and before the signature. Thus this plan measures from the tap (A0). It also gives the time from the signature (A1).

### Set up the call check runs

1. Use two people and two phones: one iPhone and one Android phone. The owner is one of the people. The requester sends the check, and the responder answers it. Do each direction: the iPhone asks the Android phone, and the Android phone asks the iPhone. A run with one person on both phones does not count.
2. Install the main app, Debug with trial support, from one commit on both phones. Set the date and time to automatic. Use invented data. [Pair in person](USER-GUIDE.md#pair-two-phones-in-person) one time.
3. Select one messenger that the two people know. Make a test chat between the two phones. Keep notifications on and Do Not Disturb off.
4. Turn mobile data on and Wi-Fi off on both phones.
5. Call from the requester phone to the responder phone with a cellular voice call. If a phone has no SIM, use a voice call of the messenger for all runs, and record that the result applies to this kind of call only.
6. Put the two people in different rooms, so that they hear each other only through the call. The runs with Bluetooth and QR codes are the exception: the two people sit together.
7. Point one camera at each phone. Use any third device that records video. The video is the clock. Do not use screen recording: Pact locks on iPhone and hides its screen on Android.
8. On each phone, send a contact check, remove Pact from the recent apps and open Pact again. The request must still be open. If it is closed, stop, record the defect and do not start the counted runs ([ADR-039](adr/0039-persistent-requests.md)).
9. Do one practice run for each carrier in each direction. Do not count it.

### Carriers and conditions

| Case | Carrier | Send | Receive |
| --- | --- | --- | --- |
| CC1 | Text in the messenger | iPhone: **Send as text**. Android: **Share text**. Select the test chat | Copy the whole message, open **Requests** and unlock the saved contacts. iPhone: select **Receive a request or an answer** and use the paste button. Android: select **Paste from a message**. On Android, you can instead share the message to Pact and select **Open shared data**: select one of the two paths before the first counted run |
| CC2 | `.pact` file in the messenger | **Share a .pact file**. Select the test chat | Open the file from the messenger with Pact |
| CC3 | Bluetooth LE | [Bluetooth transfer](USER-GUIDE.md#transfer-a-request-or-reply): the Android phone shows the code and the iPhone scans it | Keep Pact open on both phones |
| CC4 | QR codes | iPhone: **Show QR codes**. Android: **Show QR code** | Scan the request or the reply QR code |

After you paste text or open a file, select **Check message** when Pact asks. No other carrier exists in the trial. An iCloud alert carries no request and no reply.

Each run is in one of two positions. **Ear:** each person holds the phone at the ear when they do not operate it. **Speaker:** each person uses the speaker and can operate the phone while they talk.

| Case | Positions | Directions | Counted runs |
| --- | --- | --- | --- |
| CC1 | 5 at the ear and 5 on the speaker in each direction | Both | 20 |
| CC2 | 5 at the ear and 5 on the speaker in each direction | Both | 20 |
| CC3 | 3 at the ear in each direction, in one room, during the call | Both | 6, for reference only |
| CC4 | 3 at the ear in each direction, in one room, during the call | Both | 6, for reference only |

### Do one run

1. Start with both phones locked and Pact removed from the recent apps. Start both cameras.
2. The requester calls. The responder answers and does not unlock the phone. Both take the position of the run.
3. The requester unlocks the phone, opens Pact, opens **Contacts**, unlocks the saved contacts and selects **Open requests** on the card of the other phone.
4. The requester taps **Send a contact check**, completes the system prompts and sends the request with the carrier of the run. Do not select the 24-hour check.
5. The requester says "I sent you a check in Pact" and nothing more about the steps. For CC1 and CC2, the requester then removes Pact from the recent apps.
6. The responder gets the message, brings it into Pact, checks the sender, approves, confirms and completes the system prompts. The responder sends the answer with the same carrier. The requester does not help.
7. The requester brings the answer into Pact, and unlocks the phone and the saved contacts when Pact asks. Wait until the result, an error or the end of the request.
8. Stop the cameras and end the call. If the request is still open, cancel it.

### What to read on the video

| Point | Video | What you see |
| --- | --- | --- |
| A0 | Requester | The tap on **Send a contact check** |
| A1 | Requester | The screen **Send the request** appears: the request is signed |
| A2 | Requester | The message shows as sent in the messenger |
| B1 | Responder | The question "The device above asks for a contact check" appears |
| B2 | Responder | The screen **Answer signed** appears |
| B3 | Responder | The answer shows as sent in the messenger |
| A4 | Requester | The result appears with "The device answered the contact check" |

For CC3 and CC4, read A0, A1, B1, B2 and A4 only. Calculate T = A4 − A0 (the time against the limit), A4 − A1 (the time from the signature) and P = (A1 − A0) + (B2 − B1) (the time of the signing and review steps, which no carrier removes). Each difference uses one video, so the cameras need no common clock.

The trial build cannot show T or A4 − A1. The countdown of an open request shows whole minutes, and the history shows the creation time to the minute. The result of an interactive request shows no delay, because Rust gives the delay for a deferred request only (`freshness` in `crates/pact-protocol/src/outcome.rs`). The smallest change that shows T is to give this delay for an interactive request too, without a change of its status, and to show it on the result screen of both apps. That time starts at A0. Pact keeps no time of the signature, so A1 comes from the video. This plan does not need that change.

### Record the runs

Record one time: date and commit, both phone models and OS versions, the network type that each phone shows, the messenger and its version, the kind of call and the number of system prompts on each phone. Then record one line for each counted run.

| Run | Case | Direction | Position | A1 − A0 | A2 − A1 | B2 − B1 | B3 − B2 | A4 − A1 | T | P | Result and first unexpected step |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |

The videos show fingerprints, QR codes and request data. Keep them out of the repository and out of issues. Delete them after you read the times.

### Decision rule

A run **succeeds** when the requester sees "The device answered the contact check" and T is 240 s or less. Each other end is a **miss**: a slower result, an expired request, a refused message, an error, a crash, or a lock that ends the attempt. Repeat a run only if the call dropped before A0 or a camera did not record. Do not remove a run for a different reason.

Apply the first row that matches.

| Outcome of the 40 counted runs of CC1 and CC2 | Decision |
| --- | --- |
| A counted run is missing | No result. The measurement does not permit `call_check` |
| All 20 runs of CC1 succeed, or all 20 runs of CC2 succeed | Pass. The measurement permits `call_check` with the five-minute limit and the carrier that passed |
| Not a pass, and the median P of the 40 runs is less than 120 s | Not a pass. The time goes mostly outside the signing and review steps. The owner selects a faster carrier, and the freeze waits for it, or starts with `payment_opinion` |
| Not a pass, and the median P of the 40 runs is 120 s or more | Not a pass. Start with `payment_opinion`. A faster carrier alone is not likely to change the result |

The limit of 300 s is the lifetime of an interactive request in Rust. The other numbers are choices of this plan, and no measurement supports them. On 26 December 2026 the owner accepted 240 s and 20 runs for each carrier.

- **240 s** keeps 60 s in reserve for a first use, surprise and a worse network.
- **20 runs for each carrier.** When 20 of 20 succeed, at least 86 of 100 runs of the same kind would succeed, with 95% confidence. The runs use the same two people and phones and are not independent, so the real share can be lower. One miss fails the carrier.
- **One carrier for both directions.** The two people need one method that works for each of them.
- **CC3 and CC4 do not count.** They need the two phones in one place, where no call check is necessary. Their times show the exchange when delivery takes almost no time.
- **120 s** is half of 240 s: the other half remains for delivery and for the steps around it.

A pass is necessary and not sufficient. The two people practise, and the responder expects a check. This plan does not measure a video call, a remote contact, two phones of one platform or a first use. A pass is no evidence for these.

## Commitment text in messengers

The [remote pairing](../protocol/schemas/remote-pairing.md#the-text-in-messengers) sends a text of 175 characters through a chat. The source code of Signal and Telegram shows no rule that changes it, and iMessage has no public source. This test checks it in real chats. It needs two people with accounts and no Pact build. The texts are public test values, and they pair nothing.

Use Signal and Telegram in both directions between an Android phone and an iPhone, and iMessage between two Apple devices. For Telegram, use a secret chat. Copy and paste each text. Do not type it.

1. Send text A alone.
2. Send text B in one message with a note: first `My code for Pact:`, then a new line, then the text, then a new line and a name.
3. Send text C alone. It has the earlier form, and it shows that the test can find a change. Telegram for Android must remove four `_` from it.
4. The other person copies each complete message with the copy action of the messenger, and brings it to a computer through a different carrier, for example the shared clipboard of Apple devices or a file.
5. On the computer, compare the copied text. For text A, the command prints 1 for a pass and 0 for a change. Use the other text for B and C.

```sh
pbpaste | tr -s '[:space:]' '\n' | grep -cxF 'pactpair1:QQAQKWBAEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQVQQF6HM6VYXJDRWSFDXQPXX76LOW2K6NDUOZL5DH7BL5MCT62ORJZRKHZKYYQ2ARXTJ4FJDH3PT4WYU34ROENU4A4STFKXH7KVPSUATWBS'
```

Text A:

```text
pactpair1:QQAQKWBAEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQVQQF6HM6VYXJDRWSFDXQPXX76LOW2K6NDUOZL5DH7BL5MCT62ORJZRKHZKYYQ2ARXTJ4FJDH3PT4WYU34ROENU4A4STFKXH7KVPSUATWBS
```

Text B:

```text
pactpair1:QQAQMWBAEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQSCIJBEEQVQQGSMVGT5KAMT26VOGOQAS6KBEIP75BV7NLHXGNCXCB77YUVRL4FAW5KGKRMVYBUZLRXZU6UFZLFS53A3T6FDMZEXEK36AGGHAFVACHQS
```

Text C:

```text
pactpair1:hAEGWCBWx-rgkzp6Rx-oi0VWGbMtT0eZ38uJ71doQ6kwutm-_lhAt_3MK-dq__5fuT0zqqj_zss9Ydz9yEL58KpZz03IwcZsE5DDEbBpMLF2azfrVhbd__QRAevA8cKSfpds-nBo5w
```

The test passes if A and B do not change in each messenger and in each direction. If Telegram for Android does not change text C, the result is **Blocked**, because the test did not show that it can find a change. Record the messenger, its version and the system of the sender and of the receiver. If A or B changes, the format needs a new decision before the freeze.

## Evidence for each run

Record one line per case, direction and variant. Use **Pass**, **Fail**, **Blocked** or **Not run**. For a failure, give the first unexpected step and a link to the issue. For a blocked case, give the missing prerequisite. Preserve the previous result when you retest.

| Date and commit | Build and case | Roles, models, OS and hardware level | Direction and carrier | Expected and observed behavior | Result and evidence reference |
| --- | --- | --- | --- | --- | --- |

Use role labels in place of account names or device identifiers. Keep credentials, keys, biometric data, fingerprints, tags, QR images, files, request terms and raw logs out of the report. Store any required restricted evidence separately. After the run, remove test subscriptions and temporary files. Confirm cleanup of test enrollment changes.
