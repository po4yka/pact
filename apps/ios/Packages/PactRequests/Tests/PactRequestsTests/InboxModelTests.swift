// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactHandover
import Synchronization
import Testing

@testable import PactCoreFFI
@testable import PactRequests

/// A session that answers from a script and records each call.
nonisolated final class FakeRequestSession: RequestSession {
    struct State {
        var contact = true
        var calls: [String] = []
        var requestResult: Result<Data, RequestFailure> = .success(Data([1, 1]))
        var reviewResult: Result<ApprovalReview, RequestFailure> = .success(makeReview(prompts: 2))
        var acceptResult: Result<ApprovalOutcome, RequestFailure> = .success(
            ApprovalOutcome(facts: [], headline: nil, decision: .approve)
        )
        var decideResult: Result<Data, ApprovalError> = .success(Data([9, 9]))
        var locks = 0
        /// A failed decision keeps the contact, as after a timeout.
        var keepContact = false
    }

    let state = Mutex(State())

    var calls: [String] { state.withLock { $0.calls } }

    func hasContact() async -> Bool {
        state.withLock { $0.contact }
    }

    func request() async throws(RequestFailure) -> Data {
        try state.withLock {
            $0.calls.append("request")
            if case .failure = $0.requestResult { $0.contact = false }
            return $0.requestResult
        }.get()
    }

    func review(capsule: Data) async throws(RequestFailure) -> ApprovalReview {
        try state.withLock {
            $0.calls.append("review \(capsule.map(String.init).joined(separator: ","))")
            if case .failure = $0.reviewResult { $0.contact = false }
            return $0.reviewResult
        }.get()
    }

    func accept(reply: Data) async throws(RequestFailure) -> ApprovalOutcome {
        try state.withLock {
            $0.calls.append("accept \(reply.map(String.init).joined(separator: ","))")
            if case .failure = $0.acceptResult { $0.contact = false }
            return $0.acceptResult
        }.get()
    }

    func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError) -> Data {
        await progress(AuthorizationStep(position: 1, total: 2))
        return try state.withLock {
            $0.calls.append("decide \(decision)")
            if case .failure = $0.decideResult, !$0.keepContact { $0.contact = false }
            return $0.decideResult
        }.get()
    }

    func lock() {
        state.withLock {
            $0.locks += 1
            $0.contact = false
        }
    }
}

@MainActor
@Suite struct InboxModelTests {
    let session = FakeRequestSession()
    let carrier = CarrierExplanation()
    var model: InboxModel { InboxModel(session: session, carrier: carrier) }

    private func ready() async -> InboxModel {
        let model = model
        await model.refresh()
        return model
    }

    @Test func withoutAContactTheInboxIsEmptyAndHasNoState() async {
        session.state.withLock { $0.contact = false }
        let model = await ready()
        #expect(!model.hasContact)
        #expect(!model.hasSessionState)
    }

    @Test func aFullSizeCapsuleFitsInTheTextLimit() async {
        let packet = Data(repeating: 17, count: 68 * 1024)
        session.state.withLock { $0.requestResult = .success(packet) }
        let model = await ready()
        await model.sendContactCheck()
        #expect(CapsuleText.decode(CapsuleText.encode(packet)) == packet)
        #expect(await model.delivery(.request) == packet)
    }

