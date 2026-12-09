<!-- SPDX-License-Identifier: MPL-2.0 -->

# `:core:platform`

This module is the home of the native adapters of the Android application: Keystore, the biometric prompt, Protected Confirmation, lifecycle, clock, Bluetooth LE, and files (`docs/PLATFORM-STACK.md` §3.7, §3.8). Its Hilt modules will provide the native providers of `docs/ARCHITECTURE.md` §15.2.

`KeystoreSecureStorage` implements the secure storage of the Rust core (`docs/ARCHITECTURE.md` §14.3, §15.2): one AES-256-GCM Keystore key for each item, with authorization for each use through the platform `BiometricPrompt` and a `CryptoObject`, and the wrapped secret in a file under `noBackupFilesDir`. The two slots of the vault rollback anchor use a key that needs only an unlocked device and show no prompt. Each protect creates a new key, so a restored older file fails authentication. An adapter for a different interface is added together with the export of that interface by `pact-ffi`.

The instrumented tests in `src/androidTest` use a device with a secure lock screen. Answer each system prompt on the device. Run this command in `apps/android` for the vault round trip.

```bash
./gradlew :core:platform:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.po4yka.pact.core.platform.VaultDeviceTest
```

The test uses a separate application ID, a new database directory and unique Keystore aliases. It creates a vault, saves a name, rotates the DEK, opens a new session and verifies the protected recipient seed.

Rule for each adapter: a provider that cannot work on the device is not replaced by a weaker one. It reports the unsupported capability (`docs/INVARIANTS.md`, invariant 3).
