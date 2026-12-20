// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Observation
    import PactCoreFFI
    import SwiftUI
    import UserNotifications

    /// Limit opt-in to this unlocked session. Serialize writes so a late
    /// update cannot restore the count after lock or opt-out.
    @Observable final class PendingBadge {
        private(set) var enabled = false
        private(set) var unavailable = false
        private(set) var asking = false
        private var generation = 0
        @ObservationIgnored private var writer: Task<Void, Never>?
        @ObservationIgnored private var poll: Task<Void, Never>?

        func set(_ show: Bool, directory: SavedInbox) async {
            guard show else { stop(); return }
            guard directory.snapshot != nil, !asking, !enabled else { return }
            asking = true
            let start = generation
            let center = UNUserNotificationCenter.current()
            _ = try? await center.requestAuthorization(options: .badge)
            let settings = await center.notificationSettings()
            guard generation == start, directory.snapshot != nil else { return }
            asking = false
            unavailable = settings.badgeSetting != .enabled
            enabled = !unavailable
            guard enabled else { return }
            refresh(directory)
            poll = Task { [weak self, weak directory] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(30))
                    guard let self, let directory, !Task.isCancelled else { return }
                    if !directory.busy && directory.inbox?.flow == nil { refresh(directory) }
                }
            }
        }

        func refresh(_ directory: SavedInbox) {
            guard enabled else { return }
            let prior = writer
            let start = generation
            writer = Task { [weak self, weak directory] in
                await prior?.value
                guard let self, let directory, generation == start,
                    case .pendingCount(let count) = await directory.readOperation(.pendingCount),
                    generation == start
                else { return }
                do { try await UNUserNotificationCenter.current().setBadgeCount(count) } catch {
                    if generation == start { stop(); unavailable = true }
                }
            }
        }

        func stop() {
            generation += 1
            asking = false
            unavailable = false
            poll?.cancel()
            poll = nil
            guard enabled else { return }
            enabled = false
            let prior = writer
            writer = Task {
                await prior?.value
                try? await UNUserNotificationCenter.current().setBadgeCount(0)
            }
        }
    }

    struct PendingBadgeSetting: View {
        let model: SavedInbox

        var body: some View {
            Section {
                Toggle(
                    isOn: Binding(
                        get: { model.badge.enabled },
                        set: { value in
                            Task { await model.badge.set(value, directory: model) }
                        }
                    )
                ) {
                    Text(requestsText("Show requests awaiting review on the app icon"))
                }.disabled(model.badge.asking)
                if model.badge.unavailable {
                    Text(requestsText("Allow badges in notification settings."))
                }
            } footer: {
                Text(
                    requestsText(
                        "The count is visible outside Pact until the journal locks. It includes only requests you need to answer."
                    )
                )
            }
        }
    }
#endif
