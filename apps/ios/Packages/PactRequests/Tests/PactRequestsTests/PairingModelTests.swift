// SPDX-License-Identifier: MPL-2.0

import Foundation
import Synchronization
import Testing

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

/// A pairing session with a script. The peer's offer is "B-OFFER", its
/// introduction "B-INTRO". The reader of each exchange has three parts.
nonisolated final class FakePairingSession: PairingSession {
    struct State {
        var calls: [String] = []
        var names: [String?] = []
        var locks = 0
        var readers: [FakeQrReader] = []
        var compareResult: Result<PairingCode, PairingFailure> = .success(
            PairingCode(position: 1, total: 2, groups: ["AB12", "CD34"], deviceName: "Peer iPhone")
        )
        var inspectResult: Result<PairingCode, PairingFailure> = .success(
            PairingCode(position: 2, total: 2, groups: ["EF56", "GH78"], deviceName: "Peer iPhone")
        )
        var pairResult: Result<Void, PairingFailure> = .success(())
        var offerResult: Result<Data, PairingFailure> = .success(Data("A-OFFER".utf8))
    }

    let state = Mutex(State())
    /// With `gated`, the offer waits until the test yields to `gate`.
    let gated: Bool
    let gate = AsyncStream<Void>.makeStream()

    init(gated: Bool = false) {
        self.gated = gated
    }

    var calls: [String] { state.withLock { $0.calls } }
    var names: [String?] { state.withLock { $0.names } }
    var locks: Int { state.withLock { $0.locks } }

    private func record(_ call: String) {
        state.withLock { $0.calls.append(call) }
    }

    /// A stand-in for the rule of the core: white space only.
    func normalizedDeviceName(_ raw: String) -> String? {
        let name = raw.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        return name.isEmpty ? nil : name
    }

    func offer(deviceName: String?) async throws(PairingFailure) -> Data {
        record("offer")
        state.withLock { $0.names.append(deviceName) }
        if gated {
            for await _ in gate.stream { break }
        }
        return try state.withLock { $0.offerResult }.get()
    }

    func compare(peer: Data) async throws(PairingFailure) -> PairingCode {
        record("compare \(String(decoding: peer, as: UTF8.self))")
        return try state.withLock { $0.compareResult }.get()
    }

    func introduce() async throws(PairingFailure) -> Data {
        record("introduce")
        return Data("A-INTRO".utf8)
    }

    func inspect(introduction: Data) async throws(PairingFailure) -> PairingCode {
        record("inspect \(String(decoding: introduction, as: UTF8.self))")
        return try state.withLock { $0.inspectResult }.get()
    }

    func pair() async throws(PairingFailure) {
        record("pair")
        try state.withLock { $0.pairResult }.get()
    }

    func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
        record("parts \(String(decoding: bytes, as: UTF8.self))")
        return FakeQrParts(prefix: message == .offer ? "A-O" : "A-I", total: 4)
    }

    func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
        record("reader \(message)")
        let reader =
            message == .offer
            ? FakeQrReader(prefix: "B-O", total: 3, message: Data("B-OFFER".utf8))
            : FakeQrReader(prefix: "B-I", total: 3, message: Data("B-INTRO".utf8))
        state.withLock { $0.readers.append(reader) }
        return reader
    }

    func lock() {
        state.withLock {
            $0.locks += 1
            $0.calls.append("lock")
        }
    }
}

@MainActor
struct PairingModelTests {
    let session = FakePairingSession()
    let exits = Exits()

    final class Exits {
        var count = 0
    }

    /// A model whose part cycle never moves, unless a test asks for it.
    func makeModel(
        sleep: @escaping @Sendable (Duration) async -> Void = { _ in
            try? await Task.sleep(for: .seconds(3600))
        }
    ) -> PairingModel {
        let exits = exits
        return PairingModel(session: session, sleep: sleep) { exits.count += 1 }
    }

    /// Scans all parts of the reader of `exchange`.
    static func scanAll(_ model: PairingModel, exchange: Int) async {
        let prefix = exchange == 1 ? "B-O" : "B-I"
        for number in 1...3 { await model.scanned("\(prefix)\(number)") }
    }

