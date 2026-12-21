// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

extension ApprovalTerms {
    var intent: ApprovalIntent {
        switch self {
        case .contactCheck: .contactCheck
        case .claimConfirmation: .claimConfirmation
        #if DEBUG
            case .family: .actionApproval
            case .device(.admission, _): .deviceAdmission
            case .device(.revocation, _): .deviceRevocation
        #endif
        }
    }
}

extension ApprovalIntent {
    var title: LocalizedStringResource {
        switch self {
        case .contactCheck: requestsText("Contact check")
        case .claimConfirmation: requestsText("Payment request")
        #if DEBUG
            case .actionApproval: requestsText("Family action")
            case .deviceAdmission: requestsText("Proposal to add a device")
            case .deviceRevocation: requestsText("Proposal to revoke a device")
        #endif
        }
    }

    func headline(_ name: String, incoming: Bool) -> LocalizedStringResource {
        switch self {
        case .contactCheck:
            incoming
                ? requestsText("Contact check from \(name)")
                : requestsText("Contact check for \(name)")
        case .claimConfirmation:
            incoming
                ? requestsText("Payment request from \(name)")
                : requestsText("Payment request for \(name)")
        #if DEBUG
            case .actionApproval:
                incoming
                    ? requestsText("Family action from \(name)")
                    : requestsText("Family action for \(name)")
            case .deviceAdmission:
                incoming
                    ? requestsText("Device admission proposal from \(name)")
                    : requestsText("Device admission proposal for \(name)")
            case .deviceRevocation:
                incoming
                    ? requestsText("Device revocation proposal from \(name)")
                    : requestsText("Device revocation proposal for \(name)")
        #endif
        }
    }
}

#if DEBUG
    extension FamilyAction.Kind {
        var subjectLabel: LocalizedStringResource {
            self == .collectChild
                ? requestsText("Child") : requestsText("Who will receive the keys")
        }
    }

    struct ActionTermsRows: View {
        let terms: ApprovalTerms
        var place: ReadingPlace?

        var body: some View {
            switch terms {
            case .family(let action):
                Text(
                    action.kind == .collectChild
                        ? requestsText("The requester will pick up the child.")
                        : requestsText("The requester will hand over the keys.")
                )
                .font(.headline)
                .readingRow(.term(0), in: place)
                TermsRow(action.kind.subjectLabel, value: action.subject)
                    .readingRow(.term(1), in: place)
                TermsRow(requestsText("Place"), value: action.place)
                    .readingRow(.term(2), in: place)
                TermsRow(
                    requestsText("Date and time (UTC)"),
                    value: action.atUTC,
                    style: .tabularFigures
                )
                .readingRow(.term(3), in: place)
            case .device(_, let target):
                Text(terms.intent.title).font(.headline)
                    .readingRow(.term(0), in: place)
                TermsRow(
                    requestsText("Device fingerprint"),
                    value: target.deviceID,
                    style: .tabularFigures
                )
                .readingRow(.term(1), in: place)
                TermsRow(
                    requestsText("Key bundle fingerprint"),
                    value: target.bundleHash,
                    style: .tabularFigures
                )
                .readingRow(.term(2), in: place)
                Text(
                    requestsText(
                        "Check both fingerprints against an independent source. Your answer records your decision. It does not change trust."
                    )
                )
                .readingRow(.term(3), in: place)
            case .contactCheck, .claimConfirmation: EmptyView()
            }
        }
    }
#endif