    @Test func aPastedTextIsReviewedWhenNoRequestOfThisDeviceWaits() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        #expect(session.calls == ["review 1,2,3"])
        #expect(model.route == .review)
        #expect(model.incoming != nil)
    }

    @Test func aPastedTextIsTheAnswerWhenARequestOfThisDeviceWaits() async {
        let model = await ready()
        await model.sendContactCheck()
        await model.paste("pact1:AQID")
        #expect(session.calls == ["request", "accept 1,2,3"])
        #expect(model.route == .result)
        #expect(!model.outgoing)
    }

    #if DEBUG
        @Test func aRetiredRequestCanReceiveAReplyButCannotBeSentAgain() async {
            let model = model
            let contact = SavedContact(id: Data([1]), name: "A", fingerprint: "A")
            let selection = ResumedContact(
                contact: contact,
                pending: true,
                outgoing: nil,
                review: nil,
                reply: nil
            )
            model.restore(selection, records: [])
            #expect(model.outgoing)
            #expect(model.scanKind == .reply)
            #expect(!model.canResend(.request))
            model.send(.request)
            await model.sendContactCheck()
            #expect(model.route == .inbox)
            #expect(session.calls.isEmpty)
            await model.verify(Data([1, 2, 3]))
            #expect(session.calls == ["accept 1,2,3"])
            #expect(model.route == .result)
            #expect(!model.outgoing)
            #expect(model.scanKind == .capsule)
        }
    #endif

    @Test func aContactCheckKeepsTheBytesForTheSendScreen() async {
        let model = await ready()
        await model.sendContactCheck()
        #expect(model.route == .send(.request))
        #expect(model.outgoing)
        #expect(model.textToSend(.request) == "pact1:AQE")
        #expect(model.outgoingDeadline?.freshness == .interactive)
        model.back()
        model.send(.request)
        #expect(model.route == .send(.request))
    }

    @Test func aContactCheckNeedsAContact() async {
        session.state.withLock { $0.contact = false }
        let model = await ready()
        await model.sendContactCheck()
        #expect(session.calls.isEmpty)
    }

    @Test func aContactCheckIsNotMadeWhileARequestOfThePeerIsOpen() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        model.back()
        await model.sendContactCheck()
        #expect(session.calls == ["review 1,2,3"])
    }

    @Test func aRejectedTextGivesTheMessageAndDropsTheContact() async {
        session.state.withLock { $0.reviewResult = .failure(RequestFailure()) }
        let model = await ready()
        await model.paste("pact1:AQID")
        #expect(model.message == .couldNotOpen)
        #expect(!model.hasContact)
        #expect(model.route == .inbox)
    }

    @Test func anUncertainWriteIsNotReportedAsARejectedRequestOrReply() async {
        let model = await ready()
        session.state.withLock {
            $0.requestResult = .failure(RequestFailure(.outcomeUnknown))
        }
        await model.sendContactCheck()
        #expect(model.message == .failed(.outcomeUnknown))
        #expect(!model.hasContact)
        session.state.withLock {
            $0.contact = true
            $0.requestResult = .success(Data([1]))
            $0.acceptResult = .failure(RequestFailure(.outcomeUnknown))
        }
        await model.refresh()
        await model.sendContactCheck()
        await model.paste("pact1:AQID")
        #expect(model.message == .failed(.outcomeUnknown))
        #expect(!model.hasContact)
    }

    @Test func aFailedRequestGivesTheMessageAndDropsTheContact() async {
        session.state.withLock { $0.requestResult = .failure(RequestFailure()) }
        let model = await ready()
        await model.sendContactCheck()
        #expect(model.message == .requestFailed)
        #expect(!model.hasContact)
    }

    @Test(arguments: [nil, "", "hello", "pact1:", "see:pact1:AQID"])
    func aTextWithoutThePrefixGivesTheMessageAndCallsNothing(text: String?) async {
        let model = await ready()
        await model.paste(text)
        #expect(model.message == .nothingUsable)
        #expect(session.calls.isEmpty)
    }

    @Test func eachUserActionRemovesTheMessage() async {
        let model = await ready()
        await model.paste("hello")
        #expect(model.message == .nothingUsable)
        await model.sendContactCheck()
        #expect(model.message == nil)
    }

    @Test func lockEndsTheSessionAndClearsEverything() async {
        let model = await ready()
        await model.sendContactCheck()
        model.lock()
        #expect(session.state.withLock { $0.locks } == 1)
        #expect(!model.hasContact)
        #expect(!model.outgoing)
        #expect(model.route == .inbox)
        #expect(model.textToSend(.request) == nil)
    }

    @Test func aClosedExpiredReviewCannotBeReopened() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        model.flow?.expireIfNeeded(at: .distantFuture)
        model.back()
        #expect(model.route == .inbox)
        #expect(model.message == .expired)
        #expect(model.incoming == nil)
        #expect(!model.answer)
    }

    @Test func theInboxDropsAnExpiredRequestOnlyAfterLeavingItsReview() async throws {
        let model = await ready()
        await model.paste("pact1:AQID")
        let deadline = try #require(model.incoming?.expiresAt)
        model.expireIncomingIfNeeded(at: deadline)
        #expect(model.incoming != nil)
        model.back()
        model.expireIncomingIfNeeded(at: deadline.addingTimeInterval(-1))
        #expect(model.incoming != nil)
        model.expireIncomingIfNeeded(at: deadline)
        #expect(model.incoming == nil)
        #expect(model.message == .expired)
        #expect(model.journalChanged)
        #expect(session.calls == ["review 1,2,3"])
        await model.sendContactCheck()
        #expect(model.route == .send(.request))
    }

    @Test func anExpiredRestoredRequestCannotOpenBeforeTheTimerRuns() async {
        let model = model
        let selection = ResumedContact(
            contact: SavedContact(id: Data([1]), name: "A", fingerprint: "A"),
            pending: false,
            outgoing: nil,
            review: makeReview(expiresAt: .distantPast),
            reply: nil
        )
        model.restore(selection, records: [])
        await model.openIncoming()
        #expect(model.route == .inbox)
        #expect(model.message == .expired)
        #expect(model.incoming == nil)
        #expect(model.flow == nil)
        #expect(session.calls.isEmpty)
    }

    @Test func aSignedAnswerStaysForTheSendUntilTheNextReview() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        let expiresAt = model.incoming?.expiresAt
        await model.flow?.decline()
        #expect(expiresAt != nil)
        #expect(model.answerDeadline?.expiresAt == expiresAt)
        #expect(model.flow?.state == .committed(.decline))
        #expect(model.answer)
        #expect(model.incoming == nil)
        #expect(model.textToSend(.answer) == "pact1:CQk")
        model.back()
        await model.paste("pact1:BAU")
        #expect(!model.answer)
        #expect(model.textToSend(.answer) == nil)
    }

    @Test func anUncertainDecisionCannotReopenEvenIfTheContactStaysOpen() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        session.state.withLock {
            $0.decideResult = .failure(.outcomeUnknown)
            $0.keepContact = true
        }
        await model.flow?.decline()
        #expect(model.flow?.state == .failed(.outcomeUnknown))
        #expect(!model.reviewable)
        model.back()
        await model.reviewAgain()
        #expect(model.route == .inbox)
        #expect(session.calls == ["review 1,2,3", "decide decline"])
    }

    @Test func aFailureOnAnOpenSessionKeepsTheRequestForReviewAgain() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        session.state.withLock {
            $0.decideResult = .failure(.timedOut)
            $0.keepContact = true
        }
        await model.flow?.decline()
        #expect(model.reviewable)
        #expect(model.flow?.state == .failed(.timedOut))
        await model.reviewAgain()
        #expect(model.route == .review)
        #expect(session.calls == ["review 1,2,3", "decide decline", "review 1,2,3"])
    }

    @Test func aFailureOnAClosedSessionDropsTheRequestAndHidesReviewAgain() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        session.state.withLock { $0.decideResult = .failure(.cancelled) }
        await model.flow?.decline()
        #expect(model.flow?.state == .failed(.cancelled))
        #expect(model.route == .review)
        #expect(!model.reviewable)
        #expect(!model.hasContact)
    }

    @Test func aCancelledPromptKeepsTheContactAndTheReviewCanStartAgain() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        session.state.withLock {
            $0.decideResult = .failure(.cancelled)
            $0.keepContact = true
        }
        await model.flow?.decline()
        #expect(model.flow?.state == .failed(.cancelled))
        #expect(model.hasContact)
        #expect(model.reviewable)
    }

    @Test func theBackActionLeavesTheReviewAndTheRequestStaysInTheInbox() async {
        let model = await ready()
        await model.paste("pact1:AQID")
        model.back()
        #expect(model.route == .inbox)
        #expect(model.incoming != nil)
        await model.openIncoming()
        #expect(model.route == .review)
        #expect(session.calls == ["review 1,2,3"])
    }

    @Test func theCarrierExplanationIsPendingUntilMarkedAndALockKeepsTheMark() async {
        let model = await ready()
        #expect(model.carrierExplanationPending)
        model.markCarrierExplained()
        model.lock()
        #expect(!model.carrierExplanationPending)
        #expect(!InboxModel(session: session, carrier: carrier).carrierExplanationPending)
    }

    @Test func anOldInboxCannotUseTheNextContactOrReportStaleHistory() async {
        let model = await ready()
        #expect(!model.journalChanged)
        await model.sendContactCheck()
        #expect(model.journalChanged)
        #expect(model.canSwitch)
        model.retire()
        await model.refresh()
        await model.sendContactCheck()
        await model.paste("pact1:AQID")
        #expect(session.calls == ["request"])
        #expect(!model.hasContact)
        #expect(model.textToSend(.request) == nil)
        #expect(await model.delivery(.request) == nil)
        #expect(await session.hasContact())
    }

    @Test func aContactCheckAfterALockDoesNothing() async {
        let model = await ready()
        model.lock()
        await model.sendContactCheck()
        #expect(!model.outgoing)
        #expect(session.calls.isEmpty)
        #expect(model.route == .inbox)
    }
}
