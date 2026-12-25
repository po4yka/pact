// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Synchronization
import Testing

@testable import PactRequests

@MainActor
struct PairingModelTests {
    let session = FakePairingSession()
    let exits = Exits()

    final class Exits {
        var count = 0
    }

    /// A model whose part cycle never moves, unless a test asks for it.
    func makeModel(
        contacts: [SavedContact] = [],
        sleep: @escaping @Sendable (Duration) async -> Void = { _ in
            try? await Task.sleep(for: .seconds(3600))
        }
    ) -> PairingModel {
        let exits = exits
        return PairingModel(session: session, contacts: contacts, sleep: sleep) {
            exits.count += 1
        }
    }

    private func show(_ stage: PairingStage, initiator: Bool = true) -> PairingStep {
        .show(FakePairingSession.progress(stage, initiator: initiator))
    }

    private func review(_ stage: PairingStage, initiator: Bool = true) -> PairingStep {
        .review(FakePairingSession.progress(stage, initiator: initiator))
    }

    /// Scans all parts of the code `code` of the other phone.
    static func scan(_ model: PairingModel, _ code: Int) async {
        if code > 1 { model.scan() }
        for number in 1...3 { await model.scanned("B-\(code)-\(number)") }
    }

    /// The steps of the phone that shows the first code, up to its last code.
    static func startAndShowTheLastCode(_ model: PairingModel) async {
        await model.start()
        await scan(model, 2)
        await model.confirm()
        await scan(model, 4)
        await model.confirm()
    }

