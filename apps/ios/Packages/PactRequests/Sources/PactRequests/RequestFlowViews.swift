// SPDX-License-Identifier: MPL-2.0

public import PactCoreFFI
import PactDesign
public import SwiftUI

/// The whole flow of one request: the review, the progress under the system
/// prompts, the failure, and the committed answer (docs/DESIGN.md §5.2).
///
/// The view switches on the state of the model. It has no custom transition
/// and no success animation (docs/DESIGN.md §2.5). Put it in a
/// `NavigationStack`.
public struct RequestFlowView: View {
    private let model: DecisionFlowModel
    private let inputProtection: Duration
    private let reviewable: Bool
    private var hasHistory = false
    private let onDone: () -> Void
    private let onReviewAgain: () -> Void
    private let onSendAnswer: (() -> Void)?

    /// Creates the flow of `model`. `onDone` runs when the user leaves the
    /// committed answer or a failure. The host then closes the flow and does
    /// not show the same review again: after a failure with an unknown
    /// outcome or an expired request, a new decision is not safe.
    /// `onReviewAgain` runs when the user asks to review again after a failure
    /// that permits it. It is an action of the host, which creates a new flow
    /// for the same review.
    public init(
        model: DecisionFlowModel,
        onDone: @escaping () -> Void,
        onReviewAgain: @escaping () -> Void
    ) {
        self.init(
            model: model,
            inputProtection: confirmationInputProtection,
            reviewable: true,
            onDone: onDone,
            onReviewAgain: onReviewAgain,
            onSendAnswer: nil
        )
    }

    /// Creates the flow of a request of the inbox. `reviewable` is false
    /// when the host cannot open the request again, for example after the
    /// session ended: a failure then offers only "Done". `onSendAnswer`
    /// opens the send screen of the committed answer.
    public init(
        model: DecisionFlowModel,
        reviewable: Bool,
        hasHistory: Bool = false,
        onDone: @escaping () -> Void,
        onReviewAgain: @escaping () -> Void,
        onSendAnswer: @escaping () -> Void
    ) {
        self.init(
            model: model,
            inputProtection: confirmationInputProtection,
            reviewable: reviewable,
            onDone: onDone,
            onReviewAgain: onReviewAgain,
            onSendAnswer: onSendAnswer
        )
        self.hasHistory = hasHistory
    }

    #if DEBUG
        /// A test hook for the UI tests of a debug build. It can only make the
        /// input protection of the approve action longer, never shorter, so that
        /// a UI test can see the protected state after the sheet animation.
        public init(
            model: DecisionFlowModel,
            longerInputProtection: Duration,
            onDone: @escaping () -> Void,
            onReviewAgain: @escaping () -> Void
        ) {
            self.init(
                model: model,
                inputProtection: max(longerInputProtection, confirmationInputProtection),
                reviewable: true,
                onDone: onDone,
                onReviewAgain: onReviewAgain,
                onSendAnswer: nil
            )
        }
    #endif

    init(
        model: DecisionFlowModel,
        inputProtection: Duration,
        reviewable: Bool,
        onDone: @escaping () -> Void,
        onReviewAgain: @escaping () -> Void,
        onSendAnswer: (() -> Void)?
    ) {
        self.model = model
        self.inputProtection = inputProtection
        self.reviewable = reviewable
        self.onDone = onDone
        self.onReviewAgain = onReviewAgain
        self.onSendAnswer = onSendAnswer
    }

    /// The view of the current state. The tab bar is hidden: a decision has
    /// one task, and the Liquid Glass bar would cover the terms.
    public var body: some View {
        content
            .toolbarVisibility(.hidden, for: .tabBar)
    }

    @ViewBuilder private var content: some View {
        switch model.state {
        case .reviewing, .confirming:
            ReviewScreen(model: model, inputProtection: inputProtection)
        case .authorizing(let step):
            AuthorizationProgressView(step: step, isCommitting: false)
        case .committing:
            AuthorizationProgressView(step: nil, isCommitting: true)
        case .committed(let decision):
            AnswerCommittedView(
                review: model.review,
                decision: decision,
                onSendAnswer: onSendAnswer,
                onDone: onDone
            )
        case .failed(let error):
            let expiresAt = model.review.expiresAt
            ScheduledClock(
                id: expiresAt,
                updates: { Self.failureUpdates(until: expiresAt, from: $0) }
            ) { now in
                DecisionFailureView(
                    error: error,
                    deadlineValid: reviewable && expiresAt > now,
                    hasHistory: hasHistory,
                    onReviewAgain: onReviewAgain,
                    onDone: onDone
                )
            }
        }
    }
}

