// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The sheet that confirms an approval (docs/DESIGN.md §5.2, §5.2.2).
///
/// The privacy cover is on the root of the sheet, because the cover of the
/// scene does not hide a presented view.
struct ApprovalConfirmationSheet: View {
    let review: ApprovalReview
    let inputProtection: Duration
    let onApprove: () -> Void
    let onCancel: () -> Void
    var callerAdvice = false

    @State private var isCovered = true

    var body: some View {
        ApprovalConfirmationContent(
            review: review,
            inputProtection: inputProtection,
            isCovered: isCovered,
            onApprove: onApprove,
            onCancel: onCancel,
            callerAdvice: callerAdvice
        )
        .privacyCover { capture in isCovered = capture != .notCaptured }
    }
}

/// The content of the sheet without the privacy cover.
///
/// The approve button ignores input for `inputProtection` each time the view
/// appears, each time the scene becomes active again, and each time a capture
/// of the scene ends. The protection starts at once when the scene stops being
/// active or a capture starts, so the button never takes input in the moment
/// when the privacy cover goes away. It shows no countdown
/// and no progress, and nothing happens when the time ends. The cancel button
/// is never disabled.
struct ApprovalConfirmationContent: View {
    let review: ApprovalReview
    let inputProtection: Duration
    let isCovered: Bool
    let onApprove: () -> Void
    let onCancel: () -> Void

    @Environment(\.scenePhase) private var scenePhase
    private let callerAdvice: Bool
    private let now: Date?
    @State private var isProtected: Bool
    @Environment(\.dynamicTypeSize) private var size
    @State private var place = ReadingPlace()
    @State private var activations = 0

    init(
        review: ApprovalReview,
        inputProtection: Duration,
        isCovered: Bool = false,
        now: Date? = nil,
        onApprove: @escaping () -> Void,
        onCancel: @escaping () -> Void,
        callerAdvice: Bool = false
    ) {
        self.callerAdvice = callerAdvice
        self.now = now
        self.review = review
        self.inputProtection = inputProtection
        self.isCovered = isCovered
        self.onApprove = onApprove
        self.onCancel = onCancel
        _isProtected = State(initialValue: inputProtection > .zero)
    }

    private var summary: some View {
        Section {
            if case .claimConfirmation = review.terms {
                Text(requestsText("Did you request this transfer?"))
                    .font(.title2.bold()).accessibilityAddTraits(.isHeader)
            }
            RequesterIdentity(review: review)
                .readingRow(.start, in: place)
                .accessibilityIdentifier("confirm.requester")
            Text(sentence)
            if case .claimConfirmation = review.terms {
                DeadlineText(
                    expiresAt: review.expiresAt,
                    freshness: review.freshness,
                    now: now
                )
            }
            PromptCountLine(prompts: review.authorizationPrompts)
        }
    }

    private var confirmationLabel: LocalizedStringResource {
        if case .claimConfirmation = review.terms {
            return requestsText("I confirm I requested")
        }
        return review.approveLabel
    }

    private var confirmationTitle: LocalizedStringResource {
        switch review.terms {
        case .claimConfirmation:
            return size.isAccessibilitySize
                ? requestsText("Confirmation") : requestsText("Confirm request")
        case .paymentOpinion: return review.terms.intent.title
        default: return requestsText("Confirm your approval")
        }
    }

    private var sentence: LocalizedStringResource {
        switch review.terms {
        case .contactCheck:
            requestsText("You are about to answer the contact check.")
        case .claimConfirmation:
            requestsText("Pact does not transfer money.")
        case .detailsConfirmation(let detail):
            detail.confirmation
        case .paymentOpinion:
            requestsText(
                "You answer that you do not object to this transfer. This gives no permission to pay."
            )
        #if DEBUG
            case .family:
                requestsText("You approve this action.")
            case .device(.admission, _):
                requestsText("You approve adding this device.")
            case .device(.revocation, _):
                requestsText("You approve revoking this device.")
        #endif
        }
    }

    /// What an approval with the ordinary key shows the contact (ADR-054).
    @ViewBuilder private var ordinaryKeyWarning: some View {
        if review.biometricKey == .skipped {
            Section {
                Text(requestsText("The contact will see that you did not use your biometric key."))
                    .accessibilityIdentifier("confirm.withoutBiometricKey")
            }
        }
    }

    var body: some View {
        NavigationStack {
            List {
                summary
                TermsSection(terms: review.terms, place: place)
                ordinaryKeyWarning
                if callerAdvice {
                    CallerAdviceSection(place: place)
                }
                Section {
                    VStack(spacing: 12) {
                        Button(action: onApprove) {
                            DecisionLabel(title: confirmationLabel, terms: review.terms)
                        }
                        .buttonStyle(.borderedProminent)
                        .buttonBorderShape(.roundedRectangle(radius: 16))
                        .disabled(isProtected)
                        .accessibilityIdentifier("confirm.approve")
                    }
                    .readingRow(.decision, in: place)
                    .controlSize(.large)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
                }
            }
            .modifier(place)
            .readingPane()
            .keepsNavigationActionsVisible()
            .navigationTitle(Text(confirmationTitle))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(action: onCancel) {
                        Text(requestsText("Cancel"))
                    }
                    .accessibilityIdentifier("confirm.cancel")
                }
            }
        }
        .task(id: activations) { await protectInput() }
        .onChange(of: scenePhase) { _, phase in
            protectNow()
            if phase == .active { activations += 1 }
        }
        .onChange(of: isCovered) { _, covered in
            protectNow()
            if !covered { activations += 1 }
        }
    }

    private func protectNow() {
        if inputProtection > .zero { isProtected = true }
    }

    private func protectInput() async {
        isProtected = inputProtection > .zero
        guard isProtected else { return }
        do {
            try await Task.sleep(for: inputProtection)
            isProtected = false
        } catch {
            return
        }
    }
}
