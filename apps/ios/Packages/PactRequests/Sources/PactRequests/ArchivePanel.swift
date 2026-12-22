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

    /// The state of one archive sheet. ``ArchiveSheet`` owns it, for the reason in ``PaymentEditor``.
    /// The recovery key is a secret. It stays in memory only: ``forget()`` removes it at the end of the
    /// step, and ``retire()`` removes it when the sheet closes, when the journal locks and when the app
    /// goes to the background. If a lock removes the presenting view itself, the editor goes with it.
    @Observable
    final class ArchiveEditor: Identifiable {
        private(set) var key = ""
        private(set) var output: TransferFile?
        private(set) var recovered: ArchivedData?
        private(set) var reading = false
        private(set) var retired = false
        var file: Data?
        var checkedFile: TransferFile?
        var document: TransferFile?
        var failed = false
        var wrongFile = false
        @ObservationIgnored private var started = false

        /// The key that the user types. A closed sheet cannot write it back.
        var typedKey: String {
            get { key }
            set { if !retired { key = newValue } }
        }

        /// True one time. The first read of the restored data ends the step, so a sheet that the
        /// system builds again must not repeat it.
        func start() -> Bool {
            defer { started = true }
            return !started
        }

        func forget() {
            checkedFile = nil
            key = ""
            document = nil
            output = nil
            file = nil
        }

        /// Ends the presentation. The result of an operation that still runs is not kept.
        func retire() {
            retired = true
            forget()
            recovered = nil
        }

        /// Takes the typed key at once, so a second tap cannot submit it again.
        func takeRestore() -> PortableAction? {
            guard let file, ArchiveKeyEntry.canSubmit(key) else { return nil }
            defer { key = "" }
            return .restore(file: file, key: key)
        }

        func perform(_ action: PortableAction, in model: SavedInbox) async {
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

        func read(_ url: URL, type: TransferType, in model: SavedInbox) {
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
    }

    /// Presents the archive sheet and ends the life of its secrets with the presentation.
    struct ArchiveSheet: ViewModifier {
        @Binding var editor: ArchiveEditor?
        let model: SavedInbox
        let showRequests: (() -> Void)?
        @Environment(\.scenePhase) private var phase

        /// The system sets nil when the user swipes the sheet down.
        var presented: Binding<ArchiveEditor?> {
            Binding(get: { editor }, set: { if $0 == nil { end() } })
        }

        func body(content: Content) -> some View {
            content
                .sheet(item: presented) { shown in
                    if model.snapshot != nil {
                        ArchivePanel(editor: shown, model: model, showRequests: showRequests) {
                            close(shown)
                        }
                    }
                }
                .onChange(of: model.snapshot == nil) { _, locked in
                    if locked { end() }
                }
                .onChange(of: phase) { _, next in
                    if next == .background { end() }
                }
        }

        func close(_ shown: ArchiveEditor) {
            shown.retire()
            if editor === shown { editor = nil }
        }

        /// The sheet can have no content at this time, because the system builds it again.
        private func end() {
            editor?.retire()
            editor = nil
        }
    }

    struct ArchivePanel: View {
        @Bindable var editor: ArchiveEditor
        let model: SavedInbox
        let showRequests: (() -> Void)?
        /// Ends the presentation, for the reason in ``PaymentForm/close``.
        let close: () -> Void
        @Environment(\.hapticFeedbackEnabled) private var haptics
        @Environment(\.scenePhase) private var phase
        @State private var importing = false
        @State private var importType = TransferType.archive
        @State private var exportConsent = false
        @State private var clearConsent = false

        var body: some View {
            NavigationStack {
                contents
                    .scrollsToRefusedDeviceName(model.deviceName)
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
            .onAppear {
                guard editor.start(), model.snapshot?.hasIdentity == true else { return }
                Task { await editor.perform(.recovered, in: model) }
            }
            .modifier(TransferExport(document: $editor.document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [importType.content]
            ) { result in
                guard let url = try? result.get() else { return }
                editor.read(url, type: importType, in: model)
            }
            .onChange(of: phase, initial: true) { _, next in
                if next == .background { close() }
            }
            .confirmationDialog(
                Text(requestsText("Delete the restored copy here?")),
                isPresented: $clearConsent
            ) {
                Button(requestsText("Delete restored data"), role: .destructive) {
                    Task { await editor.perform(.clear, in: model) }
                }
            }
            .alert(
                Text(requestsText("Could not open or save the archive. Check the file and key.")),
                isPresented: $editor.failed
            ) {}
            .alert(
                Text(
                    requestsText(
                        "Pact could not verify this file for the phone that created the archive."
                    )
                ),
                isPresented: $editor.wrongFile
            ) {}
        }

        private var contents: some View {
            List {
                if let snapshot = model.snapshot {
                    if editor.reading || model.busy {
                        ProgressView()
                    } else if snapshot.hasIdentity {
                        export
                        if let recovered = editor.recovered {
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
                    editor.checkedFile = nil
                    importType = .capsule
                    importing = true
                }
                if let checkedFile = editor.checkedFile {
                    Text(
                        requestsText(
                            "The file matches the old phone. Send it only to those contacts. A recipient can identify and block that phone. Offline contacts must receive and apply the file. Sharing does not confirm a block."
                        )
                    )
                    Button(requestsText("Share the verified file")) {
                        guard !editor.retired, phase == .active, model.snapshot != nil else {
                            return
                        }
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
                if let output = editor.output {
                    Text(
                        requestsText(
                            "Write down this key and store it separately from the file. Pact cannot show it again."
                        )
                    )
                    Text(verbatim: ArchiveKeyEntry.grouped(editor.key))
                        .font(.body.monospaced())
                        .privacySensitive()
                        .fixedSize(horizontal: false, vertical: true)
                    Button(requestsText("Save encrypted archive")) { editor.document = output }
                    Button(requestsText("Hide key")) { editor.forget() }
                } else {
                    Button(requestsText("Create encrypted archive")) { exportConsent = true }
                        .confirmationDialog(
                            Text(requestsText("Export contacts, history and settings?")),
                            isPresented: $exportConsent
                        ) {
                            Button(requestsText("Create encrypted archive")) {
                                Task { await editor.perform(.export(haptics: haptics), in: model) }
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
                if editor.file != nil {
                    DeviceNameField(draft: model.deviceName)
                    recoveryKeyInput
                    Button(requestsText("Restore data and create new identity")) {
                        guard model.acceptsDeviceName(), let restore = editor.takeRestore()
                        else {
                            return
                        }
                        Task { await editor.perform(restore, in: model) }
                    }
                    .disabled(!ArchiveKeyEntry.canSubmit(editor.key))
                }
            }
        }
    }

    private extension ArchivePanel {
        @ViewBuilder var recoveryKeyInput: some View {
            Text(requestsText("Enter 64 characters without spaces. Use 0–9 and lowercase a–f."))
            SecureField(text: $editor.typedKey) { Text(requestsText("Recovery key")) }
                .textInputAutocapitalization(.never)
                .sensitiveTextEntry()
                .keyboardType(.asciiCapable)
                .privacySensitive()
            Text(requestsText("\(editor.key.count) of 64 characters"))
                .monospacedDigit()
                .accessibilityIdentifier("archive.key.count")
            if !ArchiveKeyEntry.hasValidCharacters(editor.key) {
                Text(
                    requestsText(
                        "The key contains an invalid character. Check the case and remove spaces."
                    )
                )
                .accessibilityIdentifier("archive.key.error")
            }
        }
    }
#endif
