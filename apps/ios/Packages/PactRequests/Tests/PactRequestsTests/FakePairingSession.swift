// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Synchronization

@testable import PactRequests

/// The parts of a fake transfer: "<prefix>1" to "<prefix><total>", in a cycle.
nonisolated final class FakeQrParts: QrParts {
    private let prefix: String
    private let total: Int
    private let index = Mutex(0)

    init(prefix: String, total: Int) {
        self.prefix = prefix
        self.total = total
    }

    func next() throws(PairingFailure) -> String {
        let value = index.withLock { index in
            defer { index = (index + 1) % total }
            return index + 1
        }
        return "\(prefix)\(value)"
    }
}

/// A fake reader. Its parts are "<prefix>1" to "<prefix><total>". It
/// ignores every other text; "WRONG" plays a last part with a wrong
/// message: the reader drops all its parts.
nonisolated final class FakeQrReader: QrReader {
    struct State {
        var read: Set<Int> = []
        var resets = 0
    }

    let prefix: String
    let total: Int
    let payload: Data
    let state = Mutex(State())

    init(prefix: String, total: Int, message: Data) {
        self.prefix = prefix
        self.total = total
        self.payload = message
    }

    func receive(_ text: String) throws(PairingFailure) -> QrProgress? {
        if text == "WRONG" {
            state.withLock { $0.read = [] }
            return nil
        }
        guard text.hasPrefix(prefix), let number = Int(text.dropFirst(prefix.count)),
            (1...total).contains(number)
        else { return nil }
        state.withLock { _ = $0.read.insert(number) }
        return try progress()
    }

    func progress() throws(PairingFailure) -> QrProgress {
        let read = state.withLock { $0.read.count }
        return QrProgress(read: read, total: read == 0 ? 0 : total, complete: read == total)
    }

    func message() throws(PairingFailure) -> Data? {
        state.withLock { $0.read.count == total } ? payload : nil
    }

    func reset() throws(PairingFailure) {
        state.withLock {
            $0.read = []
            $0.resets += 1
        }
    }
}

/// A pairing session that follows the sequence of the core. The codes of this phone are "A-1" to
/// "A-5", and the codes of the other phone "B-1" to "B-5". A failure keeps the saved step.
nonisolated final class FakePairingSession: PairingSession {
    struct State {
        var calls: [String] = []
        var names: [String?] = []
        var choices: [PairingChoice] = []
        var locks = 0
        var readers: [FakeQrReader] = []
        /// The step that the journal has.
        var saved: PairingProgress?
        /// The failures of the next calls that change the step.
        var failures: [PairingFailure] = []
    }

    let state = Mutex(State())
    /// With `gated`, the start waits until the test yields to `gate`.
    let gated: Bool
    let gate = AsyncStream<Void>.makeStream()

    init(gated: Bool = false) {
        self.gated = gated
    }

    var calls: [String] { state.withLock { $0.calls } }
    var names: [String?] { state.withLock { $0.names } }
    var locks: Int { state.withLock { $0.locks } }

    /// The step of a phone with the values that the core gives in it.
    static func progress(
        _ stage: PairingStage,
        initiator: Bool = true,
        replacing: String? = nil
    ) -> PairingProgress {
        var draft = PairingProgress(initiator: initiator, stage: stage)
        if let code = draft.shownCode {
            draft = PairingProgress(
                initiator: initiator,
                stage: stage,
                packet: Data("A-\(code)".utf8)
            )
        }
        let known = stage != .offer
        return PairingProgress(
            initiator: initiator,
            stage: stage,
            packet: draft.packet,
            peerName: known || !initiator ? "Peer iPhone" : nil,
            peerVerified: known && (!initiator || stage == .finish || stage == .complete),
            replacedName: replacing,
            blocksReplaced: replacing != nil,
            permissions: known
                ? [
                    PairingPermission(intent: .contactCheck, deferred: true),
                    PairingPermission(intent: .claimConfirmation, deferred: false),
                ] : [],
            prompts: stage == .review ? (initiator ? 4 : 6) : stage == .finish ? 2 : 0
        )
    }

    private func advance(
        _ call: String,
        _ next: (PairingProgress?) -> PairingProgress?
    ) throws(PairingFailure) -> PairingProgress {
        let result: Result<PairingProgress, PairingFailure> = state.withLock {
            $0.calls.append(call)
            if !$0.failures.isEmpty { return .failure($0.failures.removeFirst()) }
            guard let progress = next($0.saved) else { return .failure(.rejected) }
            $0.saved = progress
            return .success(progress)
        }
        return try result.get()
    }

    /// A stand-in for the rule of the core: white space only.
    func normalizedDeviceName(_ raw: String) -> String? {
        let name = raw.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        return name.isEmpty ? nil : name
    }

    func currentPairing() async throws(PairingFailure) -> PairingProgress? {
        state.withLock { $0.saved }
    }

    func startPairing(
        deviceName: String?,
        choice: PairingChoice
    ) async throws(PairingFailure) -> PairingProgress {
        state.withLock {
            $0.names.append(deviceName)
            $0.choices.append(choice)
            if gated { $0.calls.append("gate") }
        }
        if gated {
            for await _ in gate.stream { break }
        }
        return try advance("start") { _ in Self.progress(.offer) }
    }

    func joinPairing(
        deviceName: String?,
        choice: PairingChoice,
        packet: Data
    ) async throws(PairingFailure) -> PairingProgress {
        state.withLock {
            $0.names.append(deviceName)
            $0.choices.append(choice)
        }
        return try advance("join \(String(decoding: packet, as: UTF8.self))") { _ in
            Self.progress(.offer, initiator: false)
        }
    }

    func receivePairing(_ packet: Data) async throws(PairingFailure) -> PairingProgress {
        try advance("receive \(String(decoding: packet, as: UTF8.self))") { saved in
            guard let saved else { return nil }
            switch (saved.stage, saved.initiator) {
            case (.offer, let initiator): return Self.progress(.review, initiator: initiator)
            case (.confirmation, true): return Self.progress(.finish)
            case (.confirmation, false): return Self.progress(.complete, initiator: false)
            default: return nil
            }
        }
    }

    func confirmPairing(reason: String) async throws(PairingFailure) -> PairingProgress {
        try advance("confirm") { saved in
            switch saved?.stage {
            case .review:
                Self.progress(.confirmation, initiator: saved?.initiator == true)
            case .finish: Self.progress(.complete)
            default: nil
            }
        }
    }

    func closePairing() async throws(PairingFailure) {
        let failure = state.withLock { state -> PairingFailure? in
            state.calls.append("close")
            if !state.failures.isEmpty { return state.failures.removeFirst() }
            state.saved = nil
            return nil
        }
        if let failure { throw failure }
    }

    func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
        let code = String(decoding: bytes, as: UTF8.self)
        state.withLock { $0.calls.append("show \(code) \(message)") }
        return FakeQrParts(prefix: "\(code)-", total: 4)
    }

    func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
        state.withLock {
            let code = $0.saved?.shownCode.map { $0 + 1 } ?? 1
            let reader = FakeQrReader(
                prefix: "B-\(code)-",
                total: 3,
                message: Data("B-\(code)".utf8)
            )
            $0.calls.append("scan B-\(code) \(message)")
            $0.readers.append(reader)
            return reader
        }
    }

    func lock() {
        state.withLock {
            $0.locks += 1
            $0.calls.append("lock")
        }
    }
}
