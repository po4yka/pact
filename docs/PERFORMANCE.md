<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: Motion Performance

- **Document version:** 0.2
- **Initial measurement plan:** 18 December 2026
- **Status:** Device benchmarks are optional.
- **Scope:** Motion in the Android and iOS applications, including the practice screens.

## 1. Motion acceptance

Physical devices and frame timing reports are optional for motion acceptance. Use the automated tests, screenshots, Android emulator, and iOS Simulator to check the behavior in [DESIGN.md](DESIGN.md). Check the layout, interaction, accessibility, and behavior when motion is off. A missing device or timing result does not block motion acceptance. The separate [device test plan](DEVICE-TEST-PLAN.md) covers hardware authorization and interoperation between phones. Motion benchmarks cannot replace those checks.

### Optional device benchmarks

Use the following targets to investigate performance on a physical device. The targets do not determine motion acceptance. Emulator and simulator timing depends on the host computer. Do not report it as phone performance.

| Platform | Metric | Diagnostic target |
|---|---|---|
| Android | `frameDurationCpuMs`, P95, of each journey | 8.3 ms or less, on a device at 120 Hz |
| iOS | Hitch count of each journey | 0, on a device with ProMotion (120 Hz) |

One frame at 120 Hz takes about 8.3 ms (1000 ms / 120). Compare each journey with the target only under the conditions in §2.1 or §3.1. If a metric is missing, record it as unmeasured.

## 2. Optional Android benchmarks

The module `apps/android/benchmark` has the Macrobenchmark tests. The class `MotionBenchmark` measures each journey with `FrameTimingMetric`, in 10 iterations:

| Test | Journey |
|---|---|
| `aboutDiscDragAndRelease` | On About, two fast drags of the seal, then two taps. The release spring uses the drag velocity. |
| `vaultEntry` | On the Welcome lesson, tap "Go to vault". The vault seal plays its entrance on the screen that creates the vault. The measure block also contains the exit of the lesson and the entrance of the navigation bar. Each iteration starts a new process in the setup block, because the seal plays the entrance once for each vault view model. |
| `profileOpenAndPredictiveBack` | On About, open the "Digital signatures" profile, then close it with a back swipe from the left edge. |
| `predictiveBackFromAbout` | On About, go back to Settings with a back swipe from the left edge. |
| `tabSwitches` | Select Examples, Codes, Settings, and Vault in the navigation bar. |
| `codeComparison` | In Codes, choose "All rows match", read the result, and select "New codes". |
| `replyPractice` | In Examples, choose "Request declined" for all five examples and start again. |

### Android selector compatibility

