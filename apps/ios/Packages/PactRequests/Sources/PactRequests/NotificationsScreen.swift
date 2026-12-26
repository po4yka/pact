// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import SwiftUI

    struct NotificationsScreen: View {
        let model: SavedInbox

        var body: some View {
            List {
                if model.snapshot != nil {
                    RequestNotificationSettings()
                    PendingBadgeSetting(model: model)
                    CloudAlertsButton(model: model)
                }
            }
            .navigationTitle(Text(requestsText("Notifications")))
            .toolbar { LockJournal(model: model) }
            .disabled(!model.canSwitch)
        }
    }
#endif
