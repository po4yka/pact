// SPDX-License-Identifier: MPL-2.0

import Dispatch
import Foundation
import Synchronization
import Testing

@testable import PactCoreFFI

/// Blocks inside a real Rust callback and deliberately returns success after cancellation.
private final class PromptStorage: SecureStorage {
    let entered = AsyncStream<Void>.makeStream()
    let release = NSConditionLock(condition: 0)
    let cancelled = Mutex(false)
    let value = Mutex<Data?>(nil)

    func contains(_ item: SecretItem) -> Bool { value.withLock { $0 != nil } }

    func protect(_ item: SecretItem, policy: AccessPolicy, secret: Data) -> ProtectionLevel {
        value.withLock { $0 = Data(Array(secret)) }
        return .keychain
    }

    func open(_ item: SecretItem, policy: AccessPolicy) throws(PactCoreError) -> Data? {
        guard let data = value.withLock({ $0 }) else { return nil }
        try waitForCancellation()
        return data
    }

    func delete(_ item: SecretItem) { value.withLock { $0 = nil } }

    func waitForCancellation() throws(PactCoreError) {
        dispatchPrecondition(condition: .onQueue(CoreQueues.authorization))
        entered.continuation.yield(())
        entered.continuation.finish()
        guard release.lock(whenCondition: 1, before: Date(timeIntervalSinceNow: 10)) else {
            throw .internalFailure
        }
        release.unlock()
    }

    func cancelAuthorization() {
        cancelled.withLock { $0 = true }
        release.lock()
        release.unlock(withCondition: 1)
    }
}

@Suite(.serialized, .timeLimit(.minutes(1)))
struct AuthorizationTests {
    /// The metadata queue stays responsive during the prompt.
    @Test(arguments: [false, true])
    @MainActor func cancelsAnActiveProbeAndRejectsLateSuccess(lock: Bool) async throws {
        let core = RustPactCore()
        let storage = PromptStorage()
        let request = Task { try await core.probeSecureStorage(storage, policy: .userPresence) }
        defer { request.cancel() }
        for await _ in storage.entered.stream { break }

        #expect(try await !core.coreInfo().coreVersion.isEmpty)
        if lock { core.cancelStorageProbes() } else { request.cancel() }
        await #expect(throws: PactCoreError.cancelled) { try await request.value }
        let interrupted = storage.cancelled.withLock { $0 }
        #expect(interrupted)
        #expect(!storage.contains(.storageProbe))
    }

    @Test(arguments: [false, true])
    @MainActor func preservesCommitUncertaintyAfterCancellation(lock: Bool) async {
        let actions = Authorizations<Int>()
        let storage = PromptStorage()
        let request = Task {
            try await actions.run(interrupt: storage.cancelAuthorization) {
                () throws(PactCoreError) -> Int in
                try storage.waitForCancellation()
                throw .outcomeUnknown
            }
        }
        for await _ in storage.entered.stream { break }
        if lock { actions.cancelAll(closing: true) } else { request.cancel() }
        await #expect(throws: PactCoreError.outcomeUnknown) { try await request.value }
    }

    @Test func cancelledQueuedWorkDoesNotWaitForTheWorkerOrEnterRust() async {
        let queue = DispatchQueue(label: "test.blocked")
        queue.suspend()
        defer { queue.resume() }
        let call = BlockingCall<Int>()
        let request = Task.immediate {
            try await call.run(on: queue) {
                Issue.record("Cancelled work ran")
                return 1
            }
        }
        request.cancel()
        await #expect(throws: PactCoreError.cancelled) { try await request.value }
    }

    /// The test drains the worker while it still owns the actor that receives the result.
    @Test @MainActor func lockBetweenWorkerCompletionAndDeliveryRejectsTheValue() async {
        let actions = Authorizations<String>()
        let completed = Mutex(false)
        CoreQueues.authorization.suspend()
        let request = Task.immediate { @MainActor in
            try await actions.run {
                completed.withLock { $0 = true }
                return "Private label"
            }
        }
        CoreQueues.authorization.resume()
        CoreQueues.authorization.sync {}
        let finished = completed.withLock { $0 }
        #expect(finished)
        actions.cancelAll(closing: true)
        await #expect(throws: PactCoreError.cancelled) { try await request.value }
    }

    @Test @MainActor func cancellationBeforeRegistrationDoesNotStartAProbe() async {
        let storage = PromptStorage()
        let request = Task { @MainActor in
            try await RustPactCore().probeSecureStorage(storage, policy: .userPresence)
        }
        request.cancel()
        await #expect(throws: PactCoreError.cancelled) { try await request.value }
        let interrupted = storage.cancelled.withLock { $0 }
        #expect(!interrupted)
        #expect(!storage.contains(.storageProbe))
    }

    @Test(arguments: [false, true])
    @MainActor func cancellationRetiresTheRustVaultWhileACallbackIsActive(lock: Bool) async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let storage = PromptStorage()
        let vault = try RustPactVault(
            directory: directory.path,
            storage: storage,
            readBootTime: { nil },
            protectFiles: storage.waitForCancellation
        )
        let request = Task { try await vault.perform(.create) }
        defer { request.cancel() }
        for await _ in storage.entered.stream { break }
        if lock { try vault.lock() } else { request.cancel() }
        await #expect(throws: PactCoreError.cancelled) { try await request.value }
        await #expect(throws: PactCoreError.locked) { try await vault.perform(.unlock) }
        let interrupted = storage.cancelled.withLock { $0 }
        #expect(interrupted)
        #expect(!storage.contains(.vaultDekA))
    }
}
