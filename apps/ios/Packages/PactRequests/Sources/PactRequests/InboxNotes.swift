// SPDX-License-Identifier: MPL-2.0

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