extension RequestFlowView {
    /// The time after which a failure does not offer "Review again": the
    /// deadline (docs/DESIGN.md §5.2.3 item 5). It is empty when the deadline
    /// passed.
    static func failureUpdates(until expiresAt: Date, from start: Date) -> [Date] {
        expiresAt > start ? [expiresAt] : []
    }
}

/// The screen under the system prompts (docs/DESIGN.md §5.2.3 item 4).
///
/// It shows the system progress view and one line. The line names the step
/// only when the decision has two prompts.
struct AuthorizationProgressView: View {
    let step: AuthorizationStep?
    let isCommitting: Bool

    private var text: LocalizedStringResource {
        if isCommitting {
            return requestsText("Saving the answer")
        }
        if let step, step.total == 2 {
            return requestsText("Step \(step.position) of \(step.total)")
        }
        return requestsText("Waiting for device authorization")
    }

    var body: some View {
        VStack(spacing: 16) {
            ProgressView()
                .controlSize(.large)
            Text(text)
                .font(.body)
                .foregroundStyle(Color(uiColor: .label))
                .multilineTextAlignment(.center)
        }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("flow.progress")
        .navigationBarBackButtonHidden()
    }
}

/// A decision that did not commit (docs/DESIGN.md §5.2.3 items 5 and 6, §5.6).
///
/// The view tells what happened and that Pact sent no answer. Only the result
/// of an unknown outcome has no such line, because Pact cannot tell it. The
/// action to review again shows while the deadline is valid. It does not show
/// after an expired request or an unknown outcome.
///
/// The view is a scroll view and not `ContentUnavailableView`: in Russian and
/// at large text sizes, the system view cut its texts and its action button
/// (the accessibility audit reported "Text clipped"). "Done" is always there,
/// so the user can leave a failure that has no other action.
struct DecisionFailureView: View {
    let error: ApprovalError
    let deadlineValid: Bool
    var hasHistory = false
    let onReviewAgain: () -> Void
    let onDone: () -> Void

    private var canReviewAgain: Bool {
        switch error {
        case .expired, .outcomeUnknown, .notOpen: false
        case .cancelled, .timedOut, .authenticationFailed, .lockedOut,
            .authorizationUnavailable, .biometricKeyEnded, .internalFailure, .unavailable:
            deadlineValid
        }
    }

