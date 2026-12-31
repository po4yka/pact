// SPDX-License-Identifier: MPL-2.0

import Foundation
@testable import PactCoreFFI
import PactDesign
import Testing

@testable import PactRequests

/// An opinion is no permission, and an advice against a transfer is no refused request.
@Suite struct OpinionPresentationTests {
    private let locale = Locale(identifier: "en")

    private func outcome(_ facts: [ResultFact], decision: ApprovalDecision?) -> ApprovalOutcome {
        ApprovalOutcome(facts: facts, headline: nil, decision: decision)
    }

    @Test func anOpinionWithoutAnObjectionIsNoSuccess() {
        let opinion = ResultFact(
            subject: .meaning(intent: .paymentOpinion, decision: .approve),
            status: .confirmed
        )
        #expect(ResultPresentation.role(of: opinion) == .neutral)
        #expect(
            ResultPresentation.feedback(for: outcome([opinion], decision: .approve)) == nil
        )
    }

    @Test func anAdviceAgainstIsNotShownAsARefusedRequest() {
        let against = ResultFact(
            subject: .meaning(intent: .paymentOpinion, decision: .decline),
            status: .confirmed
        )
        let answer = outcome([against], decision: .decline)
        #expect(ResultPresentation.isOpinion(answer))
        #expect(
            ResultPresentation.content(of: against, locale: locale).label
                == requestsText("Advised against")
        )
    }
}
