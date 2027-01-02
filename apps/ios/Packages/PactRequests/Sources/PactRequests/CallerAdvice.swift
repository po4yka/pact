// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

#if DEBUG
    /// The trial of a platform sign that a caller guides the user
    /// (docs/research/2026-12-26-trust-insights.md). A trial build installs the
    /// check. The answer is local advice: Pact does not store it or send it.
    public enum CallerAdvice {
        /// Returns `true` when the platform sees the sign. `false` does not mean that an action is
        /// safe.
        public static var check: (() async -> Bool)?
        /// The number of reviews on screen. The permission question of the system waits for none.
        public internal(set) static var openReviews = 0
    }
#endif

/// The advice after a caller sign. It is a warning only: no state of this view
/// says that an action is safe.
struct CallerAdviceSection: View {
    var place: ReadingPlace?

    private static var label: LocalizedStringResource {
        requestsText("Is someone telling you what to do?")
    }

    private static var detail: LocalizedStringResource {
        requestsText(
            "If you are on a call, end it. Then call your contact on a number that you know."
        )
    }

    /// Both lines, so that VoiceOver says the instruction and not only the question.
    static var announcement: String {
        "\(String(localized: label)) \(String(localized: detail))"
    }

    var body: some View {
        Section {
            StatusView(
                StatusContent(
                    role: .attention,
                    symbolName: "exclamationmark.bubble",
                    label: Self.label,
                    detail: Self.detail
                )
            )
            .readingRow(.caller, in: place)
            .statusRow()
            .accessibilityIdentifier("review.callerAdvice")
        }
    }
}
