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

        var body: some View {
            NavigationStack {
                contents
                    .navigationTitle(Text(requestsText("Encrypted archive")))
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(requestsText("Close")) { close() }.disabled(model.busy)
                        }
                    }
            }
            .privacyCover()
            .interactiveDismissDisabled(model.busy)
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
                if next == .background { close() }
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
                        "Pact could not verify this file for the phone that created the archive."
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
                                        "This archive has no device card. Ask each contact to block your old phone and pair again in person."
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
                Text(verbatim: plan.sourceID).font(.caption.monospaced())
                Text(
                    requestsText(
                        "Select the .pact revocation file you saved separately for the old phone. If you lost it, ask each contact to block that phone."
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
                            "The file matches the old phone. Send it only to those contacts. A recipient can identify and block that phone. Offline contacts must receive and apply the file. Sharing does not confirm a block."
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
            Text(verbatim: plan.replacementID).font(.caption.monospaced())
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
                        Text(verbatim: id).font(.caption.monospaced())
                    }
                }
                Text(
                    requestsText(
                        "Meet each contact in person. Show your new device ID and compare both codes on both phones. The archive cannot verify a new pairing."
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
        }

        private var export: some View {
            Section {
                if let output {
                    Text(
                        requestsText(
                            "Write down this key and store it separately from the file. Pact cannot show it again."
                        )
                    )
                    Text(verbatim: ArchiveKeyEntry.grouped(key))
                        .font(.body.monospaced())
                        .privacySensitive()
                        .fixedSize(horizontal: false, vertical: true)
                    Button(requestsText("Save encrypted archive")) { document = output }
                    Button(requestsText("Hide key")) { forget() }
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
                    Text(
                        requestsText(
                            "Enter 64 characters without spaces. Use 0–9 and lowercase a–f."
                        )
                    )
                    SecureField(text: $key) { Text(requestsText("Recovery key")) }
                        .textInputAutocapitalization(.never)
                        .sensitiveTextEntry()
                        .keyboardType(.asciiCapable)
                        .privacySensitive()
                    Text(requestsText("\(key.count) of 64 characters"))
                        .monospacedDigit()
                        .accessibilityIdentifier("archive.key.count")
                    if !ArchiveKeyEntry.hasValidCharacters(key) {
                        Text(
                            requestsText(
                                "The key contains an invalid character. Check the case and remove spaces."
                            )
                        )
                        .accessibilityIdentifier("archive.key.error")
                    }
                    Button(requestsText("Restore data and create new identity")) {
                        guard ArchiveKeyEntry.canSubmit(key) else { return }
                        let submitted = key
                        key = ""
                        Task { await perform(.restore(file: file, key: submitted)) }
                    }
                    .disabled(!ArchiveKeyEntry.canSubmit(key))
                }
            }
        }

        private func read(_ url: URL, type: TransferType) {
            forget()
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
                forget()
                recovered = data
            case .archive(let bytes, let recoveryKey):
                output = TransferFile(bytes, type: .archive)
                key = recoveryKey
            default: failed = true
            }
        }

        private func forget() {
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

    private struct ArchivedRows: View {
        let data: ArchivedData
        let requestDeletion: () -> Void
        @Environment(\.archiveHaptics) private var preference

        var body: some View {
            if data.replacement != nil || !data.contacts.isEmpty || !data.history.isEmpty
                || data.haptics != nil
            {
                Section {
                    Text(
                        requestsText(
                            "These entries are unverified and read-only. They cannot authorize requests."
                        )
                    )
                    if let setting = data.haptics {
                        Text(
                            setting == .enabled
                                ? requestsText("Haptics were on.")
                                : requestsText("Haptics were off.")
                        )
                        if let preference, preference.wrappedValue != (setting == .enabled) {
                            Button(requestsText("Apply this setting until restart")) {
                                preference.wrappedValue = setting == .enabled
                            }
                        }
                    }
                    ForEach(data.contacts.indices, id: \.self) { index in
                        let contact = data.contacts[index]
                        VStack(alignment: .leading) {
                            Text(verbatim: contact.name)
                            Text(verbatim: contact.fingerprint).font(.caption.monospaced())
                            if contact.revoked { Text(requestsText("Device revoked")) }
                        }
                    }
                    ForEach(data.history.indices, id: \.self) { index in
                        archivedRecord(data.history[index])
                    }
                    Button(requestsText("Delete restored data"), role: .destructive) {
                        requestDeletion()
                    }
                } header: {
                    Text(requestsText("Restored data"))
                }
            }
        }

        private func archivedRecord(_ record: JournalRecord) -> some View {
            DisclosureGroup {
                Text(verbatim: record.fingerprint).font(.caption.monospaced())
                Text(record.incoming ? requestsText("Incoming") : requestsText("Outgoing"))
                if let intent = record.status.title(for: record.intent) {
                    Text(intent)
                }
                if let payment = record.payment { PaymentTermsRows(claim: payment) }
                if let extra = record.extra { ActionTermsRows(terms: extra) }
            } label: {
                VStack(alignment: .leading) {
                    Text(verbatim: record.device)
                    Text(record.status.text(for: record.intent))
                    Text(
                        record.created,
                        format: Date.FormatStyle(date: .abbreviated, time: .shortened)
                    )
                }
            }
        }
    }
#endif
