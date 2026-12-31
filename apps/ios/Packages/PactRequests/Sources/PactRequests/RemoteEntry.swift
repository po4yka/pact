// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import SwiftUI

    /// The action that starts, continues or reviews a remote exchange.
    struct RemoteEntry: View {
        let model: SavedInbox
        let snapshot: JournalSnapshot
        let open: () -> Void

        static let invitation = "directory.invitation"

        private var stage: LocalizedStringResource? {
            model.invitation == nil && !snapshot.remoteStage.isEmpty
                ? RemoteStep(snapshot.remoteStage).title : nil
        }

        var body: some View {
            let title =
                if model.invitation != nil {
                    requestsText("Review received file")
                } else if stage != nil {
                    requestsText("Continue exchange")
                } else {
                    requestsText("Add a contact remotely")
                }
            let details =
                [
                    stage,
                    requestsText(
                        "More requests open after 24 hours. Family requests need a meeting in person."
                    ),
                ]
                .compactMap(\.self)
            DirectoryRow(
                title: title,
                symbol: model.invitation == nil ? "person.badge.plus" : "doc",
                details: details,
                action: open
            )
            .accessibilityLabel(Text(title))
            .accessibilityValue(
                Text(verbatim: details.map { String(localized: $0) }.joined(separator: " "))
            )
        }
    }
#endif
