<!-- SPDX-License-Identifier: MPL-2.0 -->

# 47. QR decoders of the Android debug scanner

Status: accepted for the debug builds of the trial path of [ADR-038](0038-candidate-decisions-and-trial-path.md). The owner made the decision on 2026-12-20. The release build has no scanner. Before a release uses ML Kit, it must meet the release conditions of [PLATFORM-STACK.md §3.9](../PLATFORM-STACK.md#39-camera-and-qr-decoding).

## Decision

The pairing scanner of the debug build has two QR decoders behind one interface, `QrDecoder` in `apps/android/app/src/debug/kotlin/dev/po4yka/pact/QrDecoders.kt`. Each decoder reads the luminance plane of a CameraX frame and accepts only the QR format.

| Decoder | Coordinates | Version | Licence | When |
| --- | --- | --- | --- | --- |
| ML Kit barcode scanning, bundled model | `com.google.mlkit:barcode-scanning` | 17.3.0 | ML Kit terms, closed source | The device has Google Play Services |
| ZXing core | `com.google.zxing:core` | 3.5.4 | Apache-2.0 | All other cases |

The scanner selects the decoder when the camera starts:

1. If `GoogleApiAvailabilityLight` reports Google Play Services as available, the scanner uses ML Kit.
2. If Google Play Services is missing, disabled, or out of date, the scanner uses ZXing. ML Kit does not start.
3. If ML Kit cannot start, or a scan in ML Kit fails, the scanner continues with ZXing until the camera stops.

The bundled model does not need Google Play Services. The selection keeps the closed-source library away from devices that have no Google services, for example a device with an operating system that has no Google applications. These devices use only open-source code.

Both libraries are `debugImplementation` dependencies. A release build has neither library.

## Network access and telemetry

ML Kit sends device information, application information, and performance metrics to Google through the Firebase transport library (`com.google.android.datatransport`, backend `cct`). ML Kit has no API to disable this. The debug manifest removes these entries from the merged manifest:

| Entry | Effect |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE` permissions | The application cannot open a network connection. The forbidden permission check of the build fails if `INTERNET` comes back |
| `TransportBackendDiscovery` service | The transport has no backend. It drops each event and does not upload it |
| `JobInfoSchedulerService`, `AlarmManagerSchedulerBroadcastReceiver` | The transport schedules no upload |
| `MlKitInitProvider` | ML Kit starts only when the scanner opens, not at each start of the application |
| `GoogleApiActivity` | The scanner does not ask the user to install or update Google Play Services |

On the emulator (API 37, Google APIs image), the log of the application process shows `Transport backend 'cct' is not registered` and `Selected local version of com.google.mlkit.dynamite.barcode`. The scan does not use the network and does not download a model.

## Size

ML Kit adds `libbarhopper_v3.so` (4.9 MB for arm64-v8a, 5.9 MB for x86_64, uncompressed), three models of 0.9 MB in `assets/mlkit_barcode_models/`, and the client libraries of Google Play Services and Firebase. The pull request that adds ML Kit records the change of the debug APK size.

## Consequences

- In the debug build, `libbarhopper_v3.so` runs in the application process. That process holds the open vault key and decrypted requests, so the library is part of the trusted code base of the debug application.
- The 16 KB alignment check of the build covers `libbarhopper_v3.so`.
- `TrialQrScanTest` and `QrDecoderSelectionTest` (JVM) test ZXing and the selection. `TrialQrDecoderDeviceTest` (device) reads each part of `crates/pact-trial/vectors/trial_qr_offer_parts.json` with both decoders and checks the selection on the device.
