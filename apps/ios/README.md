<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact for iOS

For a first exchange, see the [user guide](../../docs/USER-GUIDE.md). Check the [build comparison](../../docs/IMPLEMENTATION-STATUS.md) before you use the [device test plan](../../docs/DEVICE-TEST-PLAN.md). The [Stage B contact check](Exchange/README.md) uses a separate development project.

The native iOS app uses SwiftUI and calls the Rust core through UniFFI. `docs/PLATFORM-STACK.md` §4 selects each framework, tool, and version. The minimum system is iOS 26.0. CI uses Xcode 27.2 with the iOS 27 SDK. `python3 tools/check.py --area ios --slow --list` prints the commands to build, test, and format.

The app, share extension, Swift packages and both Rust slices use the same minimum version. Keep the Secure Enclave, Keychain and Enhanced Security settings on both systems. A device that cannot use the required keys cannot sign. The [device test plan](../../docs/DEVICE-TEST-PLAN.md) covers hardware and system updates.

## Select a build

Run the script from the repository root before you open the project. Both commands write to the same `PactCoreRust.xcframework` in `Packages/PactCoreFFI/Artifacts`. Run the command for the build that you need.

| Build | Command | Requests and contacts |
| --- | --- | --- |
| Release | `tools/packaging/build-xcframework.sh` | Local practice and payment preview. No signed exchange. |
| Debug with the trial | `tools/packaging/build-xcframework.sh --trial` | Saved contacts and requests, pairing, transfers and recovery. Use test data only. |

After a trial, rebuild the framework without `--trial` before a release build. Keep the two phones on the same trial version. An older build can reject an updated journal or archive.

A Debug build has the icon `AppIconDebug`. A Release build has `AppIcon`. For a beta or a release candidate, add `PACT_ICON_VARIANT=Beta` or `PACT_ICON_VARIANT=RC`:

```bash
xcodebuild archive -project apps/ios/Pact.xcodeproj -scheme Pact -destination 'generic/platform=iOS' -archivePath apps/ios/build/Pact-RC.xcarchive PACT_ICON_VARIANT=RC
```

Do not submit an archive with a beta or RC icon to the App Store. The icon is part of the binary, so make a new archive without `PACT_ICON_VARIANT`.

Each build for an iPhone needs a development profile for its bundle ID with the App Group `group.dev.po4yka.pact`, Data Protection and Enhanced Security. [ADR-055](../../docs/adr/0055-ios-boot-identifier.md) gives the use of the group. The [share extension](../../docs/adr/0056-ios-share-extension.md) of a Debug build needs its own profile for `dev.po4yka.pact.share` with the App Group and Enhanced Security. Xcode makes the profiles when you add `-allowProvisioningUpdates`.

## Open the app

Pact checks the local store without an authentication prompt. An empty store starts the welcome guide. Select **Go to vault** to continue to setup. An existing vault opens the entry screen. If the check fails, select **Check again**. Pact offers **Create vault** only for an empty store. If iOS kept the keys of a deleted vault, Pact shows **Vault unavailable**. Select **Delete old keys** and confirm. Then you can create a new vault. You cannot recover the earlier vault.

The system tab bar and toolbar use Liquid Glass. When you leave **Vault**, Pact locks it and clears the draft name. In the vault, select a row to see its details. The list stays next to the details in a wide window. A key check or a key change keeps the draft. In **Settings**, you can turn off haptic feedback until you restart Pact.

