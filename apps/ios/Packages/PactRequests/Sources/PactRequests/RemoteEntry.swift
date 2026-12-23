// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import SwiftUI

    /// The action that starts, continues or reviews a remote exchange.
    struct RemoteEntry: View {
        let model: SavedInbox
        let snapshot: JournalSnapshot
        let open: () -> Void

        var body: some View {
            Section {
                Button(action: open) { label }
            } footer: {
                Text(requestsText("Contact checks only until you meet in person."))
                    .foregroundStyle(Color(uiColor: .label))
            }
        }

        @ViewBuilder private var label: some View {
            if model.invitation != nil {
                Text(requestsText("Review received file"))
            } else if !snapshot.remoteStage.isEmpty {
                VStack(alignment: .leading) {
                    Text(requestsText("Continue exchange"))
                    Text(RemoteStep(snapshot.remoteStage).title).font(.caption)
                }
            } else {
                Text(requestsText("Add a contact remotely"))
            }
        }
    }
#endif
