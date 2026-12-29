// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

/// Makes the signed revocation of this phone and gives the ways to save it and to send it.
struct RevocationCodeScreen: View {
    let model: SavedInbox
    let enlarge: (String) -> Void
    let close: () -> Void
    /// The fingerprint of this phone from the signed code. The core reads it after the screen opens.
    @State var fingerprint: String?
    @State private var problem: LocalizedStringResource?
    @State private var confirmCreate = false
    #if DEBUG
        @Environment(\.nearbyScanner) private var scanner
        @Environment(\.locale) private var locale
        @State private var document: TransferFile?
        @State private var nearby = false
        @State private var printing = false
    #endif

    var body: some View {
        List {
            if model.snapshot != nil {
                Section {
                    RevocationNote(
                        symbol: "exclamationmark.triangle",
                        title: requestsText("Anyone with this code can revoke this device"),
                        text: requestsText(
                            "Keep the code away from this phone, and separately from the archive and its key. If you lose the phone, give the code to your contacts."
                        )
                    )
                    .listRowBackground(Color.clear)
                }
                if let code = model.ownRevocation { ways(code) } else { creation }
                Section { PhoneLossGuide(trial: true) }
            }
        }
        .tint(Color(uiColor: .label))
        .navigationTitle(Text(requestsText("Revocation code")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { LockJournal(model: model) }
        .disabled(!model.canSwitch)
        #if DEBUG
            .modifier(
                LeavesForFile(
                    arrival: model.arrival,
                    stays: nearby || printing || document != nil,
                    close: close
                )
            )
        #endif
    }

    private var creation: some View {
        Section {
            Button {
                confirmCreate = true
            } label: {
                RevocationWay(
                    title: requestsText("Create a revocation for this device"),
                    symbol: "signature"
                )
            }
            .accessibilityIdentifier("code.create")
            .confirmationDialog(
                Text(requestsText("Create a signed revocation for this device?")),
                isPresented: $confirmCreate
            ) {
                Button(requestsText("Create revocation")) { Task { await create() } }
            } message: {
                Text(
                    requestsText(
                        "Anyone with this code can revoke this device. Keep it in a safe place on another device."
                    )
                )
            }
            if let problem { DirectoryFailure(text: problem) }
        }
    }

    private func create() async {
        problem = nil
        if await !model.update(.createRevocation) { problem = model.failure }
    }

    @ViewBuilder private func ways(_ code: Data) -> some View {
        #if DEBUG
            let file = try? TrialTransfer.file(code, revocation: true)
        #endif
        Section {
            #if DEBUG
                EmergencyExport(model: model, event: code, active: $printing)
                if let file {
                    Button {
                        document = TransferFile(file, type: .capsule)
                    } label: {
                        RevocationWay(
                            title: requestsText("Save a .pact file"),
                            symbol: "doc",
                            note: requestsText("Store it away from this phone.")
                        )
                    }
                    .modifier(TransferExport(document: $document))
                    .accessibilityIdentifier("code.save")
                }
            #endif
            Button {
                SharePresenter.present(RevocationText.encode(code))
            } label: {
                RevocationWay(
                    title: requestsText("Share code for safekeeping"),
                    symbol: "square.and.arrow.up",
                    note: requestsText("Send the full code as text to a safe place.")
                )
            }
            .accessibilityIdentifier("code.share")
        } header: {
            header(requestsText("Save the code"))
        }
        #if DEBUG
            if let file { sending(file) }
            phone(code)
        #endif
    }

    private func header(_ title: LocalizedStringResource) -> some View {
        Text(title).foregroundStyle(Color(uiColor: .label))
    }

    #if DEBUG
        /// The sheet belongs to one row. A sheet on the group opens once for each row, then closes.
        private func sending(_ file: Data) -> some View {
            Section {
                Button {
                    TransferFile(file, type: .capsule).share()
                } label: {
                    RevocationWay(
                        title: requestsText("Share a .pact file"),
                        symbol: "square.and.arrow.up"
                    )
                }
                .accessibilityIdentifier("code.send")
                if let scanner {
                    Button {
                        nearby = true
                    } label: {
                        RevocationWay(
                            title: requestsText("Send via Bluetooth"),
                            symbol: "dot.radiowaves.left.and.right"
                        )
                    }
                    .sheet(isPresented: $nearby) {
                        NearbyTransfer(scanner: scanner, send: { file }).systemAccent()
                    }
                    .accessibilityIdentifier("code.nearby")
                }
            } header: {
                header(requestsText("Send the file"))
            }
        }

        /// The user compares this fingerprint with the result of a scan of the paper.
        private func phone(_ code: Data) -> some View {
            Section {
                if let fingerprint {
                    FingerprintBlock(
                        fingerprint: fingerprint,
                        large: false,
                        copyOwner: String(localized: requestsText("This phone")),
                        enlarge: { enlarge(fingerprint) }
                    )
                    .cardBox()
                } else if let problem {
                    DirectoryFailure(text: problem)
                } else {
                    ProgressView().task { await readFingerprint(of: code) }
                }
            } header: {
                header(requestsText("This phone"))
            } footer: {
                Text(scanSteps).foregroundStyle(Color(uiColor: .label))
            }
        }

        private var scanSteps: LocalizedStringResource {
            func name(_ screen: LocalizedStringResource) -> String {
                var screen = screen
                screen.locale = locale
                return String(localized: screen)
            }
            let contacts = name(requestsText("Contacts"))
            let manage = name(requestsText("Manage devices and recovery"))
            let scan = name(requestsText("Scan emergency copy"))
            return requestsText(
                "After you print the copy, open \(contacts) → \(manage) → \(scan). Scan all codes and check this fingerprint."
            )
        }

        private func readFingerprint(of code: Data) async {
            guard case .emergency(let bytes) = await model.readOperation(.emergencyCopy(code)),
                let record = try? EmergencyRecord(bytes)
            else {
                guard !Task.isCancelled else { return }
                problem = model.failure ?? ApprovalError.internalFailure.journalMessage
                return
            }
            fingerprint = record.fingerprint
        }
    #endif
}

/// A way to save or to send the code.
struct RevocationWay: View {
    let title: LocalizedStringResource
    let symbol: String
    var note: LocalizedStringResource?

    var body: some View {
        SymbolRow(symbol: symbol) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                if let note { Text(note).font(.subheadline) }
            }
        }
    }
}