    @Test func theFullPairingGoesThroughBothExchangesAndTheDecision() async {
        let model = makeModel()
        #expect(model.step == .start)

        await model.start()
        #expect(model.step == .show(exchange: 1, scanned: false))
        #expect(model.part == "A-O1")

        model.scan()
        #expect(model.step == .scan(exchange: 1))
        #expect(model.progress == nil)
        await Self.scanAll(model, exchange: 1)
        #expect(model.step == .show(exchange: 1, scanned: true))
        #expect(model.part == "A-O2")

        model.otherScanned()
        let first = PairingCode(
            position: 1,
            total: 2,
            groups: ["AB12", "CD34"],
            deviceName: "Peer iPhone"
        )
        #expect(model.step == .compare(first))
        #expect(model.part == nil)

        await model.codesMatch()
        #expect(model.step == .show(exchange: 2, scanned: false))
        #expect(model.part == "A-I1")
        model.scan()
        await Self.scanAll(model, exchange: 2)
        model.otherScanned()
        let second = PairingCode(
            position: 2,
            total: 2,
            groups: ["EF56", "GH78"],
            deviceName: "Peer iPhone"
        )
        #expect(model.step == .compare(second))

        await model.codesMatch()
        #expect(model.step == .confirm(second))
        await model.add()
        #expect(model.step == .waiting)
        #expect(!model.canClose)
        model.done()

        #expect(exits.count == 1)
        #expect(session.locks == 0)
        #expect(
            session.calls == [
                "offer", "parts A-OFFER", "reader offer", "compare B-OFFER",
                "introduce", "parts A-INTRO", "reader introduction", "inspect B-INTRO", "pair",
            ]
        )
    }

    @Test func theOtherPhoneCannotBeConfirmedBeforeThisPhoneScanned() async {
        let model = makeModel()
        await model.start()
        model.otherScanned()
        #expect(model.step == .show(exchange: 1, scanned: false))
    }

    @Test func showMyCodeKeepsThePartsOfTheReader() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("B-O1")
        #expect(model.progress == QrProgress(read: 1, total: 3, complete: false))

        model.showCode()
        #expect(model.step == .show(exchange: 1, scanned: false))
        #expect(model.part == "A-O2")

        model.scan()
        #expect(model.progress == QrProgress(read: 1, total: 3, complete: false))
        await model.scanned("B-O2")
        await model.scanned("B-O3")
        #expect(model.step == .show(exchange: 1, scanned: true))
        #expect(session.calls.filter { $0.hasPrefix("reader") }.count == 1)
        #expect(session.state.withLock { $0.readers.first?.state.withLock { $0.resets } } == 0)
    }

    @Test func anIgnoredTextShowsTheCountOfTheReader() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("NOT A PART")
        #expect(model.progress == nil)
        await model.scanned("B-O1")
        await model.scanned("B-O2")
        #expect(model.progress?.read == 2)

        await model.scanned("WRONG")
        #expect(model.progress == nil)
        #expect(model.step == .scan(exchange: 1))
    }

    @Test func manyIgnoredTextsStartTheReaderAgain() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("B-O1")
        for _ in 0..<PairingModel.ignoredScanLimit { await model.scanned("NOT A PART") }
        let resets = session.state.withLock { $0.readers.first?.state.withLock { $0.resets } }
        #expect(resets == 1)
        #expect(model.progress == nil)
        #expect(model.step == .scan(exchange: 1))
    }

    @Test func differentCodesStopThePairingAndLockTheSessionAtOnce() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await Self.scanAll(model, exchange: 1)
        model.otherScanned()
        model.codesDiffer()
        #expect(model.step == .stopped(.mismatch))
        #expect(model.part == nil)
        #expect(session.locks == 1)

        model.startAgain()
        #expect(model.step == .start)
        #expect(session.locks == 1)
        #expect(exits.count == 0)
    }

    @Test func aRejectedCodeStopsWithTheCodeText() async {
        session.state.withLock { $0.compareResult = .failure(.rejected) }
        let model = makeModel()
        await model.start()
        model.scan()
        await Self.scanAll(model, exchange: 1)
        #expect(model.step == .stopped(.code))
        #expect(session.locks == 1)
    }

    @Test func aFailedInspectionStopsWithTheFailureText() async {
        session.state.withLock { $0.inspectResult = .failure(.failure) }
        let model = makeModel()
        await model.start()
        model.scan()
        await Self.scanAll(model, exchange: 1)
        model.otherScanned()
        await model.codesMatch()
        model.scan()
        await Self.scanAll(model, exchange: 2)
        #expect(model.step == .stopped(.failure))
        #expect(session.locks == 1)
    }

    @Test func aFailedPairStopsAndSavesNothingOnThisPhone() async {
        session.state.withLock { $0.pairResult = .failure(.failure) }
        let model = makeModel()
        await Self.reachTheDecision(model)
        await model.add()
        #expect(model.step == .stopped(.failure))
        #expect(session.locks == 1)
    }

    @Test func anUncertainCommitRequiresCheckingTheSavedContactBeforeRetry() async {
        session.state.withLock { $0.pairResult = .failure(.outcomeUnknown) }
        let model = makeModel()
        await Self.reachTheDecision(model)
        await model.add()
        model.startAgain()
        #expect(model.step == .stopped(.outcomeUnknown))
        #expect(session.locks == 1)
    }

    @Test func cancellingTheDecisionReturnsToTheSecondComparison() async {
        let model = makeModel()
        await Self.reachTheDecision(model)
        model.cancelConfirm()
        #expect(
            model.step
                == .compare(
                    PairingCode(
                        position: 2,
                        total: 2,
                        groups: ["EF56", "GH78"],
                        deviceName: "Peer iPhone"
                    )
                )
        )
        #expect(!session.calls.contains("pair"))
    }

    /// The inbox locks while the offer runs: the model is dropped, and the
    /// offer that returns later starts no cycle of the parts.
    @Test func anOfferAfterTheDisposeStartsNoCycle() async {
        let session = FakePairingSession(gated: true)
        let model = PairingModel(session: session) {}
        let start = Task { await model.start() }
        while session.calls.isEmpty { await Task.yield() }
        model.dispose()
        session.gate.continuation.yield()
        await start.value
        #expect(model.part == nil)
        #expect(session.calls == ["offer"])
        #expect(session.locks == 0)
    }

    /// A failure that returns after the dispose does not lock the session,
    /// which a new pairing may use already.
    @Test func aFailureAfterTheDisposeDoesNotLockTheSession() async {
        let session = FakePairingSession(gated: true)
        session.state.withLock { $0.offerResult = .failure(.failure) }
        let model = PairingModel(session: session) {}
        let start = Task { await model.start() }
        while session.calls.isEmpty { await Task.yield() }
        model.dispose()
        session.gate.continuation.yield()
        await start.value
        #expect(session.locks == 0)
        #expect(model.step != .stopped(.failure))
    }

    @Test func closeAbandonsThePairingAndLocksTheSession() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("B-O1")
        model.close()
        #expect(session.locks == 1)
        #expect(exits.count == 1)
    }

    @Test func closeAtTheWaitIsDoneAndKeepsTheContact() async {
        let model = makeModel()
        await Self.reachTheDecision(model)
        await model.add()
        model.close()
        #expect(session.locks == 0)
        #expect(exits.count == 1)
    }

    @Test func aDeniedCameraIsOnlyAStateOfTheScanStep() async {
        let model = makeModel()
        await model.start()
        model.setCameraDenied(true)
        #expect(!model.cameraDenied)
        model.scan()
        model.setCameraDenied(true)
        #expect(model.cameraDenied)
        model.showCode()
        #expect(!model.cameraDenied)
    }

    @Test func thePartsChangeInACycle() async throws {
        let model = makeModel(sleep: { _ in try? await Task.sleep(for: .milliseconds(5)) })
        await model.start()
        var seen: Set<String> = []
        for _ in 0..<400 where seen.count < 4 {
            if let part = model.part { seen.insert(part) }
            try await Task.sleep(for: .milliseconds(5))
        }
        #expect(seen == ["A-O1", "A-O2", "A-O3", "A-O4"])
        model.scan()
        let stopped = model.part
        try await Task.sleep(for: .milliseconds(50))
        #expect(model.part == stopped)
    }

    static func reachTheDecision(_ model: PairingModel) async {
        await model.start()
        model.scan()
        await Self.scanAll(model, exchange: 1)
        model.otherScanned()
        await model.codesMatch()
        model.scan()
        await Self.scanAll(model, exchange: 2)
        model.otherScanned()
        await model.codesMatch()
    }
}

