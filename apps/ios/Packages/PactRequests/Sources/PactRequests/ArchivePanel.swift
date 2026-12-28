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

        static func grouped(_ key: String) -> String {
            var display = ""
            for (index, character) in key.enumerated() {
                if index > 0 && index.isMultiple(of: 8) { display.append(" ") }
                display.append(character)
            }
            return display
        }
    }

    struct ArchivePanel: View {
        let model: SavedInbox
        let showRequests: (() -> Void)?
        @Environment(\.hapticFeedbackEnabled) private var haptics
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @State private var importing = false
        @State private var importType = TransferType.archive
        @State private var checkedFile: TransferFile?
        @State private var wrongFile = false
        @State private var exportConsent = false
        @State private var clearConsent = false
        @State private var document: TransferFile?
        @State private var output: TransferFile?
        @State private var file: Data?
        @State private var key = ""
        @State private var recovered: ArchivedData?
        @State private var reading = false
        @State private var failed = false
        @State private var retired = false
        @State private var storedConsent = false

        /// Nobody can open the archive without this key, and Pact cannot show it again.
        private var keyOnScreen: Bool { output != nil }

        var body: some View {
            NavigationStack {
                contents
                    .scrollsToRefusedDeviceName(model.deviceName)
                    .navigationTitle(Text(requestsText("Encrypted archive")))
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
            .interactiveDismissDisabled(model.busy || keyOnScreen)
            .keepsScreenOn(keyOnScreen)
            .task {
                if model.snapshot?.hasIdentity == true { await perform(.recovered) }
            }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [importType.content]
            ) { result in
                guard let url = try? result.get() else { return }
                read(url, type: importType)
            }
            .onChange(of: phase) { _, next in
                if next == .background, !keyOnScreen, file == nil { close() }
            }
            .confirmationDialog(
                Text(requestsText("Did you store the recovery key?")),
                isPresented: $storedConsent
            ) {
                Button(requestsText("I stored the key")) { close() }
            } message: {
                Text(
                    requestsText(
                        "Nobody can open the archive without this key, and Pact cannot show it again. Did you also save the archive file? If not, close this message and tap “Save encrypted archive”. Pact discards a file that you did not save."
                    )
                )
            }
            .confirmationDialog(
                Text(requestsText("Delete the restored copy here?")),
                isPresented: $clearConsent
            ) {
                Button(requestsText("Delete restored data"), role: .destructive) {
                    Task { await perform(.clear) }
                }
            }
            .alert(
                Text(requestsText("Could not open or save the archive. Check the file and key.")),
                isPresented: $failed
            ) {}
            .alert(
                Text(
                    requestsText(
                        "Pact could not verify this file for the phone that created the archive. Choose the .pact revocation file of that phone. If you do not have it, ask each contact to block that phone."
                    )
                ),
                isPresented: $wrongFile
            ) {}
        }

        private var contents: some View {
            List {
                if let snapshot = model.snapshot {
                    if reading || model.busy {
                        ProgressView()
                    } else if snapshot.hasIdentity {
                        export
                        if let recovered {
                            if let plan = recovered.replacement {
                                replacement(plan, records: recovered)
                            } else if !recovered.contacts.isEmpty || !recovered.history.isEmpty
                                || recovered.haptics != nil
                            {
                                Text(
                                    requestsText(
                                        "Pair again in person with each contact. If these records come from a phone that you lost, also ask each contact to block that phone."
                                    )
                                )
                                pairAgain
                            }
                            ArchivedRows(data: recovered) { clearConsent = true }
                        }
                    } else {
                        restore
                    }
                }
            }
        }

        private func replacement(_ plan: ReplacementPlan, records: ArchivedData) -> some View {
            Section {
                Text(requestsText("Phone that created this archive"))
                Text(verbatim: plan.sourceName)
                Text(verbatim: plan.sourceID.inValueOrder()).font(.caption.monospaced())
                Text(
                    requestsText(
                        "Select the .pact revocation file you saved separately for the old phone. If you printed an emergency copy instead, close this screen, tap “Scan emergency copy” under “Manage devices and recovery”, save the Pact file and select it here. If you have neither, ask each contact to block that phone."
                    )
                )
                Button(requestsText("Check the old revocation file")) {
                    checkedFile = nil
                    importType = .capsule
                    importing = true
                }
                if let checkedFile {
                    Text(
                        requestsText(
                            "The file matches the old phone. Send it only to the contacts of the old phone. A recipient can identify and block that phone. Offline contacts must receive and apply the file. Sharing does not confirm a block."
                        )
                    )
                    Button(requestsText("Share the verified file")) {
                        guard !retired, phase == .active, model.snapshot != nil else { return }
                        checkedFile.share()
                    }
                }
                remainingContacts(plan, records: records)
            } header: {
                Text(requestsText("Replace a lost phone"))
            }
            .privacySensitive()
        }

        @ViewBuilder private func remainingContacts(
            _ plan: ReplacementPlan,
            records: ArchivedData
        ) -> some View {
            Text(requestsText("New device ID"))
            Text(verbatim: plan.replacementID.inValueOrder()).font(.caption.monospaced())
            if plan.remainingIDs.isEmpty {
                Text(
                    requestsText(
                        "No more contacts from this archive need pairing. This does not confirm a block of the old phone."
                    )
                )
            } else {
                Text(requestsText("Contacts to pair again")).font(.headline)
                ForEach(plan.remainingIDs, id: \.self) { id in
                    if let contact = records.contacts.first(where: {
                        $0.fingerprint == id && !$0.revoked
                    }) {
                        Text(verbatim: contact.name)
                        Text(verbatim: id.inValueOrder()).font(.caption.monospaced())
                    }
                }
                Text(
                    requestsText(
                        "Meet each contact in person. Show your new device ID and pair the two phones again. The archive cannot verify a new pairing."
                    )
                )
                pairAgain
            }
        }

        private var pairAgain: some View {
            Button(requestsText("Pair with a contact")) {
                guard model.canSwitch, model.snapshot != nil else { return }
                let generation = model.transferGeneration
                close()
                showRequests?()
                Task {
                    guard generation == model.transferGeneration else { return }
                    await model.update(.pair)
                }
            }
            .disabled(keyOnScreen)
        }

        private var export: some View {
            Section {
                if let output {
                    Text(
                        requestsText(
                            "First tap “Save encrypted archive”. Then write down this key and store it separately from the file. Pact cannot show it again. If Pact locks before you store the key, create a new archive."
                        )
                    )
                    Text(verbatim: ArchiveKeyEntry.grouped(key).inValueOrder())
                        .font(.body.monospaced())
                        .privacySensitive()
                        .fixedSize(horizontal: false, vertical: true)
                    Button(requestsText("Save encrypted archive")) { document = output }
                    Button(requestsText("I stored the key")) { storedConsent = true }
                } else {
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
                Button(requestsText("Open encrypted archive")) {
                    importType = .archive
                    importing = true
                }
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

        private func read(_ url: URL, type: TransferType) {
            if type == .archive { forget() } else { checkedFile = nil }
            reading = true
            let generation = model.transferGeneration
            Task {
                defer { reading = false }
                do {
                    let data = try await Task.detached {
                        let bytes = try type.read(url)
                        if type == .archive { try TrialTransfer.checkArchive(bytes) }
                        return bytes
                    }.value
                    guard !retired, generation == model.transferGeneration else { return }
                    if type == .archive {
                        file = data
                    } else if case .checkedLostDevice(true) = await model.portable(
                        .checkLostDevice(data)
                    ) {
                        guard !retired, generation == model.transferGeneration else { return }
                        checkedFile = TransferFile(data, type: .capsule)
                    } else {
                        wrongFile = true
                    }
                } catch {
                    if type == .archive { failed = true } else { wrongFile = true }
                }
            }
        }

        private func perform(_ action: PortableAction) async {
            guard !retired, !Task.isCancelled else { return }
            let result = await model.portable(action)
            guard !retired, model.snapshot != nil else { return }
            switch result {
            case .recovered(let data):
                if !keyOnScreen { forget() }
                recovered = data
            case .archive(let bytes, let recoveryKey):
                output = TransferFile(bytes, type: .archive)
                key = recoveryKey
                model.archiveKeyPending = true
            default: failed = true
            }
        }

        private func forget() {
            model.archiveKeyPending = false
            checkedFile = nil
            key = ""
            document = nil
            output = nil
            file = nil
        }

        private func close() {
            retired = true
            forget()
            recovered = nil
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
