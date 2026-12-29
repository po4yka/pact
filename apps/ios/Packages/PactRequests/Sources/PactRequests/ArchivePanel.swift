// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    public import SwiftUI

    extension EnvironmentValues {
        /// The user can choose to apply the archive's preference to this session.
        @Entry public var archiveHaptics: Binding<Bool>?
    }

    enum ArchiveKeyEntry {
        /// A key copied in groups can contain spaces and line breaks.
        static func compact(_ input: String) -> String { input.filter { !$0.isWhitespace } }

        static func hasValidCharacters(_ input: String) -> Bool {
            input.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
        }

        static func canSubmit(_ input: String) -> Bool {
            input.utf8.count == 64 && hasValidCharacters(input)
        }
    }

    struct ArchivePanel: View {
        let model: SavedInbox
        let showRequests: (() -> Void)?
        @Environment(\.hapticFeedbackEnabled) private var haptics
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @State private var importing = false
        @State private var exportConsent = false
        @State private var document: TransferFile?
        @State private var created = NewArchiveKey()
        @State private var file: Data?
        @State private var key = ""
        /// Fixed while the panel is open, because a restore creates the identity.
        @State private var restores: Bool
        @State private var restored = false
        @State private var reading = false
        @State private var failed = false
        @State private var retired = false
        @State private var storedConsent = false

        init(model: SavedInbox, showRequests: (() -> Void)?) {
            self.model = model
            self.showRequests = showRequests
            _restores = State(initialValue: model.snapshot?.hasIdentity == false)
        }

        /// Nobody can open the archive without this key, and Pact cannot show it again.
        private var keyOnScreen: Bool { created.visible != nil }

        var body: some View {
            NavigationStack {
                screen
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(requestsText("Close")) {
                                if keyOnScreen { storedConsent = true } else { close() }
                            }
                            .disabled(model.busy)
                        }
                    }
            }
            .privacyCover()
            .interactiveDismissDisabled(model.busy || created.exists)
            .keepsScreenOn(keyOnScreen)
            .modifier(TransferExport(document: $document, finished: finishSave))
            .onChange(of: phase) { _, next in
                if next == .background, !created.exists, file == nil { close() }
            }
            .confirmationDialog(
                Text(requestsText("Did you store the recovery key?")),
                isPresented: $storedConsent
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
                isPresented: $failed
            ) {}
        }

        @ViewBuilder private var screen: some View {
            if restored {
                RecoveredData(model: model, showRequests: showRequests, close: close)
            } else {
                List {
                    if model.snapshot != nil {
                        if reading || model.busy {
                            ProgressView()
                        } else if restores {
                            restore
                        } else {
                            export
                        }
                    }
                }
                .scrollsToRefusedDeviceName(model.deviceName)
                .navigationTitle(
                    Text(
                        restores
                            ? requestsText("Restore archive")
                            : keyOnScreen
                                ? requestsText("Recovery key")
                                : requestsText("Create encrypted archive")
                    )
                )
                .fileImporter(
                    isPresented: $importing,
                    allowedContentTypes: [TransferType.archive.content]
                ) { result in
                    guard let url = try? result.get() else { return }
                    read(url)
                }
            }
        }

        @ViewBuilder private var export: some View {
            if let key = created.visible {
                RecoveryKeyRows(key: key) { storedConsent = true }
            }
            Section {
                if !keyOnScreen {
                    Button(requestsText("Create encrypted archive")) { exportConsent = true }
                        .confirmationDialog(
                            Text(requestsText("Export contacts, history and settings?")),
                            isPresented: $exportConsent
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
        private var restore: some View {
            Section {
                Text(
                    requestsText(
                        "Restore creates a new identity. Pair again with every contact before you exchange requests."
                    )
                )
                Button(requestsText("Open encrypted archive")) { importing = true }
                if let file {
                    DeviceNameField(draft: model.deviceName)
                    recoveryKeyInput
                    Button(requestsText("Restore data and create new identity")) {
                        guard ArchiveKeyEntry.canSubmit(ArchiveKeyEntry.compact(key)),
                            model.acceptsDeviceName()
                        else { return }
                        let submitted = ArchiveKeyEntry.compact(key)
                        Task { await perform(.restore(file: file, key: submitted)) }
                    }
                    .disabled(!ArchiveKeyEntry.canSubmit(ArchiveKeyEntry.compact(key)))
                }
            }
        }

        private func read(_ url: URL) {
            forget()
            reading = true
            let generation = model.transferGeneration
            Task {
                defer { reading = false }
                do {
                    let data = try await Task.detached {
                        let bytes = try TransferType.archive.read(url)
                        try TrialTransfer.checkArchive(bytes)
                        return bytes
                    }.value
                    guard !retired, generation == model.transferGeneration else { return }
                    file = data
                } catch {
                    failed = true
                }
            }
        }

        private func perform(_ action: PortableAction) async {
            guard !retired, !Task.isCancelled else { return }
            let result = await model.portable(action)
            guard !retired, let snapshot = model.snapshot else { return }
            if restores, snapshot.hasIdentity {
                forget()
                restored = true
                failed = result == nil
            } else if case .archive(let bytes, let recoveryKey) = result {
                created.create(recoveryKey)
                document = TransferFile(bytes, type: .archive)
                model.archiveKeyPending = true
            } else {
                failed = true
            }
        }

        /// Without a saved file the key is useless. The next attempt makes a new archive.
        private func finishSave(_ success: Bool) {
            guard !retired else { return }
            created.finishSave(success)
            if !created.exists { forget() }
        }

        private func forget() {
            model.archiveKeyPending = false
            key = ""
            document = nil
            created = NewArchiveKey()
            file = nil
        }

        private func close() {
            retired = true
            forget()
            dismiss()
        }
    }

    private extension ArchivePanel {
        @ViewBuilder var recoveryKeyInput: some View {
            let entry = ArchiveKeyEntry.compact(key)
            Text(
                requestsText(
                    "Enter the 64 characters. Use 0–9 and lowercase a–f. You can include spaces."
                )
            )
            SecureField(text: $key) { Text(requestsText("Recovery key")) }
                .textInputAutocapitalization(.never)
                .sensitiveTextEntry()
                .keyboardType(.asciiCapable)
                .privacySensitive()
            Text(requestsText("\(entry.count) of 64 characters"))
                .monospacedDigit()
                .accessibilityIdentifier("archive.key.count")
            if !ArchiveKeyEntry.hasValidCharacters(entry) {
                Text(
                    requestsText(
                        "The key contains an invalid character. Use only 0–9 and lowercase a–f."
                    )
                )
                .accessibilityIdentifier("archive.key.error")
            }
        }
    }
#endif
