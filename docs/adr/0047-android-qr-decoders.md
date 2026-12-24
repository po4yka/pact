<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-047: QR decoders of the Android debug scanner

- Status: Accepted for the debug builds of the trial path of [ADR-038](0038-candidate-decisions-and-trial-path.md). The owner made the decision on 2026-12-20. The release build has no scanner. Before a release uses ML Kit, it must meet the release conditions of [PLATFORM-STACK.md §3.9](../PLATFORM-STACK.md#39-camera-and-qr-decoding).
- Date: 2026-12-20
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Decision

The pairing scanner of the debug build has two QR decoders behind one interface, `QrDecoder` in `apps/android/app/src/debug/kotlin/dev/po4yka/pact/QrDecoders.kt`. Each decoder reads the luminance plane of a CameraX frame and accepts only the QR format.

| Decoder | Coordinates | Version | Licence | When |
| --- | --- | --- | --- | --- |
| ML Kit barcode scanning, bundled model | `com.google.mlkit:barcode-scanning` | 17.3.0 | ML Kit terms, closed source | The device has Google Play Services |
| ZXing core | `com.google.zxing:core` | 3.5.4 | Apache-2.0 | All other cases |

The scanner selects the decoder when the camera starts:

1. If `GoogleApiAvailabilityLight` reports Google Play Services as available, the scanner uses ML Kit.
2. If Google Play Services is missing, disabled, or out of date, the scanner uses ZXing. ML Kit does not start.
3. If ML Kit cannot start, or a scan in ML Kit fails or takes more than 5 seconds, the scanner continues with ZXing until the camera stops. When ML Kit opens, it scans a blank image, so a failure to load its native library or model occurs at this time. ML Kit cannot wait for a scan on the main thread, so the analyzer opens the decoder at the first frame, on the thread of the analysis.

The bundled model does not need Google Play Services. The selection keeps the closed-source library away from devices that have no Google services, for example a device with an operating system that has no Google applications. These devices use only open-source code.

Both libraries are `debugImplementation` dependencies. A release build has neither library.

## Network access and telemetry

ML Kit has two telemetry channels. It has no API to disable either of them.

1. The Firebase transport library (`com.google.android.datatransport`, backend `cct`) sends device information, application information, and performance metrics to Google over the network of the application.
2. After each scan, the barcode client sends a record of the call to the telemetry service of Google Play Services (`com.google.android.gms.common.telemetry.service.START`) through a bound service. The record has the API name `mlkit:vision`, a method key (24301 or 24302), the status, and the start and end times of the call. The Google Play Services process has network access.

The debug build blocks both channels:

| Change | Effect |
| --- | --- |
| The debug manifest removes the `INTERNET` and `ACCESS_NETWORK_STATE` permissions | The application cannot open a network connection. The forbidden permission check of the build fails if `INTERNET` comes back |
| The debug manifest removes the `TransportBackendDiscovery` service | The transport has no backend. It drops each event and does not upload it |
| The debug manifest removes `JobInfoSchedulerService` and `AlarmManagerSchedulerBroadcastReceiver` | The transport schedules no upload |
| ML Kit starts with the context `NoPlayServicesBinding` | The context refuses each binding to a service of Google Play Services, so the telemetry client cannot connect. The bundled model needs no such service |
| The debug manifest removes `MlKitInitProvider` | ML Kit starts only when the scanner opens, not at each start of the application. Thus ML Kit gets the context above |
| The debug manifest removes `GoogleApiActivity` | The scanner does not ask the user to install or update Google Play Services |

On the emulator (API 37, Google APIs image), the log of the application process shows `Transport backend 'cct' is not registered`, `unable to connect to service: com.google.android.gms.common.telemetry.service.START`, and `Selected local version of com.google.mlkit.dynamite.barcode`. The Google Play Services process logged no binding to its telemetry service during the scans. Before the change to the context, it logged one. The scan does not download a model.

`NoPlayServicesBinding` depends on how ML Kit 17.3.0 gets its context. It also depends on the order of the clients: the binding helper of Google Play Services (`GmsClientSupervisor`) keeps the first context that it gets in the process. Pact has no other client of Google Play Services, so ML Kit gives the first context. `GoogleApiAvailabilityLight` does not bind a service. A new ML Kit version can change this. Before an update of ML Kit, do the emulator check of `apps/android/README.md` again.

## Size

ML Kit adds `libbarhopper_v3.so`, three models in `assets/mlkit_barcode_models/`, and the client libraries of Google Play Services and Firebase. Measured on the debug APK of commit 855e6e23 and of the change, with the two ABIs of `pactAbis`:

| Part | Change |
| --- | --- |
| Native code, arm64-v8a | +4.95 MB |
| Native code, x86_64 | +5.91 MB |
| Dex | +3.08 MB |
| Models | +0.88 MB |
| Resources | +0.27 MB |
| Debug APK | 54.83 MB to 70.22 MB (+15.39 MB) |

A device with one ABI gets about 9 MB more. The release APK does not change.

## Consequences

- In the debug build, `libbarhopper_v3.so` runs in the application process. That process holds the open vault key and decrypted requests, so the library is part of the trusted code base of the debug application.
- The 16 KB alignment check of the build covers `libbarhopper_v3.so`.
- `TrialQrScanTest`, `QrDecoderSelectionTest`, and `NoPlayServicesBindingTest` (JVM) test ZXing, the selection, and the refused bindings. `TrialQrDecoderDeviceTest` (device) reads each part of `crates/pact-trial/vectors/trial_qr_offer_parts.json` with both decoders and checks the selection on the device.
