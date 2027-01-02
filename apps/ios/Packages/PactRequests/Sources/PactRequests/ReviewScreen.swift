// SPDX-License-Identifier: MPL-2.0

public import PactCoreFFI
import PactDesign
public import SwiftUI

/// How long the approve button of the confirmation ignores input after the
/// step becomes visible (docs/DESIGN.md §5.2.2).
let confirmationInputProtection: Duration = .seconds(1)

/// The review of a request and the sheet that confirms an approval
/// (docs/DESIGN.md §5.2).
///
/// Put the screen in a `NavigationStack`. The back gesture ends the review
/// without a decision. The screen opens the confirmation sheet when the model
/// is in the `confirming` state.
public struct ReviewScreen: View {
    private let model: DecisionFlowModel
    private let inputProtection: Duration

    /// Creates the review of the request of `model`.
    public init(model: DecisionFlowModel) {
        self.init(model: model, inputProtection: confirmationInputProtection)
    }

    init(model: DecisionFlowModel, inputProtection: Duration) {
        self.model = model
        self.inputProtection = inputProtection
    }

    /// The review and the confirmation sheet.
    public var body: some View {
        ReviewContent(
            review: model.review,
            now: nil,
            onApprove: { model.requestApproval() },
            onDecline: { Task { await model.decline() } },
            callerAdvice: model.callerAdvice,
            onApproveOrdinary: model.offersOrdinaryKey
                ? { model.requestOrdinaryApproval() } : nil
        )
        #if DEBUG
            .task { await model.lookForCaller(CallerAdvice.check) }
            .onAppear { CallerAdvice.openReviews += 1 }
            .onDisappear { CallerAdvice.openReviews -= 1 }
        #endif
        .onChange(of: model.callerAdvice) { _, advised in
            if advised {
                AccessibilityNotification.Announcement(CallerAdviceSection.announcement).post()
            }
        }
        .task(id: model.review.expiresAt) {
            let deadline = model.review.expiresAt
            await ClockSchedule.run(
                updates: { RequestFlowView.failureUpdates(until: deadline, from: $0) },
                clockChanges: ClockSchedule.clockChanges(),
                publish: { model.expireIfNeeded(at: $0) }
            )
        }
        .sheet(isPresented: confirming) {
            ApprovalConfirmationSheet(
                review: model.review,
                inputProtection: inputProtection,
                onApprove: { Task { await model.confirmApproval() } },
                onCancel: { model.cancelConfirmation() },
                callerAdvice: model.callerAdvice
            )
        }
    }

    private var confirming: Binding<Bool> {
        Binding(
            get: { model.state == .confirming },
            set: { isPresented in
                if !isPresented { model.cancelConfirmation() }
            }
        )
    }
}

/// The list of the review without the model, so that a test can show it with a
/// fixed time.
struct ReviewContent: View {
    let review: ApprovalReview
    /// A fixed time for the deadline. `nil` uses the clock.
    let now: Date?
    let onApprove: () -> Void
    let onDecline: () -> Void
    var callerAdvice = false
    var onApproveOrdinary: (() -> Void)? = nil

    @State private var place = ReadingPlace()
    @AccessibilityFocusState private var headerFocused: Bool

    private var question: LocalizedStringResource {
        switch review.terms {
        case .contactCheck:
            requestsText("The device above asks for a contact check. Do you want to answer?")
        case .claimConfirmation:
            requestsText("Did you ask for this payment?")
        case .detailsConfirmation(let detail):
            detail.question
        case .paymentOpinion:
            requestsText("Do you object to this transfer?")
        #if DEBUG
            case .family:
                requestsText("Do you approve this action?")
            case .device(.admission, _):
                requestsText("Do you approve adding this device?")
            case .device(.revocation, _):
                requestsText("Do you approve revoking this device?")
        #endif
        }
    }

    private var approvePermitted: Bool {
        review.permittedDecisions.contains(.approve)
    }