The table gives the intended journeys as of [#218](https://github.com/po4yka/pact/pull/218). The [benchmark variant](../apps/android/app/build.gradle.kts) uses the [release policy](../apps/android/app/src/release/kotlin/dev/po4yka/pact/TrialPolicy.kt). The [navigation labels](../apps/android/app/src/main/kotlin/dev/po4yka/pact/PactNavDisplay.kt) are **Examples** and **Codes**. The [benchmark selectors](../apps/android/benchmark/src/main/kotlin/dev/po4yka/pact/benchmark/PactScreens.kt) still search for **Requests** and **Contacts**.

Check the selectors before measuring `tabSwitches`, `codeComparison` or `replyPractice`. A missing tab means the journey did not run. Do not report a timing for that run.

The tests measure the `benchmark` build type of `:app`. This build type has the R8 settings and the sources of `release`, it is profileable, and the debug key signs it. The benchmark module has only the `benchmark` variant. Thus `assembleDebug`, `assembleRelease`, and the release APK do not contain benchmark code. CI does not compile the module; it runs only the format, module-rule, and detekt checks on it. The application under test has no `INTERNET` permission; `verifyBenchmarkForbiddenPermissions` of `:app` checks the `benchmark` build. Only the test APK of the module has `INTERNET`, from the Macrobenchmark library: the library reads the traces through a trace processor on a localhost socket of the device. The test APK sends no data off the device.

Only the frames of the measure block count. The setup block starts the application and opens the first screen of the journey, so the frames of the application start do not count.

### 2.1 Prepare the device

1. Use a real device with a 120 Hz display and Android 17 (API 37) or later.
2. Set the peak refresh rate to 120 Hz (on many devices: Settings > Display > Smooth display). Make sure that the display uses 120 Hz: `adb shell dumpsys display | grep -i refresh`.
3. Set gesture navigation (Settings > System > Gestures > System navigation). With three-button navigation, the back-swipe journeys fail.
4. Set the device language to English. The tests find the elements by their English text.
5. Keep the animations on: in the developer options, set the window, transition, and animator duration scales to 1x, and turn off Settings > Accessibility > Remove animations. Without animations, the About seal does not follow a drag.
6. Turn off the battery saver. Charge the battery to more than 50 %. Let the device cool down if it is warm.
7. Unlock the device and keep the screen on. Connect only this device, or set `ANDROID_SERIAL`.

Set a screen lock (PIN, pattern, or password). `vaultEntry` checks the screen lock and fails without it, because the vault screen then shows no seal. Do not create a vault in Pact: `vaultEntry` needs the Welcome lesson, which shows only when there is no vault. If Pact has a vault, uninstall Pact (`adb uninstall dev.po4yka.pact`); the Gradle task installs it again. The other tests close the lesson when it shows. You do not need a network or a camera. The tests do not create a vault and do not enter the screen lock.

### 2.2 Run the tests

From `apps/android`:

```bash
./gradlew :benchmark:connectedBenchmarkAndroidTest
```

To run one test:

```bash
./gradlew :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.po4yka.pact.benchmark.MotionBenchmark#tabSwitches
```

The default compilation mode is `full`: the application is compiled ahead of time, as after a long use. To measure the worst case just after an install, add `-Pandroid.testInstrumentationRunnerArguments.pact.compilation=none`. The diagnostic target applies to the default mode.

On an emulator, Macrobenchmark stops with an error unless you add `-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR`. Use this only for a check that the journeys run.

### 2.3 Read the result

Gradle prints a table for each test. The JSON file with each value is in `apps/android/benchmark/build/outputs/connected_android_test_additional_output/benchmark/connected/<device>/`. Each run also writes a Perfetto trace for each iteration there. Open a trace in <https://ui.perfetto.dev> to find the slow frames.

- `frameDurationCpuMs` is the CPU time of each frame: the UI thread and the RenderThread. P95 is the value that 95 % of the frames do not exceed. Compare P95 with the Android target in §1.
- `frameOverrunMs` is the time by which a frame missed its deadline. A negative value means that the frame was ready early. A positive P95 shows that more than 5 % of the frames were late; read the trace.
- `frameCount` is the count of frames in the measure block. A very low count (for example less than 20) makes P95 an unstable value. Run the test again before you record a result.

Record the device model, the Android version, the refresh rate, the compilation mode, and the P95 value of each test.

## 3. Optional iOS benchmarks

The class `MotionPerformanceUITests` in `apps/ios/PactUITests` measures the two practice journeys in 10 iterations and the other journeys in 5 iterations. XCTest also runs one iteration that it does not record.

| Test | Metrics | Journey |
|---|---|---|
| `testAboutDiscDragAndRelease` | `XCTHitchMetric` | On About, two fast drags of the seal, then two taps. |
| `testVaultEntry` | `XCTHitchMetric` | On the Welcome lesson, tap "Go to vault". The vault seal plays its entrance on the screen that creates the vault. The measured interval also contains the exit of the lesson and the entrance of the tab bar. Each iteration launches the application again; the launch is not in the measured interval. |
| `testProfileZoomAndBackSwipe` | `XCTHitchMetric`, `XCTOSSignpostMetric.navigationTransitionMetric`, `XCTOSSignpostMetric.customNavigationTransitionMetric` | On About, open the "Digital signatures" profile with the zoom transition, then close it with a swipe from the leading edge. |
| `testTabSwitches` | `XCTHitchMetric` | Select Examples, Codes, Settings, and Vault in the tab bar. |
| `testCodeComparison` | `XCTHitchMetric` | In Codes, choose "All rows match", read the result, and select "New codes". |
| `testReplyPractice` | `XCTHitchMetric` | In Examples, choose "Request declined" for all five examples and start again. |

The `Pact` test plan skips the class, so `test.sh` and CI do not run it. The test plan `PactPerformance` runs only this class. The tests use the normal application, not the fake core, so they also run with the Release configuration.

### 3.1 Prepare the device

1. Use an iPhone with ProMotion (120 Hz) and iOS 27 or later.
2. Turn off Low Power Mode, which limits the display to 60 Hz. Turn off Settings > Accessibility > Motion > Limit Frame Rate and Reduce Motion.
3. For a run in Xcode, set the device language to English. The script starts the tests in English.
4. Set a device passcode. `testVaultEntry` checks the passcode and fails without it, because the vault screen then shows no seal. `testVaultEntry` also needs the Welcome lesson, which shows only when there is no vault. If Pact has a vault, delete Pact and install it again. iOS can keep the vault keys after the deletion. If the Vault tab shows **Vault unavailable**, select **Delete old keys** and confirm. Then close Pact before you start the test. The other tests close the lesson when it shows.
5. Charge the battery and let the device cool down if it is warm. Unlock the device.
6. In Xcode, set a development team for the targets `Pact` and `PactUITests`, so that Xcode can sign them for the device.

### 3.2 Run the tests

From the repository root, with the UDID of the device (`xcrun xctrace list devices`):

```bash
PACT_IOS_DESTINATION="platform=iOS,id=<UDID>" apps/ios/performance.sh
```

The test plan saves screenshots and not a screen recording. During a recording, Pact shows its privacy cover on a physical device, and the tests then find no controls.

The script uses the Release configuration. It builds only the architecture of the destination, because the XCFramework of the Rust core has no x86_64 simulator slice. Use `PACT_IOS_CONFIGURATION=Debug` to investigate a problem. The diagnostic target applies to Release. You can also select the test plan `PactPerformance` in the scheme `Pact` in Xcode and run the tests there.

The script gives its arguments to `xcodebuild`. To run one test, add its name:

```bash
PACT_IOS_DESTINATION="platform=iOS,id=<UDID>" apps/ios/performance.sh -only-testing:PactUITests/MotionPerformanceUITests/testVaultEntry
```

### 3.3 Read the result

The script prints the path of the result bundle. Open it in Xcode (Report navigator) and select each test. Each metric shows the value of each iteration and the average.

- **Hitch count:** the count of frames that the display showed late. The diagnostic target is 0 in each iteration.
- **Hitch time ratio:** the total hitch time in milliseconds for each second of the measurement. With zero hitches, it is 0.
- **Hitch total duration:** the sum of the hitch times.
- The navigation transition metrics give the duration of the zoom transition, and the hitches in it, from the system signposts.

On a simulator, `testVaultEntry` skips, because the application cannot use the vault there. Also, `XCTHitchMetric` records no value; only the navigation transition duration appears. If a device run shows no hitch values, you can record the journey in Instruments.

If a test has a hitch, record the journey in Instruments with the Animation Hitches template, and find the slow frame.

Record the device model, the iOS version, the configuration, and the hitch count of each test.

## 4. What the harness does not measure

- **The vault details.** The vault details screens and their predictive back need an open vault. To open the vault, a person must enter the device credential, and a test must not enter it. To measure these screens, open the vault by hand and measure one gesture at a time:
  - Android: run `adb shell dumpsys gfxinfo dev.po4yka.pact reset`, do the gesture, then run `adb shell dumpsys gfxinfo dev.po4yka.pact` and read "95th percentile". To install the release-like build for this, run `./gradlew :app:installBenchmark` from `apps/android`.
  - iOS: record the gesture in Instruments with the Animation Hitches template.
- **A device in a different language or with a different window size.** The tests find the elements by their English text. On a wide window the profile opens in a pane, and the back swipe closes the pane; the tests did not run on a wide device.
