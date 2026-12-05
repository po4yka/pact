<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-021: Panic containment and error handling at the FFI boundary

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

A panic MUST NOT cross the FFI boundary (invariant 11). Several small choices make this hold, and they are not visible in the signatures.

## Decision

- The release and dev profiles keep unwinding, because the panic boundary of `pact-ffi` uses `catch_unwind`, which needs it.
- An integer overflow that the code did not check panics. The panic boundary then rejects the operation. Clippy `arithmetic_side_effects` makes such code rare.
- The boundary keeps a panic payload and never drops it, because a destructor of the payload can panic too. Thus no panic leaves the boundary.
- The panic hook ignores a failed write, because a panic hook cannot report that error.
- The test hook of `guard` is not replaced by a first call of `guard` in a parallel test in a release test build.
- The native error does not keep its reason, because the reason can contain request data.
- After a panic in a provider call, the core does not use `provider` again. The call returns an internal failure and drops the wrapper.
- The slot counter of the transfer uses `Relaxed` ordering. The numbers only need to be unique, `SLOT` is thread-local, and the counter does not publish data to another thread.
- A bad or repeated call invalidates the transfer, even if the adapter ignores the error. Another thread or an expired ID cannot disturb it.
- In Kotlin, `VaultSession.execute` and `VaultSession.failClosed` ignore a `PactCoreException` from the call that closes a cancelled or failed vault handle. The handle is already retired and closed, and the caller already observes the cancellation or the first failure. A second error adds no information.

## Consequences

A change to the profiles MUST keep unwinding. A reviewer checks that no new payload or error type carries request data, and that a new atomic with a stronger need than unique numbers uses a stronger ordering.

## Code

- `Cargo.toml`: the `panic` setting and the overflow handling of the profiles
- `crates/pact-ffi/src/boundary.rs`: the payload store and the panic hook
- `crates/pact-ffi/src/boundary/tests.rs`: the test hook of `guard`
- `crates/pact-ffi/src/error.rs`: the native error type
- `crates/pact-ffi/src/storage.rs`: the provider wrapper after a panic
- `crates/pact-ffi/src/storage/transfer.rs`: the slot counter and the transfer invalidation
- `apps/android/core/ffi/src/main/kotlin/dev/po4yka/pact/core/ffi/VaultSession.kt`: the ignored close errors in `execute` and `failClosed`