    private var sentNoAnswer: Bool {
        switch error {
        case .outcomeUnknown: false
        case .cancelled, .timedOut, .authenticationFailed, .lockedOut,
            .authorizationUnavailable, .biometricKeyEnded, .expired, .internalFailure,
            .unavailable, .notOpen:
            true
        }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Image(systemName: symbolName)
                    .font(.largeTitle)
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
                Text(title)
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                if let sentence {
                    Text(sentence)
                }
                if sentNoAnswer {
                    Text(requestsText("Pact sent no answer."))
                }
                actions
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 24)
            .padding(.vertical, 48)
            .frame(maxWidth: .infinity)
        }
        .accessibilityIdentifier("flow.failure")
        .navigationBarBackButtonHidden()
    }

    /// "Review again" with its footnote while the request is open, then "Done". "Done" is the
    /// prominent action only when it is the single one.
    @ViewBuilder private var actions: some View {
        if canReviewAgain {
            Button(action: onReviewAgain) {
                Text(requestsText("Review again"))
                    .font(.title3.bold())
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .padding(.top, 8)
            Text(requestsText("You can review the request again while it is open."))
                .font(.footnote)
            Button(action: onDone) {
                Text(requestsText("Done"))
                    .foregroundStyle(Color(uiColor: .label))
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
            .controlSize(.large)
            .accessibilityIdentifier("flow.failure.done")
        } else {
            Button(action: onDone) {
                Text(
                    error == .outcomeUnknown && hasHistory
                        ? requestsText("Back to requests") : requestsText("Done")
                )
                .font(.title3.bold())
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .accessibilityIdentifier("flow.failure.done")
        }
    }

    private var title: LocalizedStringResource {
        switch error {
        case .cancelled: requestsText("Authorization canceled")
        case .timedOut: requestsText("Authorization timed out")
        case .authorizationUnavailable: requestsText("Authorization is not available")
        case .internalFailure: requestsText("Pact could not sign the answer")
        case .unavailable: requestsText("Requests are not available in this build")
        case .authenticationFailed: requestsText("Authorization failed")
        case .lockedOut: requestsText("Authorization is locked")
        case .biometricKeyEnded: requestsText("Your biometric key stopped")
        case .expired: requestsText("The request expired")
        case .notOpen: requestsText("Not open yet")
        case .outcomeUnknown: requestsText("Result unknown")
        }
    }

    /// The sentence under the title. A build without the service has none.
    private var sentence: LocalizedStringResource? {
        switch error {
        case .unavailable: nil
        case .notOpen(let date): notOpenText(date)
        case .cancelled:
            requestsText("The system prompt was canceled. Try again when you are ready.")
        case .timedOut: requestsText("The system prompt closed after its time limit. Try again.")
        case .authorizationUnavailable:
            requestsText(
                "This device cannot confirm your identity now. Check the passcode and Face ID in Settings, then try again."
            )
        case .internalFailure:
            requestsText("Pact had an internal error. Try again. If it repeats, restart Pact.")
        case .authenticationFailed:
            requestsText("The device could not confirm your identity. Try again.")
        case .lockedOut:
            requestsText(
                "Too many attempts. Unlock the device with its passcode, then review the request again."
            )
        case .biometricKeyEnded: biometricKeyEndedText
        case .expired:
            requestsText(
                "The deadline passed before the answer was ready. Ask the requester for a new request."
            )
        case .outcomeUnknown where hasHistory:
            requestsText(
                "Pact cannot confirm whether the answer was saved. Do not decide again. Unlock saved requests and check History."
            )
        case .outcomeUnknown:
            requestsText(
                "Pact cannot confirm whether the answer was saved. Do not decide again."
            )
        }
    }

    private var symbolName: String {
        switch error {
        case .cancelled: "xmark.circle"
        case .timedOut, .expired, .notOpen: "clock"
        case .authorizationUnavailable: "lock.slash"
        case .internalFailure, .unavailable: "exclamationmark.triangle"
        case .authenticationFailed: "person.crop.circle.badge.xmark"
        case .lockedOut: "lock"
        case .biometricKeyEnded: "lock.slash"
        case .outcomeUnknown: "questionmark.circle"
        }
    }
}

/// The answer was signed and committed (docs/DESIGN.md §5.2).
///
/// The status is neutral and never green: Pact did not send the answer yet.
/// The view has no animation and no success haptic.
struct AnswerCommittedView: View {
    let review: ApprovalReview
    let decision: ApprovalDecision
    var onSendAnswer: (() -> Void)?
    let onDone: () -> Void

    private var sendLine: LocalizedStringResource {
        requestsText(
            "Answer signed. Send it to the requester."
        )
    }

    private var status: StatusContent {
        if case .paymentOpinion = review.terms {
            return StatusContent(
                role: .neutral,
                symbolName: "doc.text",
                label: decision == .approve
                    ? requestsText("No objection") : requestsText("Advised against"),
                detail: sendLine
            )
        }
        return switch decision {
        case .approve:
            StatusContent(
                role: .neutral,
                symbolName: "checkmark.circle",
                label: requestsText("You approved this request"),
                detail: sendLine
            )
        case .decline:
            StatusContent(
                role: .neutral,
                symbolName: "xmark.circle",
                label: requestsText("You declined this request"),
                detail: sendLine
            )
        }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                RequesterIdentity(review: review)
                StatusView(status)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("flow.committed")
                if let onSendAnswer {
                    sendActions(onSendAnswer)
                } else {
                    doneButton.buttonStyle(.borderedProminent)
                }
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 20)
            .padding(.vertical, 24)
            .frame(maxWidth: .infinity)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .navigationTitle(Text(requestsText("Answer signed")))
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden()
    }

    private func sendActions(_ onSendAnswer: @escaping () -> Void) -> some View {
        VStack(spacing: 12) {
            Button(action: onSendAnswer) {
                Text(requestsText("Send the answer"))
                    .font(.title3.bold())
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .accessibilityIdentifier("flow.committed.send")
            doneButton
                .buttonStyle(.bordered)
                .tint(Color(uiColor: .label))
        }
    }

    private var doneButton: some View {
        Button(action: onDone) {
            Text(onSendAnswer == nil ? requestsText("Done") : requestsText("Back to requests"))
                .font(.title3.bold())
                .frame(maxWidth: .infinity)
        }
        .controlSize(.large)
        .accessibilityIdentifier("flow.committed.done")
    }
}
