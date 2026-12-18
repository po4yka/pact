// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactRequests
    import SwiftUI

    /// The root of the Requests tab in a UI test: one review or one result of
    /// the fake core in a `NavigationStack`.
    struct UITestRequestRoot: View {
        let screen: UITestRequestScreen
        let approvals: any ApprovalService

        var body: some View {
            NavigationStack {
                switch screen {
                case .review(let fixture):
                    UITestReviewRoot(fixture: fixture, approvals: approvals)
                case .result(let fixture):
                    ResultScreen(outcome: fixture.outcome)
                }
            }
        }
    }

    /// The flow of one fixture. "Done" closes the flow, and "Review again"
    /// creates a new flow for the same review, like the host of the real
    /// application.
    private struct UITestReviewRoot: View {
        let fixture: UITestReviewFixture
        let approvals: any ApprovalService
        @State private var model: DecisionFlowModel
        @State private var isClosed = false

        init(fixture: UITestReviewFixture, approvals: any ApprovalService) {
            self.fixture = fixture
            self.approvals = approvals
            _model = State(initialValue: Self.makeModel(fixture, approvals))
        }

        var body: some View {
            if isClosed {
                Color.clear.accessibilityIdentifier("flow.closed")
            } else {
                RequestFlowView(
                    model: model,
                    longerInputProtection: UITestRequestLaunch.inputProtection(
                        arguments: ProcessInfo.processInfo.arguments
                    ),
                    onDone: { isClosed = true },
                    onReviewAgain: { model = Self.makeModel(fixture, approvals) }
                )
            }
        }

        private static func makeModel(
            _ fixture: UITestReviewFixture,
            _ approvals: any ApprovalService
        ) -> DecisionFlowModel {
            DecisionFlowModel(
                review: fixture.review(
                    launch: UITestRequestLaunch.launchDate,
                    lifetime: UITestRequestLaunch.lifetime(
                        arguments: ProcessInfo.processInfo.arguments
                    )
                ),
                service: approvals
            )
        }
    }
#endif
