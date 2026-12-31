// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Synchronization
import Testing

@testable import PactRequests

/// A service that runs a script and records each call.
nonisolated final class FakeApprovalService: ApprovalService {
    typealias Script =
        @Sendable (@Sendable (AuthorizationStep) async -> Void) async throws(ApprovalError) -> Void

    struct Call: Equatable {
        let review: ApprovalReview
        let decision: ApprovalDecision
        let reasons: [String]
    }

    private let script: Script
    private let recorded = Mutex<[Call]>([])
    var calls: [Call] { recorded.withLock { $0 } }

    init(script: @escaping Script = { _ in }) {
        self.script = script
    }

    func decide(
        _ review: ApprovalReview,
        decision: ApprovalDecision,
        reason: @Sendable (AuthorizationStep) -> String,
        progress: @Sendable (AuthorizationStep) async -> Void
    ) async throws(ApprovalError) {
        let reasons = (1...review.authorizationPrompts).map {
            reason(AuthorizationStep(position: $0, total: review.authorizationPrompts))
        }
        recorded.withLock { $0.append(Call(review: review, decision: decision, reasons: reasons)) }
        try await script({ step in await progress(step) })
    }
}

nonisolated func makeReview(
    decisions: [ApprovalDecision] = [.approve, .decline],
    prompts: Int = 1,
    expiresAt: Date = .now.addingTimeInterval(600)
) -> ApprovalReview {
    ApprovalReview(
        operationID: OperationID(bytes: Data([7])),
        requester: "Anna",
        requesterDevice: "Phone",
        requesterTrust: .verified,
        terms: .contactCheck,
        freshness: .interactive,
        expiresAt: expiresAt,
        keyDataCurrent: true,
        permittedDecisions: decisions,
        authorizationPrompts: prompts,
        firstApprovalCommitted: false,
        trustedConfirmationRequired: false
    )
}

@Suite struct DecisionFlowModelTests {
    private func model(
        _ service: FakeApprovalService,
        review: ApprovalReview = makeReview()
    ) -> DecisionFlowModel {
        DecisionFlowModel(review: review, service: service)
    }

