// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The buttons of the decisions that the core permits, in the order of the
/// core (docs/DESIGN.md §5.2).
///
/// The buttons have the same width. The approve button is prominent. The
/// labels use a bold 20 pt font, because white on the system blue passes the
/// contrast check only as large text. A button has no keyboard shortcut and no
/// role. The decline button is never disabled and has no confirmation.
struct DecisionBar: View {
    let review: ApprovalReview
    let onApprove: () -> Void
    let onDecline: () -> Void

    var body: some View {
        VStack(spacing: 12) {
            ForEach(review.permittedDecisions, id: \.self) { decision in
                switch decision {
                case .approve:
                    Button(action: onApprove) {
                        DecisionLabel(title: review.approveLabel, terms: review.terms)
                    }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.roundedRectangle(radius: 16))
                    .accessibilityIdentifier("review.decision.approve")
                case .decline:
                    Button(action: onDecline) {
                        DecisionLabel(
                            title: requestsText("Decline request"),
                            terms: review.terms
                        )
                    }
                    .buttonStyle(.bordered)
                    .buttonBorderShape(.roundedRectangle(radius: 16))
                    .tint(Color(uiColor: .label))
                    .accessibilityIdentifier("review.decision.decline")
                }
            }
        }
        .controlSize(.large)
    }
}

/// Keep the amount in the same button. Each line grows with Dynamic Type.
struct DecisionLabel: View {
    let title: LocalizedStringResource
    let terms: ApprovalTerms

    var body: some View {
        VStack(spacing: 2) {
            Text(title)
            if case .claimConfirmation(let claim) = terms {
                Text(verbatim: claim.amount.inValueOrder())
            }
        }
        .font(.title3.bold())
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity)
    }
}
