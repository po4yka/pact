<!-- SPDX-License-Identifier: MPL-2.0 -->

# Checks on simulators and emulators

- **Date:** 21 December 2026
- **Commit:** `7cacf259`
- **Status:** partly complete. The pairing checks and the iPhone Duo checks are complete within the limits below. The performance was not measured, because the host was not quiet.
- **Limit:** no physical phone was used. These results do not replace the [device test plan](../DEVICE-TEST-PLAN.md).

## Environment

| Item | Value |
| --- | --- |
| iOS | iPhone 17 Pro simulator, iOS 27.2 (24B8117), Xcode 27.3 (27C47), Debug build with the trial framework |
| iPhone Duo | iPhone Duo simulator, iOS 27.3 (24C64), the same Debug build. The runtimes iOS 27.0 and iOS 27.2 refuse this device type |
| Android | Pixel 10 emulator, API 37, 16 KB pages, Google APIs, emulator 37.2.13, Debug build |
| Host | 14 CPU cores, with other builds at the same time |

## Method

**Android.** The trial needs a screen lock, and this check entered no PIN. A temporary instrumented test, which is not in the repository, replaced the session holder of the application. It used software keys, a memory store, and no lock. It also removed the screenshot protection. The screens, the camera, the QR decoder, and the Rust core were the code of the commit. A second engine in the same process was the other phone.

The QR data crossed between the two engines only as pictures:

- From Android: screenshots of the animated code, read with the Apple Vision framework on the Mac.
- To Android: QR pictures on the wall of the virtual scene of the emulator, read by the camera of the application.

**iOS.** The class `TrialPairingUITests` ran on the simulator: 6 of 7 tests passed. The full pairing at the largest text size was also done by hand. An in-process peer was the other phone. The simulator has no camera, so the peer gave its QR texts directly.

## Pairing results

| Case | Android | iOS |
| --- | --- | --- |
| Start and show the code | Pass | Pass |
| Scan an animated code of 17 parts | Pass, about 12 s with the live camera | Not run: no camera. The texts of the peer were used |
| Compare codes 1 and 2 | Pass. All 16 rows of code 1 and the first 12 rows of code 2 were checked against the other engine | Pass |
| Confirm and see the contact | Pass. The inbox shows the new device | Pass in English, in Russian, and in the dark appearance. At the largest text size, the test failed (S4). By hand, the pairing continued to the step "Waiting for completion" |
| Cancel at the decision | Pass. The second comparison returns | Pass |
| Different codes | Pass. Nothing is saved | Pass |
| Show my code from the scan step | Pass | Pass |
| Camera denied | Pass. After a grant in Settings, the camera starts without a new pairing | Pass. The step offers the settings. The return with a grant was not run |
| Close at the start, back at the scan | Pass. The session locks | Not run |
| Rotation at the comparison | Pass. The row marks stay | Not run |

The core tests for the QR codec, with the shared vectors in `crates/pact-trial/vectors/`, passed: 26 passed and 1 ignored.

In the second exchange, the scan stopped at 2 of 4 parts while a chair of the virtual scene covered the lower edge of the code. The scan finished in 2 s after the code moved up. This is a fault of the test scene, not of the application.

## Pairing between iOS and Android

| Direction | Result |
| --- | --- |
| iOS code to the Android camera, exchange 1 | Pass. The Android camera read the offer from pictures of the iOS screen and opened the comparison |
| Android code to an Apple decoder | Pass. Apple Vision read the code from the Android screen, and the core accepted the message. This is not the scanner of the iOS application |
| Android code to the camera of the iOS application | **Not proven.** The iOS Simulator has no camera |
| Equal comparison codes on an iOS phone and an Android phone | **Not proven.** The iOS application could not receive the Android offer |
| Exchange 2 and a saved contact between the platforms | **Not proven.** It needs the two items above |

## iPhone Duo

The application ran with the test core and test data. "Large" is the largest accessibility text size (AX XXXL). The half-open posture had a hinge angle of 130 degrees.

| Screen | Closed | Half open | Open |
| --- | --- | --- | --- |
| Vault, setup not complete | Light; dark in Russian | Light; dark in Russian | Light; dark, Russian, large |
| Requests, list | Light; dark, Russian, large | Light | Light |
| Requests, review of a request | Dark in Russian | Dark in Russian | Dark in Russian |
| Requests, payment form | Light | Light | Light |
| Pairing, show the code | Light in Russian; dark, Russian, large | Light in Russian; dark, Russian, large | Not run |
| Pairing, comparison | Light in Russian; dark, Russian, large | Light in Russian; dark, Russian, large | Light in Russian |
| Contacts, with the practice of the codes | Light; dark in Russian | Light | Dark, Russian, large |
| Practice, read a reply | Light | Light | Not run |
| Settings | Light; dark in Russian; dark, Russian, large | Light | Dark, Russian, large |

