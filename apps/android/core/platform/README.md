<!-- SPDX-License-Identifier: MPL-2.0 -->

# `:core:platform`

This module is the home of the native adapters of the Android application: Keystore, the biometric prompt, Protected Confirmation, lifecycle, clock, Bluetooth LE, and files (`docs/PLATFORM-STACK.md` §3.7, §3.8). Its Hilt modules will provide the native providers of `docs/ARCHITECTURE.md` §15.2.

`KeystoreSecureStorage` implements the secure storage of the Rust core (`docs/ARCHITECTURE.md` §14.3, §15.2): one AES-256-GCM Keystore key for each item, with authorization for each use through the platform `BiometricPrompt` and a `CryptoObject`, and the wrapped secret in a file under `noBackupFilesDir`. An adapter for a different interface is added together with the export of that interface by `pact-ffi`.

The instrumented tests in `src/androidTest` need a device or an emulator with a secure lock screen, and an answer to each system prompt:

```bash
adb shell locksettings set-pin 1111
```

```bash
./gradlew :core:platform:connectedDebugAndroidTest
```

While a test waits on the prompt, `adb shell input text 1111` and `adb shell input keyevent 66` answer it.

Rule for each adapter: a provider that cannot work on the device is not replaced by a weaker one. It reports the unsupported capability (`AGENTS.md`, invariant 3).