    @Test func theOrdinaryKeyIsOfferedOnlyWhenTheBiometricKeyCannotSign() {
        var ready = makeReview()
        ready.biometricKey = .ready
        var unusable = makeReview()
        unusable.biometricKey = .unusable(.off)
        let service = FakeApprovalService()
        #expect(!model(service, review: ready).offersOrdinaryKey)
        #expect(
            DecisionFlowModel(review: ready, service: service, biometricFailed: true)
                .offersOrdinaryKey
        )
        #expect(
            !DecisionFlowModel(review: makeReview(), service: service, biometricFailed: true)
                .offersOrdinaryKey
        )
        let flow = model(service, review: unusable)
        flow.requestApproval()
        #expect(flow.state == .reviewing)
        flow.requestOrdinaryApproval()
        #expect(flow.state == .confirming && flow.review.biometricKey == .skipped)
        flow.cancelConfirmation()
        #expect(flow.state == .reviewing && flow.review.biometricKey == .unusable(.off))
    }

    @Test func theCallerSignFollowsTheCheckForAPaymentClaim() async {
        let flow = model(FakeApprovalService(), review: sampleReview())
        await flow.lookForCaller(nil)
        #expect(!flow.callerAdvice)
        await flow.lookForCaller { true }
        #expect(flow.callerAdvice)
        await flow.lookForCaller { false }
        #expect(flow.callerAdvice)
        #expect(flow.state == .reviewing)
    }

    @Test func theCallerSignIsNotAskedForAnotherReview() async {
        for review in [makeReview(), sampleReview(decisions: [.decline])] {
            let flow = model(FakeApprovalService(), review: review)
            var asked = false
            await flow.lookForCaller {
                asked = true
                return true
            }
            #expect(!asked)
            #expect(!flow.callerAdvice)
        }
    }

    @Test(arguments: [false, true])
    func deadlineEndsReviewWithoutSigning(confirming: Bool) async {
        let service = FakeApprovalService()
        let flow = model(service)
        if confirming { flow.requestApproval() }
        flow.expireIfNeeded(at: flow.review.expiresAt)
        await flow.confirmApproval()
        await flow.decline()
        #expect(flow.state == .failed(.expired))
        #expect(service.calls.isEmpty)
    }

    @Test func lateTapsAreRejectedEvenBeforeTheTimerRuns() async {
        let service = FakeApprovalService()
        let flow = model(service, review: makeReview(expiresAt: .distantPast))
        await flow.decline()
        #expect(flow.state == .failed(.expired))
        #expect(service.calls.isEmpty)
    }

    @Test func aLateTimerCannotReplaceTheCommittedAnswer() async {
        let flow = model(FakeApprovalService())
        await flow.decline()
        flow.expireIfNeeded(at: flow.review.expiresAt)
        #expect(flow.state == .committed(.decline))
    }

    @Test func approvalGoesThroughTheConfirmation() async {
        let service = FakeApprovalService()
        let flow = model(service)

        flow.requestApproval()
        #expect(flow.state == .confirming)
        #expect(service.calls.isEmpty)

        await flow.confirmApproval()
        #expect(flow.state == .committed(.approve))
        #expect(service.calls.map(\.decision) == [.approve])
    }

    @Test func declineCallsTheServiceDirectly() async {
        let service = FakeApprovalService()
        let flow = model(service)

        await flow.decline()

        #expect(flow.state == .committed(.decline))
        #expect(service.calls.map(\.decision) == [.decline])
    }

    @Test func cancellingTheConfirmationGoesBackToTheReview() async {
        let service = FakeApprovalService()
        let flow = model(service)

        flow.requestApproval()
        flow.cancelConfirmation()

        #expect(flow.state == .reviewing)
        await flow.confirmApproval()
        #expect(flow.state == .reviewing)
        #expect(service.calls.isEmpty)
    }

    @Test func aDecisionThatTheReviewDoesNotPermitIsIgnored() async {
        let service = FakeApprovalService()
        let flow = model(service, review: makeReview(decisions: [.decline]))

        flow.requestApproval()
        #expect(flow.state == .reviewing)

        let approveOnly = model(service, review: makeReview(decisions: [.approve]))
        await approveOnly.decline()
        #expect(approveOnly.state == .reviewing)
        #expect(service.calls.isEmpty)
    }

    @Test(
        arguments: [
            ApprovalError.cancelled, .timedOut, .authenticationFailed, .lockedOut,
            .authorizationUnavailable, .expired, .internalFailure, .outcomeUnknown,
            .unavailable,
        ]
    )
    func eachErrorGivesAFailure(_ error: ApprovalError) async {
        let flow = model(FakeApprovalService { _ throws(ApprovalError) in throw error })

        flow.requestApproval()
        await flow.confirmApproval()

        #expect(flow.state == .failed(error))
        #expect(flow.hidesBack == (error == .outcomeUnknown))
    }

    @Test func aFailedDeclineGivesAFailureAndCanGoBack() async {
        let flow = model(FakeApprovalService { _ throws(ApprovalError) in throw .expired })

        await flow.decline()
        #expect(flow.state == .failed(.expired))

        flow.dismissFailure()
        #expect(flow.state == .reviewing)
    }

    @Test func progressStepsUpdateTheState() async {
        let seen = Mutex<[DecisionFlowState]>([])
        let box = FlowBox()
        let service = FakeApprovalService { progress in
            await progress(AuthorizationStep(position: 1, total: 2))
            let first = await box.state
            await progress(AuthorizationStep(position: 2, total: 2))
            let second = await box.state
            seen.withLock { $0 = [first, second] }
        }
        let flow = model(service, review: makeReview(prompts: 2))
        box.flow = flow

        flow.requestApproval()
        await flow.confirmApproval()

        #expect(
            seen.withLock { $0 } == [
                .authorizing(AuthorizationStep(position: 1, total: 2)),
                .authorizing(AuthorizationStep(position: 2, total: 2)),
            ]
        )
        #expect(flow.state == .committed(.approve))
    }

    @Test(arguments: [1, 2])
    func theReasonOfAPromptNamesTheDecision(prompts: Int) async {
        let review = makeReview(prompts: prompts)
        let approveService = FakeApprovalService()
        let approveFlow = model(approveService, review: review)
        approveFlow.requestApproval()
        await approveFlow.confirmApproval()
        let declineService = FakeApprovalService()
        await model(declineService, review: review).decline()

        let approve = approveService.calls.flatMap(\.reasons)
        let decline = declineService.calls.flatMap(\.reasons)
        #expect(approve.count == prompts)
        #expect(decline.count == prompts)
        #expect(Set(approve).isDisjoint(with: decline))
        #expect(Set(approve).count == prompts)
        #expect(Set(decline).count == prompts)
    }

    @Test func theServiceGetsOnlyTheReviewAndTheDecision() async {
        let review = makeReview(prompts: 2)
        let service = FakeApprovalService()
        let flow = model(service, review: review)

        flow.requestApproval()
        await flow.confirmApproval()

        #expect(
            service.calls == [
                FakeApprovalService.Call(
                    review: review,
                    decision: .approve,
                    reasons: [
                        ApprovalPromptReason.text(
                            for: .approve,
                            step: AuthorizationStep(position: 1, total: 2)
                        ),
                        ApprovalPromptReason.text(
                            for: .approve,
                            step: AuthorizationStep(position: 2, total: 2)
                        ),
                    ]
                )
            ]
        )
    }
}

/// Gives a script on another thread a view of the state of the model.
final class FlowBox {
    var flow: DecisionFlowModel?

    var state: DecisionFlowState { flow?.state ?? .reviewing }
}