A cell gives the variants that were checked. The other variants were not run. The vault with contents, the list of saved contacts, and the scan step were not checked on the iPhone Duo.

| Question | Result |
| --- | --- |
| Black bars | None. The application fills the two screens |
| Clipped text | None. At the largest text size, the text wraps and each code row stays on one line |
| Controls on the fold | In the half-open posture, the pairing QR code is on the fold (S6). Wide buttons and rows also cross the fold. The system moves the payment sheet to the left of the fold |
| State after a change of posture | The selected tab, the pairing step, the row marks, the open request, and the practice example stay. The payment draft (S5) and the scroll position (S7) do not stay |

## Performance

**Not measured.** The host was never quiet. From 09:40 to 10:17, 78 samples of the one-minute load average were between 151 and 1000 on 14 CPU cores. A run in these conditions measures the host, not the application. Thus no run was started, and this report gives no number.

| Target of [PERFORMANCE.md](../PERFORMANCE.md) | State |
| --- | --- |
| Android, `frameDurationCpuMs` P95 of 8.3 ms or less at 120 Hz | **Not proven.** It needs a physical phone |
| iOS, hitch count of 0 on a ProMotion display | **Not proven.** It needs a physical phone. A simulator records no hitch value |

On a quiet host, an emulator or a simulator can only compare two variants or find a large regression. The benchmark APKs of this commit build. The vault journey also needs a screen lock on Android, and it skips on the iOS Simulator.

## Defects

Severity: 0 cosmetic, 1 minor, 2 a design rule is broken or a user can miss a step, 3 a user can take a wrong decision, 4 a task is blocked.

| ID | Severity | Platform | Defect | Location |
| --- | --- | --- | --- | --- |
| S1 | 1 | Android | After "The codes are different", the button "Start again" does not start a pairing. It opens the locked contacts, and the user must unlock and select "Pair with a contact" again. On iOS, the button returns to the start step | `apps/android/feature/request/src/main/kotlin/dev/po4yka/pact/feature/request/PairingModel.kt:269` |
| S2 | 0 | Android | The camera preview is at the left edge of the page. The QR code of the show step is in the center | `apps/android/feature/request/src/main/kotlin/dev/po4yka/pact/feature/request/PairingScan.kt:181` |
| S3 | 1 | iOS | If the camera is allowed but the system scanner is not supported, the scan step shows a black area and no message. Found in the code, not seen on a device | `apps/ios/Pact/PairingCamera.swift:30` |
| S4 | 1 | iOS test | `testTheFullPairingWithTheInProcessPeer` fails at the largest text size on an iPhone 17 Pro. It waits for "Add contact" and does not scroll. The button is below the visible area, and the list creates it only after a scroll. The application is correct | `apps/ios/PactUITests/TrialPairingUITests.swift:217` |
| S5 | 2 | iOS, iPhone Duo | The payment form loses its contents when the user opens the phone. Enter an amount with the phone closed, then open the phone: the form stays, but the field is empty, and no message shows. This occurred in 3 of 3 runs. When the user closes the phone, the contents stay (2 of 2 runs). The cause is not known. The draft is view state of the sheet | `apps/ios/Packages/PactRequests/Sources/PactRequests/PaymentForm.swift:49`, shown from `InboxScreen.swift:115` |
| S6 | 1 | iOS, iPhone Duo | In the half-open posture, the pairing QR code is in the center of the page and the fold crosses it. The effect on a scan is not known: a simulator cannot show a bent code to a camera | `apps/ios/Packages/PactRequests/Sources/PactRequests/PairingQrImage.swift:155` |
| S7 | 1 | iOS, iPhone Duo | The scroll position changes when the user opens the phone. The review of a request goes back to the top. The comparison went from row 1 to row 5 at the largest text size, so the user can lose the current row. Each was seen one time | `apps/ios/Packages/PactRequests/Sources/PactRequests/ReviewScreen.swift`, `PairingScreen.swift` |
| S8 | 0 | iOS, iPhone Duo | With the phone closed, in Russian, at the largest text size, the text of the empty request list fills the screen. The button "Pair with a contact" is fully below it, and nothing shows that the page continues | `apps/ios/Packages/PactRequests/Sources/PactRequests/InboxScreen.swift:68` |

S5 is the only defect of severity 2. No defect of severity 3 or 4 was found in the parts that were checked.
