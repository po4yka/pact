// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CloudKit
    import Combine
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct CloudAlertsButton: View {
        let model: SavedInbox
        @State private var showing = false

        var body: some View {
            if CloudAlerts.read != nil {
                Button(requestsText("iCloud alerts between iPhones")) { showing = true }
                    .sheet(isPresented: $showing) {
                        if model.snapshot != nil { CloudSettings(model: model) }
                    }
            }
        }
    }

    private struct CloudSettings: View {
        let model: SavedInbox
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @Environment(\.nearbyScanner) private var scanner
        @State private var contact: SavedContact?
        @State private var code: String?
        @State private var receiving = false
        @State private var sending = false
        @State private var pending = false
        @State private var otherOwner = false
        @State private var scanning = false
        @State private var denied = false
        @State private var busy = false
        @State private var retired = false
        @State private var failure: CloudAlerts.Failure?

        var body: some View {
            NavigationStack {
                List {
                    if let snapshot = model.snapshot {
                        disclosure
                        if busy {
                            ProgressView()
                        } else if let contact {
                            settings(contact)
                        } else {
                            ForEach(snapshot.contacts) { person in
                                Button {
                                    contact = person
                                    refresh()
                                } label: {
                                    identity(person)
                                }
                            }
                        }
                        status
                    }
                }
                .navigationTitle(Text(requestsText("iCloud alerts between iPhones")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { close() }
                    }
                }
            }
            .privacyCover()
            .onAppear { refresh() }
            .onDisappear { retire() }
            .onReceive(
                NotificationCenter.default.publisher(for: .CKAccountChanged)
                    .receive(on: DispatchQueue.main)
            ) { _ in close() }
            .onChange(of: phase) { _, next in
                if next == .background { close() }
            }
        }

        private var disclosure: some View {
            Section {
                Text(
                    requestsText(
                        "Choose the paired iPhone. Both people need iCloud. Each direction is optional."
                    )
                )
                Text(
                    requestsText(
                        "Apple sees the accounts, times and tags. Other app users can read public tags, times and the creator ID. They could send unwanted alerts."
                    )
                )
                Text(
                    requestsText(
                        "An alert has no request details. Transfer the request separately and verify it in Pact."
                    )
                )
            }
        }

        private func identity(_ person: SavedContact) -> some View {
            VStack(alignment: .leading) {
                Text(verbatim: person.name)
                Text(verbatim: person.fingerprint.inValueOrder()).font(.caption.monospaced())
            }
            .fixedSize(horizontal: false, vertical: true)
            .privacySensitive()
        }

        @ViewBuilder private func settings(_ person: SavedContact) -> some View {
            identity(person)
                .task(id: person.id) { await checkOwner(person.id) }
            if otherOwner {
                Text(
                    requestsText(
                        "Some alerts belong to another iCloud account. Use the original account or turn them off here."
                    )
                )
            }
            if scanning, let scanner {
                camera(scanner)
            } else {
                if receiving {
                    if let code {
                        Text(
                            requestsText(
                                "Show this code only to the selected person in private. To replace it, stop receiving alerts and enable them again."
                            )
                        )
                        PairingQrImage(part: code).aspectRatio(1, contentMode: .fit)
                            .privacySensitive()
                    }
                    Button(requestsText("Stop receiving alerts")) {
                        run {
                            try CloudAlerts.update { $0.stop(person.id) }
                            code = nil
                            await CloudAlerts.clean()
                        }
                    }
                    Text(requestsText("Ask the other person to stop sending alerts too."))
                } else {
                    Button(requestsText("Receive alerts and show code")) {
                        run { try await receive(person.id) }
                    }
                }
                if sending {
                    Button(requestsText("Stop sending alerts")) {
                        run { try CloudAlerts.update { $0.sending[person.id] = nil } }
                    }
                } else if scanner != nil {
                    Button(requestsText("Scan to send alerts")) {
                        code = nil
                        scanning = true
                    }
                }
            }
        }

        @ViewBuilder private func camera(_ scanner: PairingScanner) -> some View {
            Text(
                requestsText(
                    "Scan the code on the selected iPhone in person. This lets Pact send an alert when you create a request."
                )
            )
            if denied {
                CameraSettings()
            }
            scanner.make(
                PairingScanRequest(
                    message: .offer,
                    onText: scan,
                    onCameraDenied: { denied = $0 }
                )
            )
            .scannerHeight()
            .frame(height: denied ? 0 : nil)
        }

        @ViewBuilder private var status: some View {
            if let failure {
                Text(
                    failure == .permission
                        ? requestsText("Allow notifications in Settings first.")
                        : requestsText(
                            "Could not update alerts. Check iCloud, the connection and the selected device."
                        )
                )
            }
            if pending && !busy {
                Text(
                    requestsText(
                        "Some alerts may still arrive. Retry removal with the original iCloud account."
                    )
                )
                Button(requestsText("Retry removal")) { run { await CloudAlerts.clean() } }
            }
        }

        private func checkOwner(_ id: Data) async {
            guard sending || receiving else {
                otherOwner = false
                return
            }
            let start = CloudAlerts.generation
            let owner = try? await CloudAlerts.account()
            guard current, start == CloudAlerts.generation else { return }
            guard let owner, let book = try? CloudAlerts.load() else {
                failure = .unavailable
                return
            }
            otherOwner = book.hasOtherOwner(for: id, account: owner)
        }

        private func refresh() {
            guard let book = try? CloudAlerts.load() else { failure = .unavailable; return }
            pending = !book.subscriptions.isEmpty || !book.triggers.isEmpty
            guard let id = contact?.id else { return }
            receiving = book.receiving[id] != nil
            sending = book.sending[id] != nil
        }

        private var current: Bool {
            !retired && phase == .active && model.snapshot != nil && !Task.isCancelled
        }

        private func run(_ operation: @escaping () async throws -> Void) {
            guard !busy, current else { return }
            busy = true
            failure = nil
            Task {
                defer { busy = false }
                guard current else { return }
                do { try await operation() } catch {
                    failure = error as? CloudAlerts.Failure ?? .unavailable
                    await CloudAlerts.clean()
                }
                if current { refresh() }
            }
        }

        private func receive(_ id: Data) async throws {
            let result = await model.readOperation(.notificationInvitation(id))
            guard current, case .invitation(let text, let tag) = result else {
                throw CloudAlerts.Failure.unavailable
            }
            try await CloudAlerts.receive(id: id, tag: tag) { current }
            if current { code = text }
        }

        private func scan(_ text: String) {
            guard let id = contact?.id, current, scanning, !busy else { return }
            scanning = false
            run {
                let check = PortableAction.notificationTag(id, text, nil)
                guard text.utf8.count <= 256,
                    case .notificationTag(.some) = await model.readOperation(check),
                    current
                else { throw CloudAlerts.Failure.unavailable }
                try await CloudAlerts.enableSending(id: id, code: text) { current }
            }
        }

        private func retire() {
            retired = true
            contact = nil
            scanning = false
            code = nil
        }

        private func close() {
            retire()
            dismiss()
        }
    }
#endif
