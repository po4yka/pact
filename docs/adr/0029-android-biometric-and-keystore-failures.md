<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-029: Android biometric prompt errors and Keystore storage failure handling

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The Android adapters of `:core:platform` show the system prompt, wrap the vault key with Keystore, and keep wrapped keys in files. ARCHITECTURE.md §14.3 states the key restrictions, the KeyInfo check, the typed errors, and the cleanup after a failed write. The rules below are the details of the adapters that §14.3 does not state.

## Decision

- `CipherAuthorizer` MUST NOT run on the main thread. The prompt needs the main thread, so a wait there would never end. A call on the main thread fails with `INTERNAL_FAILURE`.
- `showPrompt` catches each exception, because an exception on the main thread would stop the process. Each exception becomes the result of the authorization.
- `onAuthenticationError` keeps only the error category and not the error text, so a log gets no prompt text.
- `onAuthenticationFailed` does nothing. A rejected attempt is not an error: the prompt stays and the user can try again.
- `BIOMETRIC_ERROR_HW_UNAVAILABLE` maps to `CANCELLED`, because the sensor is busy for a short time and a later call can work.
- An unknown error code maps to `INTERNAL_FAILURE`. A fault of the platform is not reported as a decision of the user.
- A key with the `UNLOCKED_DEVICE` policy has no user authentication, so it survives the removal of the lock screen. `KeystoreSecureStorage` therefore rejects this policy with `UNSUPPORTED_CAPABILITY` when the device has no secure lock screen. The policy check comes before the prompt, so a mismatch shows no prompt.
- `providerFailure` limits the walk along the cause chain to `MAX_PROVIDER_CAUSES`, because a provider can supply a cyclic cause chain.
- `SecretFileStore.write` syncs the parent directory before it reports the first wrapped key as durable, so the directory entry persists.
- `SecretFileStore.delete` syncs the directory also when the file is already absent, because a previous unlink may have succeeded while its directory sync failed.
- `AndroidKeyStoreWrappingKeys.contains` reads the key and does not call `containsAlias`, because `containsAlias` can hide a provider error as a missing entry.
- The `KeyInfo` check accepts an authentication validity of -1 or 0 for the per-use policy. `KeyInfo` documents -1 for each use, but Keystore2 reports 0 when `AUTH_TIMEOUT` is absent.

## Consequences

- A new `BiometricPrompt` error code MUST get an explicit category. The default is `INTERNAL_FAILURE`, which is never a decision of the user.
- A change of the file store MUST keep the directory sync before a result of durable storage and in the retry of a delete.
- A reviewer checks that no log or error contains prompt text or a provider message.
- The tests of the adapters cover the error mapping and the KeyInfo ranges.

## Code

- `apps/android/core/platform/src/main/kotlin/dev/po4yka/pact/core/platform/CipherAuthorizer.kt`: `promptActivity`, `showPrompt`, `onAuthenticationError`, `onAuthenticationFailed`, and `categoryOf`.
- `apps/android/core/platform/src/main/kotlin/dev/po4yka/pact/core/platform/KeystoreSecureStorage.kt`: the policy check before the prompt, and `providerFailure`.
- `apps/android/core/platform/src/main/kotlin/dev/po4yka/pact/core/platform/SecretFileStore.kt`: the directory sync in `write` and in the delete.
- `apps/android/core/platform/src/main/kotlin/dev/po4yka/pact/core/platform/WrappingKeys.kt`: `contains` and the KeyInfo check of `require`.
