<!-- SPDX-License-Identifier: MPL-2.0 -->

# Compatibility

For a device experiment, use the [Stage B exchange](approval-exchange/README.md) and the [hardware cases](../../docs/DEVICE-TEST-PLAN.md#stage-b). The main apps use a separate [trial journal](../../docs/adr/0039-persistent-requests.md). A host check below does not establish that either app can authorize a key on a physical device.

| Question | Check |
| --- | --- |
| Do the native clients use the same payment, deadline and lifecycle examples as Rust? | [Shared behavior cases](../../protocol/README.md#shared-behavior-cases) |
| Can the trial exchange files between simulated phones? | [Trial file relay](#trial-file-relay-without-phones) |
| Can the separate device experiment complete a contact check? | [Stage B instructions](approval-exchange/README.md#run-one-check) |
| Can installed main apps exchange requests on real phones? | [Main app trial plan](../../docs/DEVICE-TEST-PLAN.md#main-app-trial) |

## Host checks

The [Pact-Seal-2 capsule check](../../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule) checks the candidate format with the Go standard library and Apple CryptoKit. Run the host check with Go 1.27.4 from the repository root:

```sh
go test -count=1 -v tools/compatibility/*_test.go
```

The format document gives the reference inputs and the commands for the two-provider exchange.

[TestSecondDevice](introduction_test.go) exercises the [proposed private introduction](../../docs/RECIPIENT-KEY-LIFECYCLE.md#second-device-introduction) with three independent key sets. It starts with two established links and a signed admission. It carries the offer through the existing device, then uses the new routes for direct key confirmation and traffic. The fixture uses test-only bundles, message types and in-memory state. Native providers, vault transactions and the final pairing transcript require separate tests.

The [storage probe](storage_probe.py) exercises the [vault and archive format](../../docs/VAULT-AND-ARCHIVE.md) on the host. It needs Python 3.11+, cryptography 46.0.7, libsodium 1.0.22 and SQLite with strict tables and WAL support. With these tools available, run:

```sh
python3 tools/compatibility/storage_probe.py -v
```

If the loader cannot locate libsodium, set `PACT_PROBE_SODIUM` to its full library path. All probe inputs are public test data.

The [signature backend spike](signature-backends/README.md) compares RustCrypto, libcrux, and aws-lc-rs for ECDSA P-256 and ML-DSA-87 with the Wycheproof vectors, on the host, the iOS simulator, and an Android emulator. It is a standalone Cargo project outside the release workspace.

## Trial file relay without phones

Use a disposable Android Emulator and a booted iOS Simulator. The relay installs the debug test APK. It rejects a physical target before installation. Select both virtual devices explicitly. Run from the repository root with the Android SDK tools on PATH.

```sh
export PACT_SIMULATOR_ID="<booted simulator UDID>"
export PACT_IOS_DESTINATION="platform=iOS Simulator,id=$PACT_SIMULATOR_ID"
tools/packaging/build-xcframework.sh --trial
apps/ios/test.sh packages
(cd apps/android && ./gradlew --warning-mode=fail :core:ffi:assembleDebugAndroidTest)
python3 tools/compatibility/mobile_exchange.py --emulator emulator-5554 --simulator "$PACT_SIMULATOR_ID"
```

The [Rust test](../../crates/pact-trial/src/tests/persistence/relay.rs) uses test signers. The host exchanges a fresh payment request and reply. The request goes through the Swift file adapter and then the Android file adapter. The reply goes through the same adapters in reverse order. Each adapter rejects a truncated file and must return the exact bytes. For each transfer, the runner checks the Android instrumentation results and the Xcode result bundle. The guidance and file tests must each pass once on each platform. The host reopens both journals, rejects a different contact and verifies the signed response and replay checks.

Run `cargo test --locked -p pact-trial --lib persistence::relay` for the host cases alone. The two-party case checks cancellation and a late reply. The three-party case uses the Rust file adapter alone unless the runner starts it in a temporary relay directory. The mobile check does not test the share sheet, native signing keys, cameras, Bluetooth or physical delivery.
