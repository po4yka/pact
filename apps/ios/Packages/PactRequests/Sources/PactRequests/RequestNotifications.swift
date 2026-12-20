// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import SwiftUI
    import UserNotifications

    enum RequestNotifications {
        static func request() -> UNNotificationRequest {
            let content = UNMutableNotificationContent()
            content.body = String(localized: requestsText("New Pact request"))
            return UNNotificationRequest(
                identifier: "PactNewRequest",
                content: content,
                trigger: nil
            )
        }

        static func alertStatus(_ status: UNAuthorizationStatus, _ alert: UNNotificationSetting)
            -> UNAuthorizationStatus
        {
            status == .authorized && alert != .enabled ? .denied : status
        }

        static func deliver() {
            Task {
                let center = UNUserNotificationCenter.current()
                let settings = await center.notificationSettings()
                guard
                    alertStatus(settings.authorizationStatus, settings.alertSetting) == .authorized
                else { return }
                try? await center.add(request())
            }
        }
    }

    struct RequestNotificationSettings: View {
        @Environment(\.scenePhase) private var phase
        @Environment(\.openURL) private var open
        @State private var status: UNAuthorizationStatus?
        @State private var failed = false
        @State private var asking = false

        var body: some View {
            Section {
                if status == .notDetermined {
                    Button(requestsText("Allow request notifications")) {
                        asking = true
                        Task { await ask() }
                    }
                    .disabled(asking)
                } else if let status {
                    Text(
                        status == .authorized
                            ? requestsText("Notifications are on.")
                            : requestsText("Notifications are off.")
                    )
                    Button(requestsText("Open notification settings")) {
                        if let url = URL(string: UIApplication.openNotificationSettingsURLString) {
                            open(url)
                        }
                    }
                } else {
                    ProgressView()
                }
                if failed { Text(requestsText("Could not request permission. Try again.")) }
            } header: {
                Text(requestsText("Request notifications"))
            } footer: {
                Text(
                    requestsText(
                        "Pact can show an alert when you open a new verified request. The alert contains no names or request details."
                    )
                )
            }
            .task(id: phase) {
                guard phase == .active else { return }
                await refresh()
            }
        }

        private func refresh() async {
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            guard !Task.isCancelled else { return }
            status = RequestNotifications.alertStatus(
                settings.authorizationStatus,
                settings.alertSetting
            )
        }

        private func ask() async {
            defer { asking = false }
            failed = false
            do {
                _ = try await UNUserNotificationCenter.current().requestAuthorization(
                    options: .alert
                )
            } catch {
                failed = true
            }
            await refresh()
        }
    }
#endif
