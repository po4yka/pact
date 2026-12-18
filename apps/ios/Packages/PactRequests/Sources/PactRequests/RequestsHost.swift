// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The requests area of the trial path (ADR-038): the inbox, the flow of a
/// review, the result and the send screen. The route is state of the model,
/// so no capsule goes into the navigation path.
///
/// The flow of a review and the result hide the tab bar; the inbox and the
/// send screen keep it.
public struct RequestsHost: View {
    private let model: InboxModel
    private let onEndSession: (() -> Void)?

    /// Creates the area. `onEndSession` is the manual end of the trial
    /// session; `nil` hides "End session".
    public init(model: InboxModel, onEndSession: (() -> Void)?) {
        self.model = model
        self.onEndSession = onEndSession
    }

    /// The navigation stack of the area.
    public var body: some View {
        NavigationStack(path: path) {
            InboxScreen(model: model, onEndSession: onEndSession)
                .navigationDestination(for: InboxRoute.self) { route in
                    destination(route)
                }
        }
        .task { await model.refresh() }
    }

    private var path: Binding<[InboxRoute]> {
        Binding(
            get: { model.route == .inbox ? [] : [model.route] },
            set: { path in
                if path.isEmpty { model.back() }
            }
        )
    }

    @ViewBuilder private func destination(_ route: InboxRoute) -> some View {
        switch route {
        case .inbox:
            EmptyView()
        case .review:
            if let flow = model.flow {
                RequestFlowView(
                    model: flow,
                    reviewable: model.reviewable,
                    onDone: { model.back() },
                    onReviewAgain: { Task { await model.reviewAgain() } },
                    onSendAnswer: { model.send(.answer) }
                )
                .navigationBarBackButtonHidden(flow.hidesBack)
            }
        case .result:
            if let outcome = model.outcome {
                ResultScreen(outcome: outcome)
                    .toolbarVisibility(.hidden, for: .tabBar)
            }
        case .send(let kind):
            SendScreen(model: model, kind: kind)
        }
    }
}

extension DecisionFlowModel {
    /// True while a system prompt or the commit runs: the review stays open.
    var isBusy: Bool {
        switch state {
        case .authorizing, .committing: true
        case .reviewing, .confirming, .committed, .failed: false
        }
    }

    /// True while the flow is busy and after the commit. The committed page
    /// offers "Send the answer" and "Done", and no back button.
    var hidesBack: Bool {
        if case .committed = state { return true }
        return isBusy
    }
}
