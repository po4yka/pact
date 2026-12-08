<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-031: iOS platform adapters: Keychain concurrency, item lookup, and storage tests

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

`PactPlatform` holds the native adapters of the iOS application. The first adapter is `KeychainSecureStorage`. It has concurrent reads, a cancellation path, and a two-step item lookup. The tests of the adapter and of the vault directory rely on facts about the platform that need a record.

## Decision

- `PactPlatform` is the home of the native adapters: Secure Enclave, Keychain, `LAContext`, lifecycle, clock, Core Bluetooth, and files (PLATFORM-STACK.md §4.2, §4.7). The adapters implement the native provider interfaces of ARCHITECTURE.md §15.2.
- The provider interfaces are Rust traits in `crates/pact-crypto`. An adapter is added together with the export of its interface by `pact-ffi`.
- A provider that cannot work on the device is not replaced by a weaker one. It reports the unsupported capability (`docs/INVARIANTS.md`, invariant 3).
- `KeychainSecureStorage` shares one lock per account across adapter instances. Cancellation has its own lock.
- A prompt registers its context first. A retirement after the check then reaches the context. Without the early registration, the retirement could miss it.
- An update in place can keep the persistent reference. The adapter checks the attributes that the Keychain returns with the data.
- A test MUST show that cancellation can retire an adapter while the adapter owns a slot.
- Tests of the Keychain adapter check that each item takes exactly its own length.
- A test item needs no passcode, even when its marker claims user presence. The test does not exercise the prompt path.
- A runtime can accept the file protection attribute write without retaining Complete protection. The vault directory test checks the stored class, not the write result.
- In the vault directory tests, file protection and key slots are test providers. The controller and its database use the same linked Rust core as the application, on both device and simulator.
- The data protection tests use a new directory. The class of a directory from an earlier installation then has no effect on the result.
- The data protection tests inspect files that the Rust core creates with POSIX calls, not with Foundation.
- The file lookup in a data protection test ends at a header that is out of bounds, so a bad count cannot make a long loop. A bad size or offset fails the lookup. It does not trap.
- `SecretItem.byteCount` uses the length table of the core only when each item occurs once. An item that the core names twice has no single length, so the whole table is ignored and no length is reported.

## Consequences

- A new adapter MUST NOT add a software fallback for a missing hardware capability.
- A change of the lock scope in `KeychainSecureStorage` needs a test of cancellation while a slot is owned.
- A test of a protection class MUST read the class back and MUST NOT trust the write.

## Code

- `apps/ios/Packages/PactPlatform/Sources/PactPlatform/PactPlatform.swift`: the package home and the adapter rule.
- `apps/ios/Packages/PactPlatform/Sources/PactPlatform/KeychainPrompts.swift`: the first registration of a context.
- `apps/ios/Packages/PactPlatform/Sources/PactPlatform/KeychainSecureStorage.swift`: the account lock, the cancellation lock, and the reference check.
- `apps/ios/Packages/PactPlatform/Tests/PactPlatformTests/KeychainSecureStorageMappingTests.swift`: retirement while a slot is owned.
- `apps/ios/PactTests/KeychainSecureStorageTests.swift`: item length and the passcode-free item.
- `apps/ios/Packages/PactPlatform/Tests/PactPlatformTests/VaultDirectoryTests.swift`: the protection write and the test providers.
- `apps/ios/PactTests/DataProtectionTests.swift`: the new directory, POSIX files, and the bounded lookup.
- `apps/ios/Packages/PactCoreFFI/Sources/PactCoreFFI/RustPactCore.swift`: `SecretItem.byteCounts`
