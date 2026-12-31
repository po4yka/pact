// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

extension ApprovalTerms {
    var intent: ApprovalIntent {
        switch self {
        case .contactCheck: .contactCheck
        case .claimConfirmation: .claimConfirmation
        case .detailsConfirmation: .detailsConfirmation
        case .paymentOpinion: .paymentOpinion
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
        case .detailsConfirmation: requestsText("Number or account check")
        case .paymentOpinion: requestsText("Opinion on a payment")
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
        case .detailsConfirmation:
            incoming
                ? requestsText("Number or account check from \(name)")
                : requestsText("Number or account check for \(name)")
        case .paymentOpinion:
            incoming
                ? requestsText("Opinion request from \(name)")
                : requestsText("Opinion request for \(name)")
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

    /// The core signs the time as UTC text with minute precision.
    enum ActionTime {
        private static var formatter: DateFormatter {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US_POSIX")
            formatter.calendar = Calendar(identifier: .gregorian)
            formatter.timeZone = .gmt
            formatter.isLenient = false
            formatter.dateFormat = "yyyy-MM-dd HH:mm"
            return formatter
        }

        static func text(_ date: Date) -> String { formatter.string(from: date) }

        static func date(_ text: String) -> Date? { formatter.date(from: text) }

        static func apply(_ date: Date, to action: FamilyAction) -> FamilyAction {
            var action = action
            action.atUTC = text(date)
            return action
        }

        static func nextHour(after date: Date) -> Date {
            Date(timeIntervalSince1970: (date.timeIntervalSince1970 / 3600).rounded(.down) * 3600)
                .addingTimeInterval(3600)
        }

        /// The day of the week and the time zone prevent a wrong day near midnight.
        static func local(_ text: String, locale: Locale, timeZone: TimeZone) -> String? {
            date(text)?.formatted(
                Date.FormatStyle(
                    locale: locale,
                    calendar: Calendar(identifier: .gregorian),
                    timeZone: timeZone
                )
                .weekday(.wide).day().month(.wide).year().hour().minute().timeZone()
            )
        }
    }

    struct ActionTermsRows: View {
        let terms: ApprovalTerms
        var place: ReadingPlace?
        @Environment(\.locale) private var locale
        @Environment(\.timeZone) private var timeZone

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
                if let local = ActionTime.local(action.atUTC, locale: locale, timeZone: timeZone) {
                    TermsRow(requestsText("Date and time on this phone"), value: local)
                        .readingRow(.term(3), in: place)
                }
                TermsRow(
                    requestsText("Date and time (UTC)"),
                    value: action.atUTC,
                    style: .tabularFigures
                )
                .readingRow(.term(4), in: place)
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
            case .contactCheck, .claimConfirmation, .detailsConfirmation, .paymentOpinion:
                EmptyView()
            }
        }
    }
#endif
