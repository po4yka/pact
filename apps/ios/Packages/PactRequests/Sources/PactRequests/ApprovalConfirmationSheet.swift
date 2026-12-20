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

    @State private var isCovered = true

    var body: some View {
        ApprovalConfirmationContent(
            review: review,
            inputProtection: inputProtection,
            isCovered: isCovered,
            onApprove: onApprove,
            onCancel: onCancel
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
    @State private var isProtected: Bool
    @State private var activations = 0

    init(
        review: ApprovalReview,
        inputProtection: Duration,
        isCovered: Bool = false,
        onApprove: @escaping () -> Void,
        onCancel: @escaping () -> Void
    ) {
        self.review = review
        self.inputProtection = inputProtection
        self.isCovered = isCovered
        self.onApprove = onApprove
        self.onCancel = onCancel
        _isProtected = State(initialValue: inputProtection > .zero)
    }

    private var sentence: LocalizedStringResource {
        switch review.terms {
        case .contactCheck:
            requestsText("You are about to answer the contact check.")
        case .claimConfirmation:
            requestsText(
                "You confirm that you asked for this payment. Pact does not transfer money."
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

    var body: some View {
        NavigationStack {
            List {
                Section {
                    RequesterIdentity(review: review)
                        .accessibilityIdentifier("confirm.requester")
                    Text(sentence)
                    PromptCountLine(prompts: review.authorizationPrompts)
                }
                TermsSection(terms: review.terms)
                Section {
                    VStack(spacing: 12) {
                        Button(action: onApprove) {
                            Text(review.approveLabel)
                                .font(.title3.bold())
                                .multilineTextAlignment(.center)
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(isProtected)
                        .accessibilityIdentifier("confirm.approve")
                    }
                    .controlSize(.large)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
                }
            }
            .navigationTitle(Text(requestsText("Confirm your approval")))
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