    @Test func theStartingPhoneShowsThreeCodesAndConfirmsTwoTimes() async {
        let model = makeModel()
        await model.start()
        #expect(model.step == show(.offer))
        #expect(model.part == "A-1-1")

        model.scan()
        #expect(model.step == .scan(2))
        #expect(model.progress == nil)
        for number in 1...3 { await model.scanned("B-2-\(number)") }
        #expect(model.step == review(.review))
        #expect(model.part == nil)

        await model.confirm()
        #expect(model.step == show(.confirmation))
        #expect(model.part == "A-3-1")
        await Self.scan(model, 4)
        #expect(model.step == review(.finish))

        await model.confirm()
        #expect(model.step == show(.complete))
        #expect(model.part == "A-5-1")
        model.scan()
        #expect(model.step == show(.complete))
        await model.finish()

        #expect(exits.count == 1)
        #expect(
            session.calls == [
                "start", "show A-1 offer", "scan B-2 offer", "receive B-2", "confirm",
                "show A-3 confirmation", "scan B-4 confirmation", "receive B-4", "confirm",
                "show A-5 confirmation", "close",
            ]
        )
    }

    @Test func theOtherPhoneShowsTwoCodesAndConfirmsOneTime() async {
        let model = makeModel()
        model.join()
        #expect(model.step == .scan(1))
        await Self.scan(model, 1)
        #expect(model.step == show(.offer, initiator: false))
        await Self.scan(model, 3)
        #expect(model.step == review(.review, initiator: false))
        await model.confirm()
        await Self.scan(model, 5)
        #expect(
            model.step == .added(FakePairingSession.progress(.complete, initiator: false))
        )
        #expect(!model.inProgress)
        #expect(!model.hasClose)
        await model.finish()

        #expect(exits.count == 1)
        #expect(session.locks == 0)
        #expect(
            session.calls == [
                "scan B-1 offer", "join B-1", "show A-2 offer", "scan B-3 confirmation",
                "receive B-3", "confirm", "show A-4 confirmation", "scan B-5 confirmation",
                "receive B-5",
            ]
        )
    }

    @Test(arguments: [PairingStage.offer, .review, .confirmation, .finish, .complete])
    func anInterruptedPairingContinuesFromTheSavedStep(stage: PairingStage) async {
        let saved = FakePairingSession.progress(stage)
        session.state.withLock { $0.saved = saved }
        let model = makeModel()
        await model.resume()
        #expect(
            model.step == (stage == .review || stage == .finish ? .review(saved) : .show(saved))
        )
        #expect(model.deviceName == nil)
    }

    @Test func aWrongCodeShowsTheSameStepAgainAndLocksNothing() async {
        let model = makeModel()
        await model.start()
        session.state.withLock { $0.failures = [.rejected] }
        await Self.scan(model, 2)
        #expect(model.step == show(.offer))
        #expect(model.notice == .offer)
        #expect(model.part != nil)
        #expect(session.locks == 0)

        await Self.scan(model, 2)
        #expect(model.step == review(.review))
        #expect(model.notice == nil)

        await model.confirm()
        session.state.withLock { $0.failures = [.rejected] }
        await Self.scan(model, 4)
        #expect(model.step == show(.confirmation))
        #expect(model.notice == .code)
    }

    /// The core refuses the answer before the first code, so the text names no code.
    @Test(arguments: [PairingFailure.rejected, .unavailable])
    func aRefusedAnswerReturnsToTheQuestion(failure: PairingFailure) async {
        let model = makeModel()
        session.state.withLock { $0.failures = [failure] }
        await model.start()
        #expect(model.step == .start)
        #expect(model.notice == .refused)
        #expect(session.locks == 0)
        await model.start()
        #expect(model.step == show(.offer))
        #expect(model.notice == nil)
    }

    @Test func aRejectedConfirmationStopsBecauseNoScanCanCorrectIt() async {
        let model = makeModel()
        await model.start()
        await Self.scan(model, 2)
        session.state.withLock { $0.failures = [.rejected] }
        await model.confirm()
        #expect(model.step == .stopped(.failure))
        #expect(model.notice == nil)
        #expect(session.locks == 1)
    }

    @Test func aFirstCodeThatDoesNotFitTheAnswerReturnsToTheQuestion() async {
        let contact = savedContact(1)
        let model = makeModel(contacts: [contact])
        model.person.select(.unknown)
        model.join()
        session.state.withLock { $0.failures = [.rejected] }
        await Self.scan(model, 1)
        #expect(model.step == .start)
        #expect(model.notice == .person)
        #expect(session.locks == 0)

        model.person.select(.newPhone)
        model.join()
        #expect(model.notice == nil)
        await Self.scan(model, 1)
        #expect(model.step == show(.offer, initiator: false))
        #expect(
            session.state.withLock { $0.choices } == [.newContact, .replaceContact(contact.id)]
        )
    }

    /// The user must answer the question about the person each time. No answer is selected before.
    @Test func thePairingDoesNotStartWithoutACompleteAnswer() async {
        let model = makeModel(contacts: [savedContact(1), savedContact(2)])
        await model.start()
        model.join()
        #expect(model.step == .start)
        #expect(session.calls.isEmpty)

        model.person.select(.samePhone)
        await model.start()
        #expect(session.calls.isEmpty)
        model.person.select(savedContact(2))
        await model.start()
        #expect(
            session.state.withLock { $0.choices } == [.changeRelationship(savedContact(2).id)]
        )
    }

    @Test func aCancelledPromptKeepsTheConfirmation() async {
        let model = makeModel()
        await model.start()
        await Self.scan(model, 2)
        session.state.withLock { $0.failures = [.cancelled] }
        await model.confirm()
        #expect(model.step == review(.review))
        #expect(model.notice == .cancelled)
        #expect(session.locks == 0)
        await model.confirm()
        #expect(model.step == show(.confirmation))
        #expect(model.notice == nil)
    }

    @Test func aFailurePausesThePairingWithoutLosingTheStep() async {
        let model = makeModel()
        await model.start()
        await Self.scan(model, 2)
        session.state.withLock { $0.failures = [.failure] }
        await model.confirm()
        #expect(model.step == .stopped(.failure))
        #expect(session.locks == 1)
        #expect(!session.calls.contains("close"))

        await model.startAgain()
        #expect(model.step == review(.review))
        #expect(exits.count == 0)
    }

    @Test func anUncertainCommitNeedsANewUnlock() async {
        let model = makeModel()
        await model.start()
        await Self.scan(model, 2)
        session.state.withLock { $0.failures = [.outcomeUnknown] }
        await model.confirm()
        await model.startAgain()
        #expect(model.step == .stopped(.outcomeUnknown))
        #expect(session.locks == 1)
        await model.close()
        #expect(exits.count == 1)
        #expect(!session.calls.contains("close"))
    }
}

/// The scan step, the cycle of the parts, and the end of the flow.
extension PairingModelTests {
    @Test func showMyCodeKeepsThePartsOfTheReader() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("B-2-1")
        #expect(model.progress == QrProgress(read: 1, total: 3, complete: false))

        model.showCode()
        #expect(model.step == show(.offer))
        #expect(model.part == "A-1-2")

