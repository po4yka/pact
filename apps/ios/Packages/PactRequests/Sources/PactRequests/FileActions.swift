// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    extension SavedInbox {
        /// Handles a file opened by the system. No file can unlock the journal.
        public func receive(_ url: URL) {
            guard !readingFile, pending == nil, invitation == nil else {
                fileWaiting = true
                return
            }
            let generation = transferGeneration
            readingFile = true
            invalidFile = false
            Task {
                let type: TransferType =
                    url.pathExtension.lowercased() == TransferType.invite.rawValue
                    ? .invite : .capsule
                let data = await Task.detached { try? type.read(url) }.value
                guard generation == transferGeneration else { return }
                readingFile = false
                if type == .invite {
                    invitation = data; invalidFile = data == nil
                } else {
                    receive(bytes: data)
                }
            }
        }

        func receive(bytes: Data?) {
            guard pending == nil else { return }
            pending = bytes.flatMap { try? TrialTransfer(file: $0) }
            invalidFile = pending == nil
        }

        func verify(_ inbox: InboxModel) async {
            guard let pending, !pending.revocation, self.inbox === inbox, canSwitch,
                inbox.route == .inbox
            else { return }
            self.pending = nil
            await inbox.verify(pending.packet)
        }

    }

    extension InboxModel {
        var scanKind: TrialQrKind { outgoing ? .reply : .capsule }

        var scanInstruction: LocalizedStringResource {
            outgoing ? requestsText("Scan reply QR") : requestsText("Scan request QR")
        }
    }

    /// Why a second file did not open.
    struct FileWaitingNote: View {
        let directory: SavedInbox

        var body: some View {
            if directory.fileWaiting {
                Text(
                    requestsText(
                        "A file is already waiting. Finish or discard it, then open the new file."
                    )
                )
            }
        }
    }

    /// Each sheet belongs to one row. A sheet on the section opens once for each row, then closes.
    struct FileActions: View {
        let directory: SavedInbox
        var inbox: InboxModel?
        @Environment(\.nearbyScanner) private var scanner
        @State private var nearby = false
        @State private var scan = false
        @State private var importing = false
        @State private var preview: RevocationPreview?

        var body: some View {
            Section {
                if directory.invalidFile {
                    Text(requestsText("Could not open the Pact file."))
                }
                FileWaitingNote(directory: directory)
                if directory.readingFile {
                    ProgressView()
                } else if let pending = directory.pending {
                    if pending.revocation {
                        checkButton(pending)
                    } else if let inbox, let contact = inbox.selectedContact {
                        Text(verbatim: contact.name).font(.headline)
                        Text(verbatim: contact.fingerprint.inValueOrder()).font(
                            .caption.monospaced()
                        )
                        Button(requestsText("Verify file with this device")) {
                            Task { await directory.verify(inbox) }
                        }
                    } else {
                        Text(requestsText("Select a paired device to verify the file."))
                    }
                    Button(requestsText("Discard file"), role: .cancel) { directory.pending = nil }
                } else {
                    Button(requestsText("Open a Pact file")) { importing = true }
                    if let scanner {
                        if let inbox, inbox.selectedContact != nil, inbox.incoming == nil {
                            scanButton(inbox, with: scanner)
                        }
                        nearbyButton(scanner)
                    }
                }
            }
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.capsule.content]
            ) {
                result in
                switch result {
                case .success(let url):
                    directory.receive(url)
                case .failure: directory.invalidFile = true
                }
            }
        }

        private func checkButton(_ pending: TrialTransfer) -> some View {
            Button(requestsText("Check signed revocation")) {
                Task {
                    guard directory.pending?.packet == pending.packet else { return }
                    preview = await directory.previewRevocation(pending.packet)
                }
            }
            .accessibilityIdentifier("revocation.check")
            .modifier(
                RevocationConfirmation(model: directory, preview: $preview) {
                    directory.pending = nil
                }
            )
        }

        private func scanButton(_ inbox: InboxModel, with scanner: PairingScanner) -> some View {
            Button(inbox.scanInstruction) { scan = true }
                .sheet(isPresented: $scan) {
                    QrScan(
                        scanner: scanner,
                        kind: inbox.scanKind,
                        instruction: inbox.scanInstruction
                    ) { packet in
                        guard directory.inbox === inbox, directory.canSwitch,
                            inbox.route == .inbox
                        else { return false }
                        Task {
                            guard directory.inbox === inbox, directory.canSwitch,
                                inbox.route == .inbox
                            else { return }
                            await inbox.verify(packet)
                        }
                        return true
                    }
                    .systemAccent()
                }
        }

        private func nearbyButton(_ scanner: PairingScanner) -> some View {
            Button(requestsText("Receive via Bluetooth")) { nearby = true }
                .sheet(isPresented: $nearby) {
                    NearbyTransfer(
                        scanner: scanner,
                        receive: { data in
                            guard directory.snapshot != nil,
                                inbox == nil || inbox === directory.inbox
                            else { return }
                            directory.receive(bytes: data)
                        }
                    )
                    .systemAccent()
                }
        }
    }
#endif
