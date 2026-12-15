// SPDX-License-Identifier: MPL-2.0

internal import Dispatch
internal import Synchronization

enum CoreQueues {
    /// Serializes whole probe transactions, including removal of the shared public probe item.
    static let authorization = DispatchQueue(
        label: "dev.po4yka.pact.authorization",
        qos: .userInitiated
    )
    static let information = DispatchQueue(
        label: "dev.po4yka.pact.information",
        qos: .userInitiated
    )
}

/// One synchronous FFI call. The caller suspends while Dispatch runs the entire callback chain.
final class BlockingCall<Value: Sendable>: Sendable {
    private typealias Waiter = CheckedContinuation<Result<Value, PactCoreError>, Never>

    private enum State {
        case idle
        case queued(Waiter)
        case running
        case finished
        case cancelled
    }

    private let state = Mutex(State.idle)
    private let interrupt: @Sendable () -> Void

    init(interrupt: @escaping @Sendable () -> Void = {}) {
        self.interrupt = interrupt
    }

    /// Runs `operation` on `queue`. A cancellation retires the vault even if the worker has not started or has just finished.
    func run(
        on queue: DispatchQueue,
        retire: @Sendable () throws(PactCoreError) -> Void = {},
        _ operation: @escaping @Sendable () throws(PactCoreError) -> Value
    ) async throws(PactCoreError) -> Value {
        let cancellationFailure = Mutex<PactCoreError?>(nil)
        let response = await withTaskCancellationHandler {
            await withCheckedContinuation { (waiter: Waiter) in
                let queued = state.withLock { current in
                    guard case .idle = current else { return false }
                    current = .queued(waiter)
                    return true
                }
                guard queued else {
                    waiter.resume(returning: .failure(.cancelled))
                    return
                }
                queue.async { self.execute(operation) }
            }
        } onCancel: {
            self.cancel()
            do throws(PactCoreError) {
                try retire()
            } catch {
                cancellationFailure.withLock { $0 = error }
            }
        }
        if case .failure(.outcomeUnknown) = response { throw .outcomeUnknown }
        if Task.isCancelled { throw cancellationFailure.withLock { $0 } ?? .cancelled }
        if case .cancelled = state.withLock({ $0 }) { throw .cancelled }
        return try response.get()
    }

    /// Cancels the call. It never resumes a task or invalidates a native context under the state lock.
    func cancel() {
        let previous = state.withLock { current in
            let previous = current
            current = .cancelled
            return previous
        }
        switch previous {
        case .queued(let waiter): waiter.resume(returning: .failure(.cancelled))
        case .running: interrupt()
        case .idle, .finished, .cancelled: break
        }
    }

    /// Runs the operation once. After the start, only the worker resumes the caller, after Rust finishes cleanup.
    private func execute(_ operation: () throws(PactCoreError) -> Value) {
        let waiter = state.withLock { current -> Waiter? in
            guard case .queued(let waiter) = current else { return nil }
            current = .running
            return waiter
        }
        guard let waiter else { return }
        let result = Result(catching: operation)
        state.withLock { if case .running = $0 { $0 = .finished } }
        waiter.resume(returning: result)
    }
}

/// Tracks authorization until the suspended caller accepts its result.
final class Authorizations<Value: Sendable>: Sendable {
    private struct Session {
        var closed = false
        var calls: [ObjectIdentifier: BlockingCall<Value>] = [:]
    }

    private let session = Mutex(Session())

    /// Runs `operation` on the authorization queue. A lock can race the delivery even after Rust has returned, so the call rejects the result of a removed call.
    func run(
        interrupt: @escaping @Sendable () -> Void = {},
        retire: @Sendable () throws(PactCoreError) -> Void = {},
        _ operation: @escaping @Sendable () throws(PactCoreError) -> Value
    ) async throws(PactCoreError) -> Value {
        let call = BlockingCall<Value>(interrupt: interrupt)
        let id = ObjectIdentifier(call)
        let registered = session.withLock { current in
            guard !current.closed else { return false }
            current.calls[id] = call
            return true
        }
        guard registered else { throw .locked }
        defer { session.withLock { $0.calls[id] = nil } }
        let result = try await call.run(on: CoreQueues.authorization, retire: retire, operation)
        guard session.withLock({ $0.calls[id] != nil }), !Task.isCancelled else {
            throw .cancelled
        }
        return result
    }

    func cancelAll(closing: Bool) {
        let pending = session.withLock { current in
            if closing { current.closed = true }
            let pending = current.calls
            current.calls = [:]
            return pending
        }
        for call in pending.values { call.cancel() }
    }
}