The welcome guide opens exercises in each [language of the application](../../docs/DESIGN.md#61-languages-and-formats). In a release build, use **Examples** and **Codes**. In a trial build, use **Requests** and **Contacts** to work with paired phones. Try to distinguish a signed refusal from an invalid reply. Compare pairs of short codes and find the different row. These exercises do not send data, sign decisions, or create a trusted contact.

Open **Settings** → **How Pact works** to replay the example. Start either exercise from **Settings**. **Finish practice** returns there even after a switch between exercises. In the trial, use **Open contacts** or **Open requests** to continue to the corresponding protected area. These actions do not unlock it.

The [local journal](../../docs/USER-GUIDE.md#local-journal-and-diagnostics) is available in both builds. Preparation upgrades the vault to format 3. The trial directory uses separate storage. Open **Settings** → **Diagnostics** to inspect the build report before sharing it.

Select **Settings** → **About Pact** to see how Pact uses each profile.

## Structure

| Package or target | Content |
| --- | --- |
| `Pact` (application target) | `PactApp`, the composition root, and the top-level navigation. `Pact/` is a synchronized folder |
| `PactTests` | Tests that run inside the application, also the Keychain tests. `PACT_KEYCHAIN_PROMPT_TESTS=1` (as `TEST_RUNNER_PACT_KEYCHAIN_PROMPT_TESTS=1` for `xcodebuild`) also runs the tests that open an item |
| `PactUITests` | XCUITest coverage of navigation, practice, pairing, requests and accessibility. Test launch arguments select the scenario |
| `Packages/PactCoreFFI` | The binary target `PactCoreRust`, generated UniFFI targets `PactCoreBindings` and `PactTrialBindings`, and the hand-written Swift wrapper. The trial bindings require Debug and the trial framework |
| `Packages/PactPlatform` | The native adapters: `KeychainSecureStorage`, the Keychain prompts, the boot clock and the vault directory. The Keychain tests are in `PactTests`, because the Keychain needs a host application |
| `Packages/PactVault` | The local vault screen and its session model. Vault actions use the Rust controller and the device Keychain |
| `PactShare` | The share extension of the Debug configuration. It gives one encrypted capsule to Pact through the App Group ([ADR-056](../../docs/adr/0056-ios-share-extension.md)). The module `PactHandover` of `Packages/PactRequests` has the shared code |
| `Packages/PactRequests` | Practice payment preview, contact directory, pairing, review, results, transfers, alerts, device changes and recovery |
| `Packages/PactDesign` | The fixed status colors, the shared components, the presentation of the trust states with its String Catalog (`Localizable.xcstrings`), the privacy cover, which hides the content when the scene is not active or when the screen is captured, and the modifier of a sensitive text field, which closes the keyboard under the same conditions |
| `Packages/PactAbout` | The views and the models that show the version of the Rust core and its cryptographic profiles |

The project uses no project generator. `Pact.xcodeproj` is a plain Xcode project.

## Language settings

- Swift 6 language mode with complete strict concurrency checking, and approachable concurrency in each target.
- The default actor isolation is `MainActor` in the application target, `PactDesign`, `PactAbout`, `PactRequests`, and `PactVault`. It is `nonisolated` in `PactCoreFFI` and `PactPlatform`.

## Tests

`apps/ios/test.sh` runs the application plan and then the package plan. `docs/PLATFORM-STACK.md` §4.9 selects the tools.

The `PactPackages.xcworkspace` workspace has one shared scheme for the six local packages. Each package keeps its own test bundle and its snapshot files. When you add a test target, include it in the workspace scheme and `PactPackages.xctestplan`. Update the workspace lock file with the package lock files when a dependency changes.

To reproduce the three test configurations and the UI test variants, run these commands from the repository root. Keep the trial framework in place for all four runs.

```bash
tools/packaging/build-xcframework.sh --trial
export PACT_IOS_DESTINATION='platform=iOS Simulator,name=iPhone 18 Pro Max,OS=27.2'
apps/ios/test.sh
apps/ios/test.sh variants
apps/ios/sanitize.sh address
apps/ios/sanitize.sh thread
python3 tools/ios_results.py compare
```

For the minimum system, use the same trial framework and an iPhone 17 Pro simulator. Run the following command with an installed iOS 26.0 runtime and device.

```bash
PACT_IOS_DESTINATION='platform=iOS Simulator,name=iPhone 17 Pro,OS=26.0' apps/ios/test.sh compatibility
```

The [compatibility plan](compatibility-tests.json) runs the application tests, the core, platform and handover bundles, the decision and restored review suites, and UI tests for launch, pairing, refusal, the confirmation delay and cancellation. An empty list selects the entire bundle. The UI tests check the running app on iOS 26. The full snapshot suite uses the iOS 27 reference device. The separate VoiceOver plan requires iOS 27 or later.

Each configuration has a separate build directory. `test-workspace.py` copies the shared scheme and the selected configuration of the plan into that directory. It keeps the original test targets, options, and package versions. This prevents Xcode from compiling other sanitizer variants in the same job.

CI selects one simulator by ID. It downloads the dependencies and calls `build-for-testing` for the plans of the job before it boots that simulator. Each `test-without-building` command uses the corresponding new `.xctestrun` file. In CI, a failed UI test runs one more time. A failed test of `PactTests` or of the package plan does not run again. `tools/ios_results.py` accepts a UI test that passes on the retry, and lists it in the job summary and in `retried-<mode>-<plan>.json` (see `docs/STATIC-ANALYSIS.md` §7). The job summary shows build time, simulator startup time, test time and counts. For XCUITest it also shows the total and maximum time from application launch to the next test action. This interval includes automation setup.

- **UI tests.** The vault navigation test uses the normal composition. The About tests launch the application with `-PactUITestFakeCore` and open **Settings** → **About Pact**. The composition root (`Pact/AppComposition.swift`) then uses `UITestFakeCore`, which returns one fixed description. Only a debug build compiles the fake core, so a release build ignores the argument (`docs/INVARIANTS.md`, invariant 10). The tests check the navigation from About to a profile and back, the accessibility audit of Xcode (`performAccessibilityAudit()`), and the text that VoiceOver reads (`XCUIVoiceOverService`). CI does not run the VoiceOver tests: on the GitHub runner, VoiceOver refuses each navigation command. `Pact.xctestplan` skips them, and `apps/ios/voiceover.sh` runs them with `PactVoiceOver.xctestplan`. Run the script on a Mac after a change of the UI. The automatic accessibility audit checks the vault, the list and a profile without exceptions.
- **Snapshot tests.** `Packages/PactAbout/Tests/PactAboutTests/ScreenSnapshotTests.swift` compares the About and Profile screens with the images in `__Snapshots__/ScreenSnapshotTests/`: the light and dark appearances and the accessibility text size AX2, on the iPhone 18 Pro Max screen. The images are correct only on the simulator of CI: the iPhone 18 Pro Max with iOS 27.2. `test.sh` names no iOS version, so set the simulator before a local run: `PACT_IOS_DESTINATION='platform=iOS Simulator,name=iPhone 18 Pro Max,OS=27.2' apps/ios/test.sh`. Each image shows one screen at the specified text size. `Packages/PactDesign/Tests/PactDesignTests/ComponentSnapshotTests.swift` does the same for the shared components (the status views, the fact list, the terms rows, and the contact header) with the trust states of `TrustStatePresentation` and the sample data of `PreviewSamples.swift`. `PactVaultTests/VaultAccessTests.swift` checks the actions to create a vault, continue setup and unlock a vault. The package `swift-snapshot-testing` is in the test targets only.
- **Approval confirmation on iOS 27.0.** The simulator renders the light navigation bar differently. Only the four English and Russian light snapshots of the confirmation sheet use the `ios27_0` images on that runtime. The tests use the same precision for the entire screen on both runtimes. CI uses the original iOS 27.2 references.
- **Record the snapshots again** after an intended change of the UI. Run the tests of the package with the record mode `all`, which writes each image again. The tests that record an image fail; run them again without the record mode, and review each new image before you commit it:

  ```bash
  cd apps/ios/Packages/PactAbout
  TEST_RUNNER_SNAPSHOT_TESTING_RECORD=all xcodebuild test -scheme PactAbout \
      -destination 'platform=iOS Simulator,name=iPhone 18 Pro Max,OS=27.2'
  ```

  For the components, run the same command in `apps/ios/Packages/PactDesign` with `-scheme PactDesign`. For the vault, use `apps/ios/Packages/PactVault` with `-scheme PactVault`. `xcodebuild` gives a variable with the prefix `TEST_RUNNER_` to the test process without the prefix. When a snapshot test of the package plan fails, `test.sh` keeps the new image in `build/TestResults/<mode>/Snapshots/<test class>/`, and CI adds this folder to the artifact `ios-failed-results-<job>-<attempt>`. Only these CI images are correct references for iOS 27.2. Compare each image with its old reference before you commit it.

## Scripts

Select the [framework for the build](#select-a-build) before running the scripts. Use `--trial` for the Debug test and sanitizer plans. A build without that flag replaces the framework and excludes the trial tests. Scripts that use a simulator accept `PACT_IOS_DESTINATION`.

The [CI framework and lint jobs](../../.github/workflows/ios.yml) and [local slow checks](../../tools/check.py) check the unsigned Release app twice. The first build uses the release framework. The second uses the trial framework to test the exclusion of trial symbols from the executable. Both checks inspect the contents of the app bundle. To check the normal Release configuration, run both commands below from the repository root. They replace the trial framework and build an unsigned app for a generic device.

```bash
tools/packaging/build-xcframework.sh
apps/ios/check-enhanced-security.sh
```

Build the trial framework again before you return to the trial tests.

- `test.sh app` runs the application and UI tests. `test.sh packages` runs all package tests in one plan. Without an argument, the script runs both. `test.sh variants` runs only the UI test variants (see `tools/ios_results.py` below). It writes the result bundles under `build/TestResults/<mode>` and prints the failure texts from each failed bundle.
- `sanitize.sh address|thread` runs both plans under the selected sanitizer. The Rust static library is not instrumented. Results go to `build/TestResults/address` or `build/TestResults/thread`.
- `tools/ios_results.py` checks the configuration and the test bundles in each result. Its `compare` command requires the same test identifiers and skip results in all configurations, except for the tests in `ui-test-variants.json`. Only `test.sh variants` runs these tests, in the Default configuration and in separate CI jobs (`ios-variants-1` and `ios-variants-2`). `test-workspace.py` selects only these tests for that mode and adds them to the skipped tests of each other mode. Each test in the file repeats the screens of a test that all configurations run, in another language, appearance or text size. Other tests in the file test the audit helper of the UI tests with the audit probe screen (`Pact/UITestAuditProbe.swift`), which only a debug build has. Thus the sanitizer jobs still run all application code, except the audit probe screen. CI runs `ios-variants`, `ios-asan` and `ios-tsan` each night on `main` and on a manual run. Of these test jobs, a pull request and a push to `main` run only `ios-default`, `ios-stage` and `ios-lint`. CI runs each UI mode as two jobs: set `PACT_IOS_TEST_PART` to `1` or `2` to run one part locally. To run all jobs for a branch, use `gh workflow run ios.yml --ref <branch>`.
- Add a test to `ui-test-variants.json` only if the rule above is true. The separate jobs make the other test jobs shorter. CI stops a test job after 120 minutes. `compare` fails when the variants mode did not pass each test of the file, ran another test, or when another mode also ran a test of the file.
- When a test job fails, CI keeps its result bundles and the crash reports of the application (`crash-reports.sh`) for 3 days in the artifact `ios-failed-results-<job>-<attempt>`.
- `format.sh --check` (the default) fails when a source is not formatted. `format.sh --write` formats the sources. The generated UniFFI file is not formatted.
- `build-icons.sh` draws the debug, beta and RC icons from `Pact/AppIcon.icon` with [blueprint](https://github.com/Mustafa-s-projects/blueprint). It needs blueprint 1.5.0: `brew install mustafanatur/tap/blueprint`. Run it after each change of the artwork, and commit the result. The build does not run it. The script puts the groups of the mark into one group, because Xcode accepts at most four groups and the mark, the badge and the paper have five. It draws the icons in sequence, because parallel runs of blueprint can fill a layer with white and report no error.
- `lint.sh` runs SwiftLint 0.65.1 with the command plugin of the package `Tools/`. `analyze.sh` runs the analyzer rules of SwiftLint on the compiler log of a clean build for the simulator.
- `check-enhanced-security.sh` runs `tools/check_enhanced_security.py` (the entitlements and the build settings of Debug and Release: enforced memory tagging, no soft mode). Then it builds Release for a generic iOS device without signing, to show that the application links with the Rust XCFramework, and it checks that the executable has only the arm64 slice.
- `voiceover.sh` runs the VoiceOver UI tests (see "Tests").
- `crash-reports.sh` copies the crash reports of the application and of the UI test runner from the last four hours to `build/TestResults/CrashReports`. CI uses it after a failed test job.
- `performance.sh` runs the optional motion performance UI tests with the test plan `PactPerformance` (`docs/PERFORMANCE.md`). The `Pact` test plan skips them.

## Rules

- A view shows the immutable values of `PactCoreFFI`. It takes no protocol or trust decision (`docs/INVARIANTS.md`, invariant 1).
- Keep imports of `PactCoreBindings` and `PactTrialBindings` inside the `PactCoreFFI` package. The app and feature packages use the wrapper.
- A route contains only opaque identifiers, and the application stores no navigation path (`docs/PLATFORM-STACK.md` §4.5).
- The application targets iPhone only at this time. `docs/PLATFORM-STACK.md` §4.5 requires a `NavigationSplitView` root on iPad, and the phone uses a tab for each flow. Add iPad to `TARGETED_DEVICE_FAMILY` together with the split-view root.
- A service with a protocol type goes into the environment through an `@Entry` key. Its default value fails closed (`docs/PLATFORM-STACK.md` §4.6).

## Contact and request builds

### Candidate device identity and journal

The debug build with the trial XCFramework uses separate approval and management key pairs. Both pairs require Secure Enclave support and user presence for signing. The passcode-bound, device-only Keychain stores their wrapped handles. A device without these capabilities cannot sign.

The trial journal uses a separate Keychain service for a device-only wrapping key. The Keychain requires user presence to open the key before the exchange starts. Locking the exchange discards the key. On the first authenticated open of a previous trial journal, Pact checks its file before it wraps the existing key and file number in one Keychain update.

The trial journal uses two files with Complete protection in the private vault directory. Both files are excluded from backup. Each update compares the previous state, writes a new AES-GCM ciphertext to the inactive file, synchronizes it, then replaces the Keychain item with the wrapped new key and file number. The app is the only writer. A missing file, a wrong key or a lost Keychain item with existing files stops the operation. A restore of both files and the Keychain to an earlier state is outside this check.

### Payment requests in trial builds

Enter an amount in major units, the currency code, the payee, the account and the purpose. The core validates the input and shows the exact terms before signing. The contact can approve or decline the claim that they asked for the transfer. Pact does not send money.

### Saved requests in trial builds

Open **Contacts** or **Requests**, select **Unlock contacts and requests** and authenticate. Pair in person, then select the device to resume a request, review, or reply. The Back button returns to the list. The core allows an open operation for each contact. Cancellation affects this device only. Open **Contact details and history** and select **Block this device** to block that device locally. Check the fingerprint before confirming. The device moves to **Blocked devices** in **Contacts**. That row shows the number of devices and opens the list. To delete a saved device, select **Remove from this phone**. See [Remove or unblock a device](../../docs/USER-GUIDE.md#remove-or-unblock-a-device).

In **Contacts**, select **Add a contact remotely** or **Review received file**. Use one private chat for files and a different, previously verified chat for both Pact codes. The steps include instructions for Signal, Telegram secret chats and iMessage. You can also ask a mutual in-person contact to act as a witness. To resume, unlock Contacts and select **Continue exchange**. Before you close the exchange, check that both people received the signed confirmations. Only contact checks are available until you pair in person. See [Remote contacts](../../docs/adr/0046-remote-contacts.md) for both roles and recovery.

After pairing, open **Contacts** → **Prepare a revocation code** and create a signed revocation for your own device. Save it separately. The screen keeps the code until you lock Pact. After that, sign again to get the code. A holder can distribute it to contacts after you lose this device. Each contact must verify the code or file on their phone. The app does not send it automatically. Use test data only.

### Display and text size checks

- In a compact window, check the first code pair at the largest Dynamic Type size. In a contact row, check that the source of the device name, the name and the fingerprint wrap in full, and that no group of four characters breaks.
- On iPhone Duo, check the outer screen, a partial fold and the open display. When the system reports a vertical division with enough space on both sides, keep the QR code on one panel and the instructions on the other. While reading a request or comparing codes, check that the same row stays visible after a resize. Repeat the display change while editing a payment and a remote check. Verify that the values survive a display change. The archive key field has a separate lifetime in its sheet.
- Inspect the complete amount and currency in both decision buttons and on the confirmation sheet. Scroll to the last action before checking for clipping. Compare the actual image with the accessibility audit.

See [practice tests](PactUITests/PracticeUITests.swift), [saved contacts](PactUITests/SavedPairingUITests.swift), [request audits](PactUITests/RequestFlowAuditUITests.swift) and the [device plan](../../docs/DEVICE-TEST-PLAN.md#device-and-release-checks).

### Files and nearby transfers in trial builds

On the send screen, share a `.pact` attachment or save it in Files. The same options are available for a signed revocation. A revocation is public. Keep it safe. Open a file in Pact from the system menu or the saved directory. For a request or reply, Pact finds the saved contact by the [route of the capsule](../../docs/adr/0051-delivery-hints.md) and shows it. Check the contact, then start the verification. The paste button of the directory does the same for a copied message. **Contacts** → **Check a revocation code** takes a pasted revocation code or a `.pact` file and shows the reason below the paste button if the check fails. Its row is there when the directory has a saved device. A signed revocation needs separate confirmation. Pact finds the affected device from the signed event. Opening a file alone cannot unlock the journal, approve a request or apply a revocation.

For a request or answer, select **Show QR codes** on the send screen. On the other phone, select the sending device in **Requests**. Use **Scan the reply QR code** for an outstanding request or **Scan the request QR code** for a new request. Keep the camera on the animation until the scan finishes. Use **Restart scan** to clear partial data. Verify the displayed terms or result. A scan cannot approve a request.

For Bluetooth, keep both apps in the foreground. Select **Send via Bluetooth** on one phone and **Receive via Bluetooth** on the other. In **Contacts**, it is under **Receive a request or an answer**. On Android, show the code and scan it on the iPhone. Between iPhones, either phone can show the code. Only let the other phone scan it. The code identifies a temporary service and protects the transfer. It does not pair devices. After the transfer, verify the file as usual. A timeout or background entry stops the transfer. Start again with a new code.

### Deferred requests and device changes in trial builds

In **Requests**, select a saved contact. Use the [24-hour option](../../docs/USER-GUIDE.md#send-a-question-and-check-the-answer) for a contact check or a payment question. Family and device proposals keep the five-minute deadline.

In **Contacts**, open **Manage devices and recovery**. Select **Introduce a linked phone** to [introduce one contact](../../docs/USER-GUIDE.md#introduce-one-contact-to-the-linked-phone). Select **Change receive key** to [change a receive key](../../docs/USER-GUIDE.md#change-a-receive-key) for one contact. In **Trust circle**, include only people who know one another. A member can ask for a signed revocation or forward one. Delivery is manual.

After a restore, open **Contacts** → **Manage devices and recovery** → **Recovered data**. If the archive includes the old device card, follow [Replace a lost phone](../../docs/USER-GUIDE.md#replace-a-lost-phone) to check the separate revocation file before you share it. Pair again in person.

Open **Manage devices and recovery** → **Change receive key** to change the receive key for all contacts. Finish outstanding requests first. A planned change cannot start until each incoming key challenge has its proof. Select **Change key for all contacts**, then select each waiting phone. Exchange an offer, challenge and proof. Send the proof even if the contact leaves the waiting list. New contacts also need the current key. The previous generation can remain available for less than 24 hours on the same boot. **Stop previous keys now** stops old traffic immediately and requires a new exchange with each contact.

### Second device and archive in trial builds

1. Pair your two phones in person. Open **Manage devices and recovery** → **Link my devices** and select your other phone by fingerprint.
2. On the new phone, create a proof and send the `.pactdevice` file to your primary phone.
3. On the primary phone, open the proof. Check the selected device and sign the link. Send the signed link back.
4. On the new phone, select **Open a signed link**. Verify both device names and IDs before you accept. Another contact can also verify it after separate pairings with both phones. The primary phone can sign changes to the permissions of the linked phone. Each phone keeps its own keys.

Open **Manage devices and recovery** → **Trust history and permissions**. On the primary phone, select **Contact checks only**, **Allow requests on existing pairings** or **Revoke linked phone**. Verify the affected phone before you sign. Revocation is permanent. On the primary phone, open a version to share its signed file. Send it only to contacts who know both devices. Both linked phones can share version 2. Other contacts can inspect the history but cannot export it.

On each receiving phone, accept the signed link (version 2) first. Use **Open a trust update** for subsequent files. Check the IDs, version and proposed change before you apply it. Ask for any missing version. Filling a gap can activate later updates already on the phone. Stop if Pact reports a conflict or possible rollback. Local history cannot establish that all changes have arrived.

After pairing, open **Manage devices and recovery** → **Create encrypted archive** and confirm export. Write down the key before you close the screen. Save the `.pactarchive` file separately. Anyone with both items can read the archived history. The file does not contain the key.

On a new installation, open **Manage devices and recovery** → **Restore archive** before pairing. Select the file, enter its key and confirm restore. Pact creates a new identity. The screen then shows the recovered records and any replacement steps. To see them later, open **Recovered data**. The restored contact descriptions and history are read-only and unverified. You can delete them or apply the old haptics setting until restart. Pair each contact again to exchange requests.

### Paper emergency copy in the trial

After pairing, open **Contacts** → **Prepare a revocation code** and create a signed revocation. Select **Save printable emergency copy**. Anyone with the PDF or printed pages can distribute the revocation. Use a private printer and keep the pages separate from the archive and its key.

To check the printout, unlock **Contacts** and select **Manage devices and recovery** → **Scan emergency copy**. This also works before pairing on a new phone. Scan all codes from one set and compare the verified ID with the printed ID. The screen with the revocation code also shows the ID, and you can copy it there. Close the result after the check. Only after loss, select **Share recovered revocation** to distribute the signed file. Each recipient must verify and apply it.

### Release builds

In **Examples**, select **Draft** to check a local draft. The release core checks the profile status and formats sample terms without creating a signing operation. A release build does not include the trial exchange, its journal adapter or its signing keys. The saved inbox uses a separate service interface. It requires a release implementation and admitted profiles before it can serve a production request.

### Request notifications in the trial

Open the saved directory. Select **Manage devices and recovery** → **Notifications**, then **Allow request notifications**. The system permission controls local alerts. Change it in **Open notification settings**. A new request that passes verification and commits to the journal can show one fixed alert. A reply, failed import, restored session or repeat review does not send an alert. The alert contains no contact, terms, identifier of the request, badge or decision action. Opening it follows the usual app access checks. The exchange works without notification permission.

On the same screen, **Show requests awaiting review on the app icon** is off by default. When enabled, the badge shows the number of incoming requests that still need review. The journal lock clears it and ends the opt-in. The **Prepare request** shortcut opens the Requests tab in the trial. It passes no contact or terms and cannot bypass the journal lock.

### Action proposals in the trial

Open a saved contact and select **Ask for approval**. Use test data only.

- For a family action, the requester will pick up a child or hand over keys. Enter the name of the child or the person who will receive the keys, the place and the UTC date and time. Use the 24-hour format `YYYY-MM-DD HH:MM`. The proposal time does not extend the five-minute window for an answer.
- For a device proposal, select an active paired device. Compare the full device and key bundle fingerprints with an independent source. A signed answer to a proposal gives consent or declines it. To change trust, use the separate device link or revocation procedure.

Review the recipient and all terms before you sign. On the other phone, check the requester, action and exact terms before you answer. Open completed history to see the decision. After the retention period, the entry keeps its request type without the full terms.

### Optional iCloud trial

The normal build uses no iCloud entitlement. To build the [optional trial](../../docs/adr/0044-request-alerts.md), use the trial XCFramework and a development profile for `dev.po4yka.pact` with push notifications and the CloudKit container `iCloud.dev.po4yka.pact`. The development public database needs a `PactAlert` record type with one queryable string field named `tag`. Allow authenticated creation, public read and deletion by the creator. Do not provision a production database for this trial.

From `apps/ios`, build the app for a provisioned device with `xcodebuild -project Pact.xcodeproj -scheme Pact -configuration Debug -destination 'generic/platform=iOS' CODE_SIGN_ENTITLEMENTS='$(ENTITLEMENTS_$(TARGET_NAME))' ENTITLEMENTS_PactShare=PactShare/PactShare.entitlements ENTITLEMENTS_Pact=Trial-Cloud.entitlements build`. A command-line setting applies to each target, so the command names the entitlements of the share extension too. In the unlocked directory, open **Notifications** → **iCloud alerts between iPhones**. Follow the instructions on both devices. To stop, turn off each enabled direction on both phones. Keep the original iCloud account available until removal succeeds.

### Optional caller advice trial

The [Trust Insights research note](../../docs/research/2026-12-26-trust-insights.md) gives the limits of this trial. On iOS 26 Pact does not request permission or an evaluation. All approval checks still apply. The trial needs the trial XCFramework, a provisioned iPhone with iOS 27 or later and a team in the Apple Developer Program. From `apps/ios`, run `xcodebuild -project Pact.xcodeproj -scheme Pact -configuration Debug -destination 'generic/platform=iOS' CODE_SIGN_ENTITLEMENTS='$(ENTITLEMENTS_$(TARGET_NAME))' ENTITLEMENTS_PactShare=PactShare/PactShare.entitlements ENTITLEMENTS_Pact=Trial-Insights.entitlements build`. On the iPhone, open **Settings** → **Privacy & Security** → **Impersonation Risk Detection** and turn on **Share with App Developers**. Then open the requests of Pact and answer the system question.

Pact asks for a level only when you review a payment claim that you can approve. For `medium` or `high`, the review and the confirmation show advice. Approval and decline work as before. A development build gets sandbox answers. The simulator gets no answer. This build has no iCloud alerts, because the two trials use different entitlement files.
