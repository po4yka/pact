// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct RecoveryCenter: View {
        let model: SavedInbox
        let snapshot: JournalSnapshot
        let showRequests: (() -> Void)?
        let openRemote: () -> Void
        let openDevices: () -> Void
        @Environment(\.scenePhase) private var phase

        private var interrupted: [TrustHistory] {
            model.trust.history.filter { [.missing, .conflict, .rollback].contains($0.status) }
        }

        var body: some View {
            let tasks = snapshot.recoveryTasks
            let blocked = interrupted
            if !tasks.isEmpty || !blocked.isEmpty {
                Section {
                    DisclosureGroup {
                        ForEach(tasks.indices, id: \.self) { index in
                            taskRow(tasks[index])
                        }
                        ForEach(blocked.indices, id: \.self) { index in
                            let policy = blocked[index]
                            VStack(alignment: .leading) {
                                Text(verbatim: policy.secondaryName)
                                Text(verbatim: policy.secondaryID.inValueOrder()).font(
                                    .caption.monospaced()
                                )
                                Text(policy.assessment)
                                Button(
                                    requestsText("Open device links to check trust history"),
                                    action: openDevices
                                )
                            }
                        }
                    } label: {
                        Text(requestsText("Resume an exchange"))
                            .badge(tasks.count + blocked.count)
                    }
                    .accessibilityIdentifier("directory.recovery")
                }
                .disabled(!model.canSwitch || phase != .active)
            }
        }

        @ViewBuilder private func taskRow(_ task: RecoveryTask) -> some View {
            switch task.kind {
            case .remotePairing:
                Button(task.kind.title, action: openRemote)
            case .introduction:
                Button(
                    task.kind.title,
                    action: openDevices
                )
            default:
                if let contact = snapshot.contacts.first(where: { $0.id == task.relationship }) {
                    VStack(alignment: .leading) {
                        Text(verbatim: contact.name).font(.headline)
                        Text(verbatim: contact.fingerprint.inValueOrder()).font(
                            .caption.monospaced()
                        )
                        if model.trust.paused(contact) {
                            Button(
                                requestsText("Open device links to check trust history"),
                                action: openDevices
                            )
                        } else if task.kind == .rotation {
                            NavigationLink {
                                if model.snapshot?.contacts.contains(contact) == true {
                                    RotationPanel(model: model, contact: contact).systemAccent()
                                }
                            } label: {
                                Text(task.kind.title)
                            }
                        } else {
                            Button(task.kind.title) {
                                let generation = model.transferGeneration
                                Task { await open(task, generation: generation) }
                            }
                        }
                    }
                }
            }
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
