// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    extension SavedInbox {
        /// Handles a file opened by the system. No file can unlock the journal.
        public func receive(_ url: URL) { read(url, shared: false) }

        /// Takes the capsule of the share extension, or returns false when there is none or another
        /// item waits (ADR-056). The file stays in the App Group until the user checks or discards
        /// the capsule, so a lock does not lose it.
        public func receiveShared(_ url: URL) -> Bool {
            sharedFile = url
            guard !readingFile, pending == nil, invitation == nil,
                FileManager.default.fileExists(atPath: url.path())
            else { return false }
            read(url, shared: true)
            return true
        }

        /// The user checked or discarded the waiting item. The extension can already have written a
        /// newer capsule, which is then the next one.
        func finishPending() {
            pending = nil
            guard let url = sharedFile else { return }
            if let sharedBytes, (try? TransferType.capsule.read(url)) == sharedBytes {
                try? FileManager.default.removeItem(at: url)
            }
            sharedBytes = nil
            _ = receiveShared(url)
        }

        private func read(_ url: URL, shared: Bool) {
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
                } else if shared {
                    receive(bytes: data.flatMap { try? TrialTransfer.file($0, revocation: false) })
                    sharedBytes = pending == nil ? nil : data
                    if pending == nil { try? FileManager.default.removeItem(at: url) }
                } else {
                    receive(bytes: data)
                }
            }
        }

        func receive(bytes: Data?) {
            guard pending == nil else {
                fileWaiting = true
                return
            }
            pending = bytes.flatMap { try? TrialTransfer(file: $0) }
            invalidFile = pending == nil
        }

        func verify(_ inbox: InboxModel) async {
            guard let pending, !pending.revocation, self.inbox === inbox, canSwitch,
                inbox.route == .inbox, let sender, inbox.selectedContact?.id == sender.id
            else { return }
            finishPending()
            await inbox.verify(pending.packet)
        }

    }

    extension InboxModel {
        var scanKind: TrialQrKind { outgoing ? .reply : .capsule }

        var scanInstruction: LocalizedStringResource {
            outgoing
                ? requestsText("Scan the reply QR code") : requestsText("Scan the request QR code")
        }
    }

    /// Why a second file did not open.
    struct FileWaitingNote: View {
        static let row = "inbox.fileWaiting"
        let directory: SavedInbox

        var body: some View {
            if directory.fileWaiting {
                Text(
                    requestsText(
                        "A file is already waiting. Finish or discard it, then open the new file."
                    )
                )
                .id(Self.row)
            }
        }
    }

    /// A received file or message, above the contact until the user checks or discards it.
    struct WaitingFile: View {
        let directory: SavedInbox?
        let inbox: InboxModel

        var body: some View {
            if let directory, directory.pending != nil {
                Section { FileActions(directory: directory, inbox: inbox) }
            }
        }
    }

    /// The rows that receive a file or a message, or the rows of the one that waits. Each sheet
    /// belongs to one row. A sheet on the section opens once for each row, then closes.
    struct FileActions: View {
        static let revocation = "revocation.check"
        let directory: SavedInbox
        var inbox: InboxModel?
        @Environment(\.nearbyScanner) private var scanner
        @State private var nothingPasted = false
        @State private var nearby = false
        @State private var scan: ScanSession?
        @State private var importing = false
        @State private var preview: RevocationPreview?

        var body: some View {
            Group {
                if directory.invalidFile {
                    Text(requestsText("Could not open the Pact file."))
                }
                FileWaitingNote(directory: directory)
                if directory.readingFile {
                    ProgressView()
                } else if let pending = directory.pending {
                    if pending.revocation {
                        checkButton(pending)
                    } else {
                        SenderRows(directory: directory, inbox: inbox)
                    }
                    Button(requestsText("Discard file"), role: .cancel) {
                        directory.finishPending()
                    }
                } else {
                    if inbox == nil { pasteRows }
                    openButton
                    if let scanner {
                        if let inbox, inbox.selectedContact != nil, inbox.incoming == nil {
                            scanButton(inbox, with: scanner)
                        }
                        nearbyButton(scanner)
                    }
                }
            }
        }

        private var openButton: some View {
            Button {
                importing = true
            } label: {
                SymbolRow(symbol: "doc") { Text(requestsText("Open a .pact file")) }
            }
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.capsule.content]
            ) { result in
                switch result {
                case .success(let url): directory.receive(url)
                case .failure: directory.invalidFile = true
                }
            }
        }

        @ViewBuilder private var pasteRows: some View {
            PasteRow(
                title: requestsText("Paste from a message"),
                identifier: "directory.paste"
            ) { nothingPasted = !directory.receive(text: $0) }
            if nothingPasted {
                Text(
                    requestsText(
                        "The clipboard has no Pact request or answer. If it is a revocation code, open Contacts and tap “Check a revocation code”."
                    )
                )
            }
        }

        private func checkButton(_ pending: TrialTransfer) -> some View {
            Button(requestsText("Check signed revocation")) {
                Task {
                    guard directory.pending?.packet == pending.packet else { return }
                    preview = await directory.previewRevocation(pending.packet)
                }
            }
            .id(Self.revocation)
            .accessibilityIdentifier(Self.revocation)
            .modifier(
                RevocationConfirmation(
                    model: directory,
                    preview: $preview,
                    onConfirm: { directory.finishPending() }
                )
            )
        }

        private func scanButton(_ inbox: InboxModel, with scanner: PairingScanner) -> some View {
            Button {
                scan = ScanSession(inbox.scanKind)
            } label: {
                SymbolRow(symbol: "qrcode.viewfinder") { Text(inbox.scanInstruction) }
            }
            .sheet(item: $scan) { session in
                QrScan(
                    scanner: scanner,
                    session: session,
                    instruction: inbox.scanInstruction
                ) { packet in
                    guard directory.inbox === inbox, directory.canSwitch,
                        inbox.route == .inbox
                    else { return false }
                    Task { await directory.open(packet, in: inbox) }
                    return true
                }
                .systemAccent()
            }
        }

        private func nearbyButton(_ scanner: PairingScanner) -> some View {
            Button {
                nearby = true
            } label: {
                SymbolRow(symbol: "dot.radiowaves.left.and.right") {
                    Text(requestsText("Receive via Bluetooth"))
                }
            }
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
