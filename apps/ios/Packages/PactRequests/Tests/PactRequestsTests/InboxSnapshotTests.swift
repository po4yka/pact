// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import SwiftUI
import Synchronization
import Testing

@testable import PactRequests

/// The inbox, the send screen and the committed answer with "Send the
/// answer", in light, dark, large text and Russian.
@MainActor
@Suite struct InboxSnapshotTests {
    #if DEBUG
        @Test func remoteInstructionsInRussian() {
            assertScreen(
                List { RemoteGuides(expanded: true) },
                .russianLight,
                named: "remote-guides"
            )
        }
    #endif

    private func inbox(_ prepare: (InboxModel, FakeRequestSession) async -> Void) async
        -> InboxModel
    {
        let session = FakeRequestSession()
        session.state.withLock {
            $0.reviewResult = .success(sampleReview(terms: .contactCheck, prompts: 2))
        }
        let model = InboxModel(session: session, carrier: CarrierExplanation())
        await model.refresh()
        await prepare(model, session)
        model.back()
        return model
    }

    private func screen(
        _ model: InboxModel,
        endSession: Bool = true,
        now: Date = snapshotNow
    ) -> some View {
        NavigationStack {
            InboxScreen(model: model, onEndSession: endSession ? {} : nil, now: now)
        }
    }

    @Test(arguments: [SnapshotVariant.light, .russianDark])
    func withoutAContactTheInboxHasOneSentenceAndNoAction(variant: SnapshotVariant) async {
        let model = await inbox { _, session in session.state.withLock { $0.contact = false } }
        await model.refresh()
        assertScreen(screen(model), variant, named: "inbox-no-contact")
    }

    @Test(arguments: [SnapshotVariant.light, .russianLight])
    func anEmptyInboxWithAContactOffersTheTwoActions(variant: SnapshotVariant) async {
        let model = await inbox { _, _ in }
        assertScreen(screen(model), variant, named: "inbox-empty")
    }

    @Test(arguments: SnapshotVariant.all)
    func aNewRequestReplacesTheSavedAnswer(variant: SnapshotVariant) async {
        let model = await inbox { model, session in
            session.state.withLock {
                $0.reviewResult = .success(sampleReview(terms: .contactCheck, reference: .now))
            }
            await model.paste("pact1:AQID")
            await model.flow?.decline()
        }
        #expect(model.answer)
        #expect(model.textToSend(.answer) != nil)
        assertScreen(screen(model), variant, named: "inbox-answer")

        await model.sendContactCheck()
        model.back()
        #expect(model.outgoing)
        #expect(!model.answer)
        #expect(model.textToSend(.answer) == nil)
        assertScreen(screen(model, now: .now), variant, named: "inbox-outgoing")
        if variant.name == "light" {
            assertScreen(screen(model), variant, named: "inbox-outgoing-expired")
        }
    }

    @Test(arguments: [SnapshotVariant.light, .russianDark])
    func anOpenRequestOfThePeerHidesTheContactCheck(variant: SnapshotVariant) async {
        let model = await inbox { model, _ in await model.paste("pact1:AQID") }
        assertScreen(screen(model), variant, named: "inbox-incoming")
    }

    @Test(arguments: [SnapshotVariant.light, .russianLight])
    func aPasteErrorShowsTheMessageAboveTheRows(variant: SnapshotVariant) async {
        let model = await inbox { model, session in
            session.state.withLock { $0.reviewResult = .failure(RequestFailure()) }
            await model.paste("pact1:AQID")
        }
        assertScreen(screen(model), variant, named: "inbox-rejected")
    }

    @Test func theEndSessionActionIsHiddenWithoutTheAction() async {
        let model = await inbox { _, _ in }
        assertScreen(screen(model, endSession: false), .light, named: "inbox-no-end")
    }

    @Test(arguments: [SnapshotVariant.light, .largeText, .russianDark])
    func theSendScreen(variant: SnapshotVariant) async {
        let model = await inbox { model, _ in await model.sendContactCheck() }
        assertScreen(
            NavigationStack { SendScreen(model: model, kind: .answer) },
            variant,
            named: "send-answer"
        )
    }

    @Test(arguments: [SnapshotVariant.light, .russianDark, .largeText])
    func theSignedAnswerOffersToSendItBeforeDone(variant: SnapshotVariant) async {
        let flow = DecisionFlowModel(
            review: sampleReview(terms: .contactCheck, reference: .now),
            service: FakeApprovalService()
        )
        await flow.decline()
        assertScreen(
            NavigationStack {
                RequestFlowView(
                    model: flow,
                    reviewable: false,
                    onDone: {},
                    onReviewAgain: {},
                    onSendAnswer: {}
                )
            },
            variant,
            named: "signed-send"
        )
    }

    @Test func aFailureOfAnEndedSessionOffersOnlyDone() async {
        let flow = DecisionFlowModel(
            review: sampleReview(terms: .contactCheck, reference: .now, expiresIn: 600),
            service: FakeApprovalService { _ throws(ApprovalError) in throw .cancelled }
        )
        await flow.decline()
        assertScreen(
            NavigationStack {
                RequestFlowView(
                    model: flow,
                    reviewable: false,
                    onDone: {},
                    onReviewAgain: {},
                    onSendAnswer: {}
                )
            },
            .light,
            named: "failure-ended"
        )
    }
}
