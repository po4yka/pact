// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
public import SwiftUI

/// What the send screen sends.
public nonisolated enum SendKind: Sendable, Hashable {
    /// The request of this device.
    case request
    /// The answer of this device to the request of the contact.
    case answer
}

/// The screen of the requests area. The model keeps the data of each
/// screen, so no capsule goes into a navigation path or saved state.
public nonisolated enum InboxRoute: Sendable, Hashable {
    case inbox
    case review
    case result
    case send(SendKind)
}

/// The requests area of the trial path (ADR-038): the inbox, the flow of a
/// review, the result and the send screen. The route is state of the model,
/// so no capsule goes into the navigation path.
///
/// The flow of a review and the result hide the tab bar; the inbox and the
/// send screen keep it.
public struct RequestsHost: View {
    private let model: InboxModel
    private let onEndSession: (() -> Void)?
    private let directory: SavedInbox?
    private let scanner: PairingScanner?
    private let onOpenSettings: () -> Void

    /// Creates the area. `onEndSession` is the manual end of the trial
    /// session; `nil` hides "End session". The pairing flow needs
    /// `scanner`; without it the inbox has no pairing action.
    /// `onOpenSettings` opens the settings of the application after a
    /// camera denial.
    public init(
        model: InboxModel,
        onEndSession: (() -> Void)?,
        scanner: PairingScanner? = nil,
        directory: SavedInbox? = nil,
        onOpenSettings: @escaping () -> Void = {}
    ) {
        self.model = model
        self.onEndSession = onEndSession
        self.scanner = scanner
        self.directory = directory
        self.onOpenSettings = onOpenSettings
    }

    /// The navigation stack of the area.
    public var body: some View {
        NavigationStack(path: path) {
            InboxScreen(
                model: model,
                onEndSession: onEndSession,
                canPair: scanner != nil && directory == nil,
                directory: directory
            )
            .navigationDestination(for: InboxRoute.self) { route in
                destination(route)
            }
        }
        .task { await model.refresh() }
        .fullScreenCover(isPresented: pairing) {
            if let flow = model.pairing, let scanner {
                PairingFlowView(model: flow, scanner: scanner, onOpenSettings: onOpenSettings)
                    .privacyCover()
            }
        }
    }

    private var pairing: Binding<Bool> {
        Binding(get: { model.pairing != nil }, set: { _ in })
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
                    hasHistory: directory != nil,
                    onDone: {
                        if flow.state == .failed(.outcomeUnknown), let directory {
                            guard directory.inbox === model else { return }
                            directory.lockForHistory(flow.review.historyRef)
                        } else {
                            model.back()
                        }
                    },
                    onReviewAgain: { Task { await model.reviewAgain() } },
                    onSendAnswer: { model.send(.answer) }
                )
                .navigationBarBackButtonHidden(flow.hidesBack)
                .environment(\.requesterAlias, model.selectedContact?.localAlias)
            }
        case .result:
            if let outcome = model.outcome {
                ResultScreen(
                    outcome: outcome,
                    remote: model.selectedContact?.remote,
                    contact: model.selectedContact,
                    terms: model.outgoingTerms
                )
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

    /// An uncertain outcome must leave through the recovery action.
    var hidesBack: Bool {
        switch state {
        case .committed, .failed(.outcomeUnknown): true
        default: isBusy
        }
    }
}