@MainActor
struct InboxPairingTests {
    @Test func theInboxOpensThePairingOnlyWithoutAContact() async {
        let requests = FakeRequestSession()
        let model = InboxModel(
            session: requests,
            pairing: FakePairingSession(),
            carrier: CarrierExplanation()
        )
        await model.refresh()
        #expect(!model.canPair)
        model.startPairing()
        #expect(model.pairing == nil)

        requests.state.withLock { $0.contact = false }
        await model.refresh()
        #expect(model.canPair)
        model.startPairing()
        #expect(model.pairing != nil)
    }

    @Test func theInboxHasNoPairingWithoutAPairingSession() async {
        let requests = FakeRequestSession()
        requests.state.withLock { $0.contact = false }
        let model = InboxModel(session: requests, carrier: CarrierExplanation())
        await model.refresh()
        #expect(!model.canPair)
        model.startPairing()
        #expect(model.pairing == nil)
    }

    @Test func theEndOfTheSessionClosesThePairing() async {
        let requests = FakeRequestSession()
        requests.state.withLock { $0.contact = false }
        let model = InboxModel(
            session: requests,
            pairing: FakePairingSession(),
            carrier: CarrierExplanation()
        )
        await model.refresh()
        model.startPairing()
        model.lock()
        #expect(model.pairing == nil)
    }

    @Test func closingThePairingReturnsToTheInbox() async throws {
        let requests = FakeRequestSession()
        requests.state.withLock { $0.contact = false }
        let model = InboxModel(
            session: requests,
            pairing: FakePairingSession(),
            carrier: CarrierExplanation()
        )
        await model.refresh()
        model.startPairing()
        let flow = try #require(model.pairing)
        await flow.start()
        flow.close()
        #expect(model.pairing == nil)
    }
}
