// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// Why a check did not give a device, or why the block of the device was not saved.
enum RevocationProblem: Equatable {
    case unreadableFile, notCode
    case notVerified(LocalizedStringResource), notSaved(LocalizedStringResource)

    /// A full code from the contact can help.
    var asksForCode: Bool {
        switch self {
        case .notCode, .notVerified: true
        case .unreadableFile, .notSaved: false
        }
    }
}

/// Checks the revocation of a lost phone of a contact. A paste and a file open the same
/// confirmation. A scan only makes a file, thus it cannot block a device.
struct RevocationCheck: View {
    let model: SavedInbox
    let close: () -> Void
    /// The result of the last check on this screen. The model can hold an error of a different one.
    @State var problem: RevocationProblem?
    @State private var attempt = 0
    @State private var preview: RevocationPreview?
    /// The device that this screen blocked. The result replaces the ways to give a code.
    @State var blocked: RevocationPreview?
    @Environment(\.dynamicTypeSize) private var typeSize
    #if DEBUG
        @Environment(\.nearbyScanner) private var scanner
        @State private var importing = false
        @State private var reading: Task<Void, Never>?
    #endif

    var body: some View {
        List {
            if model.snapshot != nil {
                if let blocked {
                    RevocationResult(preview: blocked, close: close)
                } else {
                    entry
                }
            }
        }
        .tint(Color(uiColor: .label))
        .navigationTitle(Text(requestsText("Check a revocation code")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { LockJournal(model: model) }
        .disabled(!model.canSwitch)
        .modifier(
            RevocationConfirmation(
                model: model,
                preview: $preview,
                onFinish: { device in
                    blocked = device
                    guard device != nil else {
                        attempt += 1
                        problem = model.failure.map { .notSaved($0) }
                        return
                    }
                    Task {
                        try? await Task.sleep(for: NewContact.announcementDelay)
                        AccessibilityNotification.Announcement(
                            String(localized: requestsText("Pact blocked the device on this phone"))
                        )
                        .post()
                    }
                }
            )
        )
        #if DEBUG
            .modifier(LeavesForFile(arrival: model.arrival, stays: preview != nil, close: close))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.capsule.content]
            ) { result in
                guard let url = try? result.get() else { return }
                read(url)
            }
            .onDisappear { reading?.cancel() }
        #endif
    }

    @ViewBuilder private var entry: some View {
        Section {
            RevocationNote(
                symbol: "iphone.slash",
                title: requestsText("For a lost phone of a contact"),
                text: requestsText(
                    "Use the revocation code that your contact saved for the lost phone. Pact checks the signature and shows you the device."
                )
            )
            .listRowBackground(Color.clear)
        }
        code
        #if DEBUG
            if let scanner { emergencyCopy(scanner) }
        #endif
    }

    private var code: some View {
        Section {
            VStack(alignment: .leading, spacing: 12) {
                let layout =
                    typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading)) : AnyLayout(HStackLayout())
                layout {
                    SymbolRow(symbol: "doc.on.clipboard") {
                        Text(requestsText("Paste the code"))
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    PasteButton(payloadType: String.self) { values in
                        let text = values.first
                        Task { @MainActor in
                            await check(text.flatMap(RevocationText.decode))
                        }
                    }
                    .systemAccent()
                    .accessibilityIdentifier("revocation.paste")
                }
                if let problem { errorText(problem).id(attempt) }
            }
            #if DEBUG
                Button {
                    importing = true
                } label: {
                    SymbolRow(symbol: "doc") { Text(requestsText("Open a .pact file")) }
                }
                .accessibilityIdentifier("revocation.file")
            #endif
        } footer: {
            footer(requestsText("Pact changes nothing until you confirm."))
        }
    }

    private func errorText(_ problem: RevocationProblem) -> some View {
        SymbolRow(symbol: "exclamationmark.circle.fill") {
            VStack(alignment: .leading) {
                switch problem {
                case .unreadableFile:
                    DirectoryFailure(text: requestsText("Could not open the Pact file."))
                case .notCode:
                    DirectoryFailure(text: requestsText("This is not a Pact revocation code."))
                case .notVerified(let reason), .notSaved(let reason):
                    DirectoryFailure(text: reason)
                }
                if problem.asksForCode {
                    Text(requestsText("Ask your contact for the full code."))
                }
            }
            .font(.subheadline.weight(.semibold))
        }
    }

    private func footer(_ text: LocalizedStringResource) -> some View {
        Text(text).foregroundStyle(Color(uiColor: .label))
    }

    private func check(_ event: Data?) async {
        attempt += 1
        (preview, problem) = await Self.result(of: event, in: model)
    }

    static func result(
        of event: Data?,
        in model: SavedInbox
    ) async -> (RevocationPreview?, RevocationProblem?) {
        guard let event else { return (nil, .notCode) }
        let preview = await model.previewRevocation(event)
        return (preview, preview == nil ? model.failure.map { .notVerified($0) } : nil)
    }

    #if DEBUG
        /// The signed event of a file, or nil for a file with a request, an answer or other data.
        static func event(in file: Data) -> Data? {
            guard let transfer = try? TrialTransfer(file: file) else { return nil }
            return transfer.revocation ? transfer.packet : nil
        }

        private func read(_ url: URL) {
            let start = model.transferGeneration
            reading = Task {
                let file = await Task.detached { try? TransferType.capsule.read(url) }.value
                guard !Task.isCancelled, start == model.transferGeneration else { return }
                if let file {
                    await check(Self.event(in: file))
                } else {
                    attempt += 1
                    problem = .unreadableFile
                }
            }
        }

        private func emergencyCopy(_ scanner: PairingScanner) -> some View {
            Section {
                EmergencyRecovery(scanner: scanner)
            } header: {
                Text(requestsText("Printed emergency copy"))
                    .foregroundStyle(Color(uiColor: .label))
            } footer: {
                footer(requestsText("Scan all codes, save the .pact file, then open it here."))
            }
        }
    #endif
}
