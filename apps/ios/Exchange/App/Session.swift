// SPDX-License-Identifier: MPL-2.0

import Dispatch
import ExchangeBindings
import Foundation
import Synchronization

nonisolated enum Step: Equatable, Sendable {
    case idle
    case offer
    case firstCode(String)
    case introduction
    case secondCode(String)
    case paired
    case waiting(UInt64)
    case review(String, UInt64)
    case sent(Bool)
    case received(String)
}

nonisolated enum Action: Sendable {
    case start, compare, introduce, pair, request, review, accept
    case inspect(android: Bool)
    case reply(Bool)
}

nonisolated final class Session: Sendable {
    private struct State {
        var closed = false
        var files: Files?
        var core: Exchange?
    }

    private static let queue = DispatchQueue(label: "dev.po4yka.pact.exchange")
    private let state = Mutex(State())
    private let signer = Signer()

    func invalidate() {
        let retired = state.withLock { current in
            let previous = current
            current = State(closed: true)
            return previous
        }
        retired.core?.lock()
        signer.invalidate()
        if let files = retired.files {
            Self.queue.async {
                try? files.removePackets()
                try? FileManager.default.removeItem(at: files.journal)
            }
        }
    }

    func run(_ action: Action) async throws -> Step {
        try await withTaskCancellationHandler {
            try Task.checkCancellation()
            let next: Step
            if case .inspect(android: true) = action {
                next = try await inspectAndroid()
            } else {
                next = try await perform { try self.execute(action) }
            }
            try Task.checkCancellation()
            guard !state.withLock({ $0.closed }) else { throw ExchangeError.Cancelled }
            return next
        } onCancel: {
            self.invalidate()
        }
    }

    private func perform<T: Sendable>(
        _ operation: @escaping @Sendable () throws -> T
    ) async throws -> T {
        try await withCheckedThrowingContinuation { caller in
            Self.queue.async {
                caller.resume(with: Result(catching: operation))
            }
        }
    }

    private func inspectAndroid() async throws -> Step {
        let (digest, packet) = try await perform {
            guard let files = self.state.withLock({ $0.files }) else {
                throw ExchangeError.Cancelled
            }
            let digest = try files.read(.digest)
            guard digest.count == 32 else { throw ExchangeError.Storage }
            return (digest, try files.read(.packet))
        }
        try Task.checkCancellation()
        let list = try await Revocations.fetch()
        try Task.checkCancellation()
        return try await perform {
            guard let core = self.state.withLock({ $0.core }) else {
                throw ExchangeError.Cancelled
            }
            try core.trust(
                appDigest: digest,
                status: list.body,
                fetchedAt: list.timestamp,
                maxAge: list.maxAge
            )
            return .secondCode(try core.inspect(introduction: packet))
        }
    }

    private func start() throws -> Step {
        guard state.withLock({ !$0.closed && $0.core == nil }) else {
            throw ExchangeError.Cancelled
        }
        try signer.checkHardware()
        let files = try Files()
        let core = try Exchange(native: signer, directory: files.journal.path)
        let active = state.withLock { current in
            if current.closed { return false }
            current.files = files
            current.core = core
            return true
        }
        guard active else {
            core.lock()
            throw ExchangeError.Cancelled
        }
        try files.verifyJournal()
        try publish(core.offer(), handoff: false)
        return .offer
    }

    private func publish(_ bytes: Data, handoff: Bool) throws {
        let snapshot = state.withLock { $0 }
        guard let files = snapshot.files, let core = snapshot.core else {
            throw ExchangeError.Cancelled
        }
        try files.stage(bytes)
        if handoff { try core.handoff(packet: bytes) }
        try state.withLock {
            guard $0.core === core else { throw ExchangeError.Cancelled }
            try files.publish()
        }
    }

    private func execute(_ action: Action) throws -> Step {
        if case .start = action { return try start() }
        let snapshot = state.withLock { $0 }
        guard let files = snapshot.files, let core = snapshot.core else {
            throw ExchangeError.Cancelled
        }
        switch action {
        case .start: throw ExchangeError.Rejected
        case .compare:
            return .firstCode(try core.compare(peer: files.read(.packet)))
        case .introduce:
            try publish(core.introduce(), handoff: false)
            return .introduction
        case .inspect(android: true): throw ExchangeError.Rejected
        case .inspect(android: false):
            return .secondCode(try core.inspect(introduction: files.read(.packet)))
        case .pair:
            try core.pair()
            return .paired
        case .request:
            let packet = try core.request()
            let expiry = try core.deadlineSeconds()
            try publish(packet, handoff: true)
            return .waiting(expiry)
        case .review:
            let text = try core.review(capsule: files.read(.packet))
            return .review(text, try core.deadlineSeconds())
        case .reply(let yes):
            try publish(core.reply(approve: yes), handoff: true)
            return .sent(yes)
        case .accept:
            return .received(try core.accept(capsule: files.read(.packet)))
        }
    }
}

extension Session {
    static func explanation(for error: any Error) -> String {
        switch error {
        case is InvalidStatus, is URLError:
            "The test could not get fresh revocation data from Google. The session ended."
        case ExchangeError.InternalFailure:
            "The operation failed. Start a new test."
        case ExchangeError.Unavailable:
            "Check the device passcode and Secure Enclave support for P-256 and ML-DSA-87. The test ended."
        case ExchangeError.Cancelled, is CancellationError:
            "Authorization was cancelled. The test ended."
        case ExchangeError.Stale:
            "The request or session is no longer current. Start another test."
        case ExchangeError.Storage, is CocoaError:
            "The test could not read or write a protected file. Check the files and start again."
        default:
            "Pact rejected the exchange. Start a new test with both devices."
        }
    }
}
