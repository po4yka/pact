// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Observation
    import PactCoreFFI
    import PactDesign
    public import SwiftUI

    extension EnvironmentValues {
        /// The user can choose to apply the archive's preference to this session.
        @Entry public var archiveHaptics: Binding<Bool>?
    }

    /// The presenting directory owns this state for one open sheet. Never persist a key.
    @Observable
    final class ArchiveSession: Identifiable {
        var importing = false
        var exportConsent = false
        var document: TransferFile?
        var created = NewArchiveKey()
        var file: Data?
        var key = RecoveryKeyDraft()
        /// Fixed while the panel is open, because a restore creates the identity.
        let restores: Bool
        var restored = false
        var reading = false
        var failed = false
        var retired = false
        var storedConsent = false
        var marked: Int?

        init(restores: Bool) { self.restores = restores }

        func clear() {
            key = RecoveryKeyDraft()
            document = nil
            created = NewArchiveKey()
            file = nil
            marked = nil
        }

        func retire() {
            retired = true
            clear()
        }
    }

    struct ArchivePanel: View {
        let model: SavedInbox
        let showRequests: (() -> Void)?
        @Environment(\.hapticFeedbackEnabled) private var haptics
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @Bindable var session: ArchiveSession

        /// Nobody can open the archive without this key, and Pact cannot show it again.
        private var keyOnScreen: Bool { session.created.visible != nil }

        var body: some View {
            NavigationStack {
                screen
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(requestsText("Close")) {
                                if keyOnScreen { session.storedConsent = true } else { close() }
                            }
                            .disabled(model.busy)
                        }
                    }
            }
            .privacyCover()
            .interactiveDismissDisabled(model.busy || session.created.exists)
            .keepsScreenOn(keyOnScreen)
            .modifier(TransferExport(document: $session.document, finished: finishSave))
            .onChange(of: phase) { _, next in
                if next == .background, !session.created.exists, session.file == nil { close() }
            }
            .confirmationDialog(
                Text(requestsText("Did you store the recovery key?")),
                isPresented: $session.storedConsent
            ) {
                Button(requestsText("I stored the key")) { close() }
            } message: {
                Text(
                    requestsText(
                        "Nobody can open the archive without this key, and Pact cannot show it again."
                    )
                )
            }
            .alert(
                Text(requestsText("Could not open or save the archive. Check the file and key.")),
                isPresented: $session.failed
            ) {}
        }

        @ViewBuilder private var screen: some View {
            if session.restored {
                RecoveredData(model: model, showRequests: showRequests, close: close)
            } else {
                List {
                    if model.snapshot != nil {
                        if session.reading || model.busy {
                            ProgressView()
                        } else if session.restores {
                            restore
                        } else {
                            export
                        }
                    }
                }
                .readingPane()
                .scrollsToRefusedDeviceName(model.deviceName)
                .navigationTitle(
                    Text(
                        session.restores
                            ? requestsText("Restore archive")
                            : keyOnScreen
                                ? requestsText("Recovery key")
                                : requestsText("Create encrypted archive")
                    )
                )
                .fileImporter(
                    isPresented: $session.importing,
                    allowedContentTypes: [TransferType.archive.content]
                ) { result in
                    guard let url = try? result.get() else { return }
                    read(url)
                }
            }
        }

        @ViewBuilder private var export: some View {
            if let key = session.created.visible {
                RecoveryKeyRows(
                    key: key,
                    stored: { session.storedConsent = true },
                    marked: $session.marked
                )
            }
            Section {
                if !keyOnScreen {
                    Button(requestsText("Create encrypted archive")) {
                        session.exportConsent = true
                    }
                    .confirmationDialog(
                        Text(requestsText("Export contacts, history and settings?")),
                        isPresented: $session.exportConsent
                    ) {
                        Button(requestsText("Create encrypted archive")) {
                            Task { await perform(.export(haptics: haptics)) }
                        }
                    } message: {
                        Text(
                            requestsText(
                                "Anyone with the file and key can read this history, even after you delete it here."
                            )
                        )
                    }
                }
            } footer: {
                Text(
                    requestsText(
                        "An archive cannot restore signing keys or permissions. Restore only on a new installation before you pair."
                    )
                )
            }
        }
    }

    extension ArchivePanel {
        @ViewBuilder private var restore: some View {
            Section {
                Text(
                    requestsText(
                        "Restore creates a new identity. Pair again with every contact before you exchange requests."
                    )
                )
                Button(requestsText("Open encrypted archive")) { session.importing = true }
                if session.file != nil {
                    DeviceNameField(draft: model.deviceName)
                }
            }
            if let file = session.file {
                RecoveryKeyEntry(draft: $session.key)
                Section {
                    Button(requestsText("Restore data and create new identity")) {
                        guard session.key.canSubmit, model.acceptsDeviceName() else { return }
                        let submitted = session.key.key
                        Task { await perform(.restore(file: file, key: submitted)) }
                    }
                    .disabled(!session.key.canSubmit)
                }
            }
        }

        private func read(_ url: URL) {
            forget()
            session.reading = true
            let generation = model.transferGeneration
            Task {
                defer { session.reading = false }
                do {
                    let data = try await Task.detached {
                        let bytes = try TransferType.archive.read(url)
                        try TrialTransfer.checkArchive(bytes)
                        return bytes
                    }.value
                    guard !session.retired, generation == model.transferGeneration else { return }
                    session.file = data
                } catch {
                    session.failed = true
                }
            }
        }

        private func perform(_ action: PortableAction) async {
            guard !session.retired, !Task.isCancelled else { return }
            let result = await model.portable(action)
            guard !session.retired, let snapshot = model.snapshot else { return }
            if session.restores, snapshot.hasIdentity {
                forget()
                session.restored = true
                session.failed = result == nil
            } else if case .archive(let bytes, let recoveryKey) = result {
                session.created.create(recoveryKey)
                session.document = TransferFile(bytes, type: .archive)
                model.archiveKeyPending = true
            } else {
                session.failed = true
            }
        }

        /// Without a saved file the key is useless. The next attempt makes a new archive.
        private func finishSave(_ success: Bool) {
            guard !session.retired else { return }
            session.created.finishSave(success)
            if !session.created.exists { forget() }
        }

        private func forget() {
            model.archiveKeyPending = false
            session.clear()
        }

        private func close() {
            session.retire()
            model.archiveKeyPending = false
            dismiss()
        }
    }
#endif
