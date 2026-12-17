// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

/// The deadline of a request (docs/DESIGN.md §5.2).
///
/// An interactive request shows the whole minutes that remain and updates once
/// a minute. A deferred request shows its date and time in the language of the
/// app. The text never shows seconds. A timer never decides: the text only
/// informs.
struct DeadlineText: View {
    let expiresAt: Date
    let freshness: ApprovalFreshness
    /// A fixed time for tests. `nil` uses the time of the timeline.
    let now: Date?

    @Environment(\.locale) private var locale
    @Environment(\.calendar) private var calendar
    @Environment(\.timeZone) private var timeZone

    /// The whole minutes from `now` to `expiresAt`. A value below 1 means
    /// less than one minute.
    static func minutesRemaining(until expiresAt: Date, now: Date) -> Int {
        let seconds = expiresAt.timeIntervalSince(now)
        return seconds < 60 ? 0 : Int(seconds / 60)
    }

    static func interactiveText(until expiresAt: Date, now: Date) -> LocalizedStringResource {
        if now >= expiresAt { return requestsText("The request expired") }
        let minutes = minutesRemaining(until: expiresAt, now: now)
        return minutes < 1
            ? requestsText("The request ends in less than 1 minute")
            : requestsText("The request ends in \(minutes) minutes")
    }

    /// The moments when the interactive text changes: each whole minute before
    /// the deadline, and the deadline itself. The dates are in ascending order.
    static func updates(until expiresAt: Date, from start: Date) -> [Date] {
        guard expiresAt > start else { return [] }
        let count = Int(expiresAt.timeIntervalSince(start) / 60) + 1
        return (0...count)
            .map { expiresAt.addingTimeInterval(-60 * Double($0)) }
            .filter { $0 > start }
            .reversed()
    }

    var body: some View {
        switch freshness {
        case .interactive:
            TimelineView(.explicit(Self.updates(until: expiresAt, from: now ?? Date.now))) {
                context in
                Text(Self.interactiveText(until: expiresAt, now: now ?? context.date))
                    .monospacedDigit()
                    .accessibilityIdentifier("review.deadline")
            }
        case .deferred:
            let style = Date.FormatStyle(
                date: .abbreviated,
                time: .shortened,
                locale: locale,
                calendar: calendar,
                timeZone: timeZone
            )
            if (now ?? Date.now) >= expiresAt {
                Text(requestsText("The request expired"))
            } else {
                Text(requestsText("Answer by \(expiresAt.formatted(style))"))
                    .monospacedDigit()
            }
        }
    }
}
