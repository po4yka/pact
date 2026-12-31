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
    /// The separate action that approves with the ordinary key (ADR-054), if the flow offers it.
    var onApproveOrdinary: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 12) {
            ForEach(review.permittedDecisions, id: \.self) { decision in
                switch decision {
                case .approve: approveButtons
                case .decline:
                    Button(action: onDecline) {
                        DecisionLabel(title: review.declineLabel, terms: review.terms)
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

    /// The approve button, or why the biometric key cannot sign, and the action of the
    /// ordinary key (ADR-054).
    @ViewBuilder private var approveButtons: some View {
        if let problem = review.biometricKey.problem {
            Text(reason(problem))
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("review.biometricUnusable")
        } else {
            Button(action: onApprove) {
                DecisionLabel(title: review.approveLabel, terms: review.terms)
            }
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(.roundedRectangle(radius: 16))
            .accessibilityIdentifier("review.decision.approve")
        }
        if let onApproveOrdinary {
            Button(action: onApproveOrdinary) {
                DecisionLabel(
                    title: requestsText("Approve without the biometric key"),
                    terms: review.terms
                )
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.roundedRectangle(radius: 16))
            .tint(Color(uiColor: .label))
            .accessibilityIdentifier("review.decision.approveOrdinary")
        }
    }

    /// Why the key cannot sign, and how the contact gets a key again.
    private func reason(_ problem: BiometricKeyProblem) -> LocalizedStringResource {
        switch problem {
        case .off:
            requestsText(
                "The biometric key is off on this phone. To use a key with this contact again, turn it on in Settings, then meet the contact and change the relationship. On the pairing screen, select “A contact with the same phone”."
            )
        case .ended:
            requestsText(
                "The biometrics on this phone changed, so the biometric key stopped. To use a key with this contact again, make a new one in Settings, then meet the contact and change the relationship. On the pairing screen, select “A contact with the same phone”."
            )
        case .replaced:
            requestsText(
                "This contact stored another biometric key than the one on this phone. To use this key with the contact, meet and change the relationship. On the pairing screen, select “A contact with the same phone”."
            )
        case .blocked:
            requestsText(
                "Pact cannot use Face ID or Touch ID now. Check in Settings that it is set up and that Pact may use it, then try again."
            )
        case .unknown:
            requestsText(
                "Pact cannot read the biometric key now and does not know why. Try again later."
            )
        }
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
