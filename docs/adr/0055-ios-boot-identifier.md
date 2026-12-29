<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-055: Boot identifier on iOS in shared memory

- Status: Accepted by the project owner on 28 December 2026. The [checks](#checks) of a clock change and a restart on an iPhone are not run.
- Date: 2026-12-28
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Problem

The vault needs an identifier that stays the same until the phone restarts. The [end of the old recipient key](../RECIPIENT-KEY-LIFECYCLE.md), the device admission of Stage B and the time limit of a request use it. Without an identifier, Rust closes the time limit.

Pact read `kern.bootsessionuuid`. On 28 December 2026 an iPhone 17 Pro Max with iOS 27.2.1 refused this read with `EPERM`, with and without the Enhanced Security entitlements. An Apple engineer [states](https://developer.apple.com/forums/thread/774658) that iOS 18 removed the access and that the value was never an API. The simulator could not show the error, because Pact reads no identifier there.

The effect on each iPhone was the strict one: the old recipient key ended immediately, and a device admission could not stay open.

## Decision

The first reader after a restart puts 128 random bits in a POSIX shared memory object. Each later reader gets the same bits. The [manual](https://developer.apple.com/library/archive/documentation/System/Conceptual/ManPages_iPhoneOS/man2/shm_open.2.html) of `shm_open` says that such an object does not persist across a restart.

- The name is `group.dev.po4yka.pact/boot`. The iOS sandbox refuses a name without an App Group of the application, so each entitlements file of the app contains this group.
- Two readers can start at the same time. An atomic exchange writes each half only if it is zero, so all readers get the numbers of the first writer.
- If the system refuses the memory, there is no identifier, and Rust closes the time limit as before.
- `shm_open` is variadic, and Swift cannot call it. One inline function in a C header calls it. This is the only C code of the application.
- A simulator still gives no identifier. Its memory belongs to the Mac and survives a restart of the simulator.

The elapsed time still comes from `CLOCK_MONOTONIC_RAW`. Android keeps `Settings.Global.BOOT_COUNT`.

## Limits

- Each process with the App Group can read, change or remove the memory. Only the application and its [share extension](0056-ios-share-extension.md) have the group. A removal gives a new number, which closes the time limits. A process that writes an old number back could extend one, but such a process is a part of Pact. ADR-056 gives the result when an attacker controls the extension.
- The number is random and stays on the phone. It identifies neither the phone nor the user. The vault stores only its hash.

## Alternatives not selected

- **`kern.boottime`.** The application can read it, but it [changes when the user sets the clock](https://developer.apple.com/forums/thread/110044). Thus a comparison needs a tolerance, and a clock change closes the time limits without a restart. On the test phone it differed by 11 seconds from the UTC time less the elapsed time after two days.
- **No identifier.** The strict behavior stays: the old recipient key ends immediately, and the admission does not work on an iPhone.
- **A number in a file or in the Keychain.** Both survive a restart, so they need another value that shows the restart.

## Checks

1. Done on 28 December 2026: on a Mac, two processes with 64 threads each got one number in 8,000 rounds.
2. Done on 28 December 2026: on an iPhone 17 Pro Max with iOS 27.2.1, a test build kept the number through two new starts of the application and for 51 minutes. The system refused a name without the App Group.
3. Done on 28 December 2026: [B5.1](../DEVICE-TEST-PLAN.md#signing-and-boot-check-b5) on the same iPhone. The new version gave the same identifier in two starts of the application.
4. Not run: B5.2 to B5.4 on an iPhone, by decision of the owner on 28 December 2026. No test on an iPhone shows that a clock change keeps the number and that a restart changes it. The statement about the restart comes only from the manual. A simulator cannot replace these cases.
