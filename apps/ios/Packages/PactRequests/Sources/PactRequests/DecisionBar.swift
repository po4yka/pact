// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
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
                        label(Text(review.approveLabel))
                    }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("review.decision.approve")
                case .decline:
                    Button(action: onDecline) {
                        label(Text(requestsText("Decline request")))
                    }
                    .buttonStyle(.bordered)
                    .tint(Color(uiColor: .label))
                    .accessibilityIdentifier("review.decision.decline")
                }
            }
        }
        .controlSize(.large)
    }

    private func label(_ text: Text) -> some View {
        text
            .font(.title3.bold())
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
    }
}