        model.scan()
        #expect(model.progress == QrProgress(read: 1, total: 3, complete: false))
        await model.scanned("B-2-2")
        await model.scanned("B-2-3")
        #expect(model.step == review(.review))
        #expect(session.calls.filter { $0.hasPrefix("scan") }.count == 1)
        #expect(session.state.withLock { $0.readers.first?.state.withLock { $0.resets } } == 0)
    }

    @Test func theFirstScanCanGoBackToTheStart() {
        let model = makeModel()
        model.join()
        model.showCode()
        #expect(model.step == .start)
    }

    @Test func anIgnoredTextShowsTheCountOfTheReader() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("NOT A PART")
        #expect(model.progress == nil)
        await model.scanned("B-2-1")
        await model.scanned("B-2-2")
        #expect(model.progress?.read == 2)

        await model.scanned("WRONG")
        #expect(model.progress == nil)
        #expect(model.step == .scan(2))
    }

    @Test func manyIgnoredTextsStartTheReaderAgain() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("B-2-1")
        for _ in 0..<PairingModel.ignoredScanLimit { await model.scanned("NOT A PART") }
        let resets = session.state.withLock { $0.readers.first?.state.withLock { $0.resets } }
        #expect(resets == 1)
        #expect(model.progress == nil)
        #expect(model.step == .scan(2))
    }

    /// The inbox locks while the start runs: the model is dropped, and the
    /// step that returns later starts no cycle of the parts.
    @Test func aStepAfterTheDisposeStartsNoCycle() async {
        let session = FakePairingSession(gated: true)
        let model = PairingModel(session: session) {}
        let start = Task { await model.start() }
        while session.calls.isEmpty { await Task.yield() }
        model.dispose()
        session.gate.continuation.yield()
        await start.value
        #expect(model.part == nil)
        #expect(session.calls == ["gate", "start"])
        #expect(session.locks == 0)
    }

    /// A failure that returns after the dispose does not lock the session,
    /// which a new pairing may use already.
    @Test func aFailureAfterTheDisposeDoesNotLockTheSession() async {
        let session = FakePairingSession(gated: true)
        session.state.withLock { $0.failures = [.failure] }
        let model = PairingModel(session: session) {}
        let start = Task { await model.start() }
        while session.calls.isEmpty { await Task.yield() }
        model.dispose()
        session.gate.continuation.yield()
        await start.value
        #expect(session.locks == 0)
        #expect(model.step != .stopped(.failure))
    }

    @Test func closeDropsAnUnfinishedPairingAndKeepsTheSessionOpen() async {
        let model = makeModel()
        await model.start()
        model.scan()
        await model.scanned("B-2-1")
        #expect(model.losesPairing)
        await model.close()
        #expect(session.calls.last == "close")
        #expect(session.locks == 0)
        #expect(exits.count == 1)
    }

    /// The pairing is still in the journal, so the screen must not go away without a word.
    @Test func aFailedCloseStopsAndLocks() async {
        let model = makeModel()
        await model.start()
        session.state.withLock { $0.failures = [.failure] }
        await model.close()
        #expect(model.step == .stopped(.failure))
        #expect(session.locks == 1)
        #expect(exits.count == 0)
        await model.startAgain()
        #expect(model.step == show(.offer))
    }

    @Test func closeAtTheLastCodeKeepsItForTheOtherPhone() async {
        let model = makeModel()
        await Self.startAndShowTheLastCode(model)
        #expect(model.step == show(.complete))
        #expect(!model.losesPairing)
        await model.close()
        #expect(!session.calls.contains("close"))
        #expect(exits.count == 1)
        let again = makeModel()
        await again.resume()
        #expect(again.step == show(.complete))
    }

    @Test func aLockPausesOnlyAPairingWithASavedStep() async {
        let model = makeModel()
        model.join()
        #expect(model.inProgress)
        #expect(!model.pauses)
        await Self.scan(model, 1)
        #expect(model.pauses)
    }

    @Test(arguments: [(nil, false), ("Phone", true), ("Phone", false)] as [(String?, Bool)])
    func onlyANewLinkWithTheSamePhoneAddsNoContact(replaced: String?, blocks: Bool) async {
        let contact = savedContact(1)
        session.state.withLock {
            $0.saved = PairingProgress(
                initiator: false,
                stage: .complete,
                replacedName: replaced,
                blocksReplaced: blocks,
                contact: contact
            )
        }
        let model = makeModel()
        await model.resume()
        #expect(model.added == (replaced != nil && !blocks ? nil : contact.id))
    }

    @Test func closeBeforeTheFirstCodeDropsNothing() async {
        let model = makeModel()
        #expect(!model.losesPairing)
        await model.close()
        #expect(session.calls.isEmpty)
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
        #expect(seen == ["A-1-1", "A-1-2", "A-1-3", "A-1-4"])
        model.scan()
        let stopped = model.part
        try await Task.sleep(for: .milliseconds(50))
        #expect(model.part == stopped)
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
        await flow.close()
        #expect(model.pairing == nil)
    }
}
