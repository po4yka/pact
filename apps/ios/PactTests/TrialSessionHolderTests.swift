// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactHandover
    import PactRequests
    import Synchronization
    import Testing

    @testable import Pact

    /// A clock that the test moves, and a sleep that waits for the test.
    @MainActor
    final class ManualTime {
        var now = ContinuousClock.now
        private(set) var sleeps: [Duration] = []
        private var waiters: [CheckedContinuation<Void, Never>] = []

        func advance(_ duration: Duration) {
            now = now.advanced(by: duration)
        }

        func sleep(_ duration: Duration) async {
            sleeps.append(duration)
            await withCheckedContinuation { waiters.append($0) }
        }

        /// Lets the started tasks run to their first suspension.
        func settle() async {
            for _ in 0..<20 { await Task.yield() }
        }

        /// Wakes each sleep, as a timer that fires.
        func fire() async {
            let woken = waiters
            waiters = []
            woken.forEach { $0.resume() }
            for _ in 0..<20 { await Task.yield() }
        }
    }

    /// A value that a test changes and a closure reads.
    nonisolated final class TestBox<Value: Sendable>: Sendable {
        private let storage: Mutex<Value>
        init(_ value: Value) { storage = Mutex(value) }
        var value: Value {
            get { storage.withLock { $0 } }
            set { storage.withLock { $0 = newValue } }
        }
        func update(_ body: (inout Value) -> Void) { storage.withLock { body(&$0) } }
    }

    /// Pairs two engines as two devices in person, with the five codes of ADR-049.
    func pairEngines(_ a: any TrialEngine, _ b: any TrialEngine) async throws {
        try await UITestTrial.pair(a, b)
    }

    /// One test per end condition of the trial session (ADR-038).
    @MainActor
    @Suite struct TrialSessionHolderTests {
        let time = ManualTime()
        let signer = PromptFreeTrialSigner()
        let secure = TestBox(true)
        let opened = TestBox(0)

        private func holder(
            limit: Duration = TrialSessionHolder.backgroundIdleLimit,
            signer: PromptFreeTrialSigner? = nil
        ) -> TrialSessionHolder {
            let time = time
            let signer = signer ?? self.signer
            let opened = opened
            let holder = TrialSessionHolder(
                limit: limit,
                now: { time.now },
                sleep: { duration in await time.sleep(duration) },
                open: {
                    opened.update { $0 += 1 }
                    let requests = TrialRequestSession(signer: signer)
                    return TrialSession(
                        model: InboxModel(session: requests, carrier: CarrierExplanation()),
                        requests: requests
                    )
                },
                deviceSecure: { [secure] in secure.value }
            )
            holder.prepare()
            return holder
        }

        /// A session with a contact: an engine paired with a peer.
        private func paired(_ holder: TrialSessionHolder) async throws -> any TrialEngine {
            let session = try #require(holder.session)
            let local = try session.requests.currentEngine()
            let peer = try TrialEngines.make(
                signer: PromptFreeTrialSigner(),
                authorizationPrompts: 2
            )
            try await pairEngines(local, peer)
            await session.model.refresh()
            #expect(session.model.hasContact)
            return peer
        }

        private func inbox(_ holder: TrialSessionHolder) -> InboxModel? {
            if case .inbox(let model) = holder.content { model } else { nil }
        }

        @Test func aBlockedFileDoesNotOpenAContactOrARequestSession() {
            secure.value = false
            let trial = holder()
            let url = URL(fileURLWithPath: "/tmp/blocked.pactinvite")
            #expect(trial.receive(url) == .needsLock)
            #expect(opened.value == 0)
            trial.setCaptured(true)
            secure.value = true
            #expect(trial.receive(url) == .unavailable)
            #expect(opened.value == 0)
            trial.setCaptured(false)
            #expect(trial.receive(url) == .unavailable)
            #expect(opened.value == 1)
        }

        @Test func aSharedCapsuleStaysWhilePactCannotTakeIt() throws {
            let trial = holder()
            let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID()).pact")
            #expect(!trial.receiveShared(file))
            #expect(try SharedCapsule.save(CapsuleText.encode(Data([1])), to: file))
            defer { try? FileManager.default.removeItem(at: file) }
            trial.setCaptured(true)
            #expect(!trial.receiveShared(file))
            trial.setCaptured(false)
            secure.value = false
            #expect(!trial.receiveShared(file))
            #expect(FileManager.default.fileExists(atPath: file.path()))
        }

        @Test func theLimitIsFiveMinutes() {
            #expect(TrialSessionHolder.backgroundIdleLimit == .seconds(300))
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func aBackgroundStayBelowTheLimitKeepsTheContactAndTheInboxState() async throws {
            let holder = holder()
            _ = try await paired(holder)
            let model = try #require(inbox(holder))
            await model.sendContactCheck()
            #expect(model.outgoing)
            holder.enterBackground()
            time.advance(.seconds(299))
            holder.enterForeground()
            #expect(inbox(holder) === model)
            #expect(model.hasContact)
            #expect(model.outgoing)
            #expect(model.textToSend(.request) != nil)
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func aReturnAtExactlyTheLimitEndsTheSession() async throws {
            let holder = holder()
            _ = try await paired(holder)
            holder.enterBackground()
            time.advance(.seconds(300))
            holder.enterForeground()
            #expect(inbox(holder)?.hasContact == false)
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func theTimerEndsTheSessionWhileTheProcessLivesInTheBackground() async throws {
            let holder = holder()
            _ = try await paired(holder)
            holder.enterBackground()
            await time.settle()
            #expect(time.sleeps == [.seconds(300)])
            time.advance(.seconds(120))
            await time.fire()
            #expect(time.sleeps == [.seconds(300), .seconds(180)])
            #expect(inbox(holder)?.hasContact == true)
            time.advance(.seconds(180))
            await time.fire()
            #expect(inbox(holder)?.hasContact == false)
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func anOpenPromptIsCancelledAtBackgroundEntryWhileTheSessionSurvives() async throws {
            let holder = holder(signer: PromptFreeTrialSigner(holdAt: 1))
            let peer = try await paired(holder)
            let model = try #require(inbox(holder))
            await model.paste(CapsuleText.encode(try await peer.requestContactCheck()))
            let flow = try #require(model.flow)
            let decision = Task { await flow.decline() }
            while flow.state != .authorizing(AuthorizationStep(position: 1, total: 2)) {
                await Task.yield()
            }
            holder.enterBackground()
            await decision.value
            #expect(flow.state == .failed(.cancelled))
            #expect(inbox(holder) === model)
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func aManualEndEndsTheSessionAndStopsTheTimer() async throws {
            let holder = holder()
            _ = try await paired(holder)
            holder.enterBackground()
            await time.settle()
            holder.end()
            #expect(inbox(holder)?.hasContact == false)
            holder.enterForeground()
            #expect(time.sleeps == [.seconds(300)])
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func theScreenLockEndsTheSession() async throws {
            let holder = holder()
            _ = try await paired(holder)
            holder.enterBackground()
            holder.end()
            #expect(inbox(holder)?.hasContact == false)
        }

        @Test func aNewHolderAfterProcessDeathHasNoSession() {
            let first = holder()
            #expect(first.session != nil)
            let next = TrialSessionHolder(open: { nil }, deviceSecure: { true })
            #expect(next.session == nil)
            if case .practice = next.content {} else { Issue.record("expected the practice") }
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func aRecordingInProgressEndsTheSessionAndBlocksTheUseOfIt() async throws {
            let holder = holder()
            _ = try await paired(holder)
            let model = try #require(inbox(holder))
            holder.setCaptured(true)
            #expect(!model.hasContact)
            if case .practice = holder.content {} else { Issue.record("expected the practice") }
            holder.setCaptured(false)
            #expect(inbox(holder) === model)
        }

        @Test func aRecordingInProgressBlocksTheOpeningOfASession() {
            let holder = TrialSessionHolder(open: { nil }, deviceSecure: { true })
            holder.setCaptured(true)
            holder.prepare()
            if case .practice = holder.content {} else { Issue.record("expected the practice") }
        }

        @Test func aDeviceWithoutAPasscodeOpensNoSession() {
            secure.value = false
            let holder = holder()
            #expect(holder.session == nil)
            #expect(opened.value == 0)
            if case .passcodeRequired = holder.content {
            } else {
                Issue.record("expected the passcode texts")
            }
        }

        @Test(.enabled(if: TrialEngines.isCompiled))
        func aDeviceThatLosesItsPasscodeEndsTheSessionAndOpensANewOneAfterThePasscodeReturns()
            async throws
        {
            let passcode = TestBox(true)
            let holder = TrialSessionHolder(
                open: {
                    let requests = TrialRequestSession(signer: PromptFreeTrialSigner())
                    return TrialSession(model: InboxModel(session: requests), requests: requests)
                },
                deviceSecure: { passcode.value }
            )
            holder.prepare()
            let first = try #require(inbox(holder))
            passcode.value = false
            holder.enterForeground()
            if case .passcodeRequired = holder.content {
            } else {
                Issue.record("expected the passcode texts")
            }
            #expect(holder.session == nil)
            passcode.value = true
            holder.enterForeground()
            let second = try #require(inbox(holder))
            #expect(second !== first)
        }
    }

    /// The request session over the engine of the core.
    nonisolated final class MemoryJournal: TrialJournal {
        private let state = Mutex(Data())
        let closed = Mutex(false)

        func bootID() -> String { "boot" }
        func load() throws -> Data { state.withLock { $0 } }
        func close() { closed.withLock { $0 = true } }

        func commit(expected: Data, next: Data) throws {
            try state.withLock {
                guard $0 == expected else { throw TrialFailure.stale }
                $0 = next
            }
        }
    }

    @MainActor
    @Suite(.enabled(if: TrialEngines.isCompiled)) struct TrialRequestSessionTests {
        private func saved(_ journal: MemoryJournal) async throws -> (
            session: TrialRequestSession, engine: any SavedTrialEngine
        ) {
            let signer = PromptFreeTrialSigner()
            let engine = try await TrialEngines.persistent(
                signer: signer,
                journal: journal,
                authorizationPrompts: 2
            )
            return (TrialRequestSession(signer: signer, persistent: true, engine: engine), engine)
        }

        @Test func callsThatFailTogetherKeepOneOpenSession() async throws {
            let journal = MemoryJournal()
            let (session, engine) = try await saved(journal)
            async let first: Void = session.replace(engine, after: .cancelled)
            async let second: Void = session.replace(engine, after: .rejected)
            _ = await (first, second)
            #expect(!journal.closed.withLock { $0 })
            _ = try await session.perform(.list, reason: "")
        }

        @Test func anUnknownOutcomeEndsTheSessionThatAParallelFailureReopened() async throws {
            let journal = MemoryJournal()
            let (session, engine) = try await saved(journal)
            await session.replace(engine, after: .cancelled)
            await session.replace(engine, after: .outcomeUnknown)
            #expect(session.engine.withLock { $0 == nil })
            #expect(journal.closed.withLock { $0 })
        }

        @Test func aLockAfterAFailureWins() async throws {
            let journal = MemoryJournal()
            let (session, engine) = try await saved(journal)
            async let recovery: Void = session.replace(engine, after: .cancelled)
            session.lock()
            await recovery
            #expect(session.engine.withLock { $0 == nil })
            #expect(journal.closed.withLock { $0 })
        }

        @Test func aCancelAtTheSecondStepGivesCancelledAndEndsTheSession() async throws {
            let local = TrialRequestSession(signer: PromptFreeTrialSigner(cancelAt: 2))
            let peer = try TrialEngines.make(
                signer: PromptFreeTrialSigner(),
                authorizationPrompts: 2
            )
            let engine = try local.currentEngine()
            try await pairEngines(engine, peer)
            let review = try await local.review(capsule: try await peer.requestContactCheck())
            let steps = TestBox<[AuthorizationStep]>([])
            await #expect(throws: ApprovalError.cancelled) {
                try await local.decide(
                    review,
                    decision: .approve,
                    reason: { _ in "Approve" },
                    progress: { step in steps.update { $0.append(step) } }
                )
            }
            #expect(steps.value == [AuthorizationStep(position: 1, total: 2)])
            #expect(!(await local.hasContact()))
        }

        @Test func onlyInvalidFamilyInputCanBeEditedAfterAPreviewFailure() async throws {
            let local = TrialRequestSession(signer: PromptFreeTrialSigner())
            _ = try local.currentEngine()
            var action = FamilyAction()
            await #expect(throws: RequestFailure()) {
                try await local.previewAction(.family(action))
            }
            action.subject = "Sam"
            action.place = "School"
            action.atUTC = "2030-04-15 16:30"
            let terms = try await local.previewAction(.family(action))
            #expect(terms == .family(action))
            await #expect(throws: RequestFailure(.unavailable)) {
                try await local.previewAction(.device(.admission, relationshipID: Data(count: 32)))
            }
        }

        @Test func aLockedJournalCannotPreviewOrSendAnAction() async {
            let local = TrialRequestSession(signer: PromptFreeTrialSigner(), persistent: true)
            var action = FamilyAction()
            action.subject = "Sam"
            action.place = "School"
            action.atUTC = "2030-04-15 16:30"
            await #expect(throws: RequestFailure(.unavailable)) {
                try await local.previewAction(.family(action))
            }
            await #expect(throws: RequestFailure()) {
                try await local.requestAction(.family(action))
            }
            #expect(!(await local.hasContact()))
        }

        @Test func cancellingAnOutgoingSignatureKeepsItsReason() async throws {
            let local = TrialRequestSession(signer: PromptFreeTrialSigner(cancelAt: 2))
            let peer = TrialRequestSession(signer: PromptFreeTrialSigner())
            try await pairEngines(local.currentEngine(), peer.currentEngine())
            await #expect(throws: RequestFailure(.cancelled)) {
                try await local.request()
            }
            #expect(!(await local.hasContact()))
        }

        @Test func aContactCheckSignsTheRequestAndTheAnswerCompletesIt() async throws {
            let local = TrialRequestSession(signer: PromptFreeTrialSigner())
            let peer = TrialRequestSession(signer: PromptFreeTrialSigner())
            let a = try local.currentEngine()
            let b = try peer.currentEngine()
            try await pairEngines(a, b)
            let request = try await local.request()
            let review = try await peer.review(capsule: request)
            let answer = try await peer.decide(
                review,
                decision: .approve,
                reason: { _ in "Approve" },
                progress: { _ in }
            )
            let outcome = try await local.accept(reply: answer)
            #expect(outcome.decision == .approve)
        }
    }
#endif