    var body: some View {
        List {
            Section {
                StatusView(review.requesterTrust.presentation)
                    .readingRow(.start, in: place)
                    .statusRow()
                    .accessibilityIdentifier("review.trust")
            } header: {
                RequesterIdentity(review: review)
                    .accessibilityFocused($headerFocused)
                    .accessibilityIdentifier("review.header")
            }
            Section {
                Text(question)
                    .accessibilityIdentifier("review.question")
                    .readingRow(.question, in: place)
                if case .paymentOpinion = review.terms {
                    Text(requestsText("Your answer is an opinion. It gives no permission to pay."))
                        .readingRow(.opinion, in: place)
                }
            }
            TermsSection(terms: review.terms, place: place)
            beforeYouDecide
            if callerAdvice {
                CallerAdviceSection(place: place)
            }
            Section {
                DecisionBar(
                    review: review,
                    onApprove: onApprove,
                    onDecline: onDecline,
                    onApproveOrdinary: onApproveOrdinary
                )
                .readingRow(.decision, in: place)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
            }
        }
        .modifier(place)
        .readingPane()
        .navigationTitle(Text(requestsText("Review request")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbarVisibility(.visible, for: .navigationBar)
        .onAppear { headerFocused = true }
    }

    /// The facts to read before the decision. A status view has a section of its own, so that it
    /// has the edges of the cards and does not break a card.
    @ViewBuilder
    private var beforeYouDecide: some View {
        Section {
            DeadlineText(expiresAt: review.expiresAt, freshness: review.freshness, now: now)
                .readingRow(.deadline, in: place)
            Text(freshnessLine)
                .accessibilityIdentifier("review.freshness")
                .readingRow(.freshness, in: place)
        } header: {
            Text(requestsText("Before you decide"))
                .foregroundStyle(Color(uiColor: .label))
                .accessibilityIdentifier("review.beforeYouDecide")
        }
        if !review.keyDataCurrent {
            Section {
                StatusView(keyDataNotCurrent)
                    .readingRow(.keyStatus, in: place)
                    .statusRow()
            }
        }
        if approvePermitted || review.authorizationPrompts == 2 {
            Section {
                if approvePermitted {
                    transferability
                        .readingRow(.transfer, in: place)
                }
                PromptCountLine(prompts: review.authorizationPrompts, place: place)
            }
        }
    }

    private var freshnessLine: LocalizedStringResource {
        switch review.freshness {
        case .interactive:
            requestsText("Live request, open for up to 5 minutes")
        case .deferred:
            requestsText("Deferred request. Its freshness depends on the clock of this device.")
        }
    }

    private var keyDataNotCurrent: StatusContent {
        StatusContent(
            role: .attention,
            symbolName: "clock.arrow.circlepath",
            label: requestsText("Key data may be out of date"),
            detail: requestsText("Pact could not get the current key data of this contact.")
        )
    }

    @ViewBuilder private var transferability: some View {
        let name = review.requesterDevice.isolated
        let opinion = if case .paymentOpinion = review.terms { true } else { false }
        if review.firstApprovalCommitted {
            Text(
                opinion
                    ? requestsText("\(name) can show your signed answer to others.")
                    : requestsText("\(name) can show your signed approval to others.")
            )
        } else {
            VStack(alignment: .leading, spacing: 4) {
                Text(
                    opinion
                        ? requestsText("\(name) can show your answer to others")
                        : requestsText("\(name) can show your approval to others")
                )
                .font(.headline)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("review.transferability.title")
                Text(
                    opinion
                        ? requestsText(
                            """
                            When you answer, this device signs your answer. \(name) keeps the signed \
                            answer and can show it to other people. Those people can check that this \
                            device signed it. Pact cannot take back a signed answer. Pact does not \
                            decide whether a signed answer has a legal effect.
                            """
                        )
                        : requestsText(
                            """
                            When you approve, this device signs your answer. \(name) keeps the signed \
                            answer and can show it to other people. Those people can check that this \
                            device signed it. Pact cannot take back a signed answer. Pact does not \
                            decide whether a signed answer has a legal effect.
                            """
                        )
                )
                .accessibilityIdentifier("review.transferability.text")
            }
        }
    }
}
