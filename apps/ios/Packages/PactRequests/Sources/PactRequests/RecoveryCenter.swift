// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// The row with the number of the exchanges to continue.
    struct RecoveryCenter: View {
        let model: SavedInbox
        let snapshot: JournalSnapshot
        let open: () -> Void
        @Environment(\.scenePhase) private var phase

        var body: some View {
            let count = snapshot.recoveryTasks.count + model.interrupted.count
            if count > 0 {
                Section {
                    DirectoryRow(
                        title: requestsText("Continue exchange"),
                        symbol: "arrow.triangle.2.circlepath",
                        count: count,
                        action: open
                    )
                    .accessibilityIdentifier("directory.recovery")
                }
                .disabled(!model.canSwitch || phase != .active)
            }
        }
    }

    extension SavedInbox {
        fileprivate var interrupted: [TrustHistory] {
            trust.history.filter { [.missing, .conflict, .rollback].contains($0.status) }
        }
    }

    /// The exchanges to continue. A screen that a task opens is above this one, thus the list
    /// closes after its last task only when the user is on it.
    struct RecoveryTasks: View {
        let model: SavedInbox
        let showRequests: (() -> Void)?
        let openRemote: () -> Void
        let openDevices: () -> Void
        let close: () -> Void
        @State private var route: DirectoryRoute?
        @Environment(\.scenePhase) private var phase

        var body: some View {
            let tasks = model.snapshot?.recoveryTasks ?? []
            let blocked = model.interrupted
            List {
                if let failure = model.failure { DirectoryFailure(text: failure) }
                if let snapshot = model.snapshot {
                    ForEach(tasks.indices, id: \.self) { index in
                        Section { taskRow(tasks[index], in: snapshot) }
                    }
                    ForEach(blocked.indices, id: \.self) { index in
                        let policy = blocked[index]
                        Section {
                            DeviceIdentity(
                                name: policy.secondaryName,
                                fingerprint: policy.secondaryID,
                                large: false
                            )
                            Text(policy.assessment)
                            trustRow
                        }
                    }
                }
            }
            .tint(Color(uiColor: .label))
            .privacySensitive()
            .navigationTitle(Text(requestsText("Continue exchange")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { LockJournal(model: model) }
            .disabled(!model.canSwitch || phase != .active)
            .modifier(DirectoryRoutes(model: model, route: $route))
            .modifier(LeavesForFile(arrival: model.arrival, stays: route != nil, close: close))
            .onChange(of: tasks.isEmpty && blocked.isEmpty && route == nil) { _, done in
                if done { close() }
            }
        }

        private var trustRow: some View {
            DirectoryRow(
                title: requestsText("Trust history and permissions"),
                symbol: "person.badge.shield.checkmark"
            ) { route = .trust }
        }

        @ViewBuilder private func taskRow(_ task: RecoveryTask, in snapshot: JournalSnapshot)
            -> some View
        {
            switch task.kind {
            case .remotePairing:
                row(task, action: openRemote)
            case .introduction:
                row(task, action: openDevices)
            default:
                if let contact = snapshot.contacts.first(where: { $0.id == task.relationship }) {
                    DeviceIdentity(
                        name: contact.name,
                        fingerprint: contact.fingerprint,
                        alias: contact.localAlias,
                        large: false
                    )
                    if model.trust.paused(contact) {
                        trustRow
                    } else if task.kind == .rotation {
                        row(task) { route = .keyChange(contact.id) }
                    } else {
                        row(task) {
                            let generation = model.transferGeneration
                            Task { await open(task, generation: generation) }
                        }
                    }
                }
            }
        }

        private func row(_ task: RecoveryTask, action: @escaping () -> Void) -> some View {
            DirectoryRow(title: task.kind.title, symbol: task.kind.symbol, action: action)
        }

        private func open(_ task: RecoveryTask, generation: Int) async {
            guard phase == .active, generation == model.transferGeneration, model.canSwitch,
                model.snapshot?.recoveryTasks.contains(task) == true
            else { return }
            await model.update(.select(task.relationship))
            guard phase == .active, generation == model.transferGeneration,
                let inbox = model.inbox, inbox.selectedContact?.id == task.relationship,
                model.snapshot?.recoveryTasks.contains(task) == true
            else { return }
            showRequests?()
            switch task.kind {
            case .review: await inbox.openIncoming()
            case .resendRequest: inbox.send(.request)
            case .resendReply: inbox.send(.answer)
            case .awaitReply, .rotation, .introduction, .remotePairing: break
            }
        }
    }

    private extension RecoveryTask.Kind {
        var symbol: String {
            switch self {
            case .review: "doc.text.magnifyingglass"
            case .resendRequest, .resendReply: "arrow.clockwise"
            case .awaitReply: "clock"
            case .rotation: "key"
            case .remotePairing: "person.badge.plus"
            case .introduction: "iphone"
            }
        }

        var title: LocalizedStringResource {
            switch self {
            case .review: requestsText("Review saved request")
            case .resendRequest: requestsText("Check request before resending")
            case .resendReply: requestsText("Check reply before resending")
            case .awaitReply: requestsText("Waiting for a reply · Open requests")
            case .rotation: requestsText("Resume key change")
            case .remotePairing: requestsText("Resume remote pairing")
            case .introduction: requestsText("Select a phone to resume the introduction")
            }
        }
    }
#endif
