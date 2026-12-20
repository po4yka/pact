// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation
    import PactCoreFFI
    import SwiftUI

    extension SavedInbox {
        /// Handles a file opened by the system. No file can unlock the journal.
        public func receive(_ url: URL) {
            guard !readingFile, pending == nil, invitation == nil else {
                invalidFile = true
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

        func verifyRevocation() async {
            guard let pending, pending.revocation, canSwitch else { return }
            self.pending = nil
            await update(.applyRevocation(pending.packet))
        }
    }

    struct FileActions: View {
        let directory: SavedInbox
        var inbox: InboxModel?
        @Environment(\.nearbyScanner) private var scanner
        @State private var nearby = false
        @State private var scan = false
        @State private var importing = false
        @State private var confirmation = false

        var body: some View {
            Section {
                if directory.invalidFile {
                    Text(requestsText("Could not open the Pact file."))
                }
                if directory.readingFile {
                    ProgressView()
                } else if let pending = directory.pending {
                    if pending.revocation {
                        Button(requestsText("Apply this signed revocation?")) {
                            confirmation = true
                        }
                    } else if let inbox, let contact = inbox.selectedContact {
                        Text(verbatim: contact.name).font(.headline)
                        Text(verbatim: contact.fingerprint).font(.caption.monospaced())
                        Button(requestsText("Verify file with this device")) {
                            Task { await directory.verify(inbox) }
                        }
                    } else {
                        Text(requestsText("Select a paired device to verify the file."))
                    }
                    Button(requestsText("Discard file"), role: .cancel) { directory.pending = nil }
                } else {
                    Button(requestsText("Open a Pact file")) { importing = true }
                    if scanner != nil {
                        if let inbox, inbox.selectedContact != nil, inbox.incoming == nil {
                            Button(
                                inbox.outgoing
                                    ? requestsText("Scan reply QR")
                                    : requestsText("Scan request QR")
                            ) { scan = true }
                        }
                        Button(requestsText("Receive via Bluetooth")) { nearby = true }
                    }
                }
            }
            .sheet(isPresented: $scan) {
                if let scanner, let inbox {
                    QrScan(
                        scanner: scanner,
                        kind: inbox.outgoing ? .reply : .capsule,
                        instruction: inbox.outgoing
                            ? requestsText("Scan reply QR") : requestsText("Scan request QR")
                    ) { packet in
                        guard directory.inbox === inbox, directory.canSwitch, inbox.route == .inbox
                        else { return false }
                        Task {
                            guard directory.inbox === inbox, directory.canSwitch,
                                inbox.route == .inbox
                            else { return }
                            await inbox.verify(packet)
                        }
                        return true
                    }
                }
            }
            .sheet(isPresented: $nearby) {
                if let scanner {
                    NearbyTransfer(
                        scanner: scanner,
                        receive: { data in
                            guard directory.snapshot != nil,
                                inbox == nil || inbox === directory.inbox
                            else { return }
                            directory.receive(bytes: data)
                        }
                    )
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
            .confirmationDialog(
                Text(requestsText("Apply this signed revocation?")),
                isPresented: $confirmation
            ) {
                Button(requestsText("Verify and revoke"), role: .destructive) {
                    Task { await directory.verifyRevocation() }
                }
            }
        }
    }
#endif
