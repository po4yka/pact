// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

struct ContactCheckNote: View {
    var body: some View {
        Text(
            requestsText(
                "A contact check asks the other phone to confirm that it is still the phone you paired with. It does not identify the person who holds it."
            )
        )
        .font(.footnote)
        .foregroundStyle(Color(uiColor: .label))
        .fixedSize(horizontal: false, vertical: true)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .accessibilityIdentifier("inbox.contactCheckNote")
    }
}

/// The state of the request that this device sent. After the deadline nobody waits, and a new send is too late.
struct SentStatus<Again: View>: View {
    let deadline: SentDeadline?
    let now: Date?
    @ViewBuilder let again: Again

    var body: some View {
        if let deadline {
            TimelineView(.explicit([.distantPast, deadline.expiresAt])) { context in
                let open = now ?? context.date < deadline.expiresAt
                VStack(alignment: .leading, spacing: 4) {
                    if open { waiting }
                    DeadlineText(
                        expiresAt: deadline.expiresAt,
                        freshness: deadline.freshness,
                        now: now
                    )
                    .font(.subheadline)
                    .foregroundStyle(Color(uiColor: .label))
                    .fixedSize(horizontal: false, vertical: true)
                    if open { again }
                }
            }
        } else {
            waiting
            again
        }
    }

    private var waiting: some View {
        Text(requestsText("No answer yet. When you get it, paste it or open its file in Requests."))
            .font(.subheadline)
            .foregroundStyle(Color(uiColor: .label))
            .fixedSize(horizontal: false, vertical: true)
    }
}

#if DEBUG
    /// Why the inbox of a paused contact has no actions.
    struct PausedNote: View {
        var body: some View {
            Section {
                Text(
                    requestsText(
                        "Requests with this contact are paused. You cannot send requests or check files for this contact."
                    )
                )
                .accessibilityIdentifier("inbox.paused")
            }
        }
    }
#endif

/// A cancel of an incoming request closes it here, so the texts name another effect.
extension InboxModel {
    var cancelAction: LocalizedStringResource {
        incoming == nil
            ? requestsText("Cancel request locally") : requestsText("Close without answering")
    }

    var cancelTitle: LocalizedStringResource {
        incoming == nil
            ? requestsText("Cancel this request locally?")
            : requestsText("Close this request without answering?")
    }

    var cancelEffect: LocalizedStringResource {
        incoming == nil
            ? requestsText("The other device will not receive a cancellation.")
            : requestsText(
                "You cannot open this request again. The contact gets no answer. History keeps a record."
            )
    }
}
