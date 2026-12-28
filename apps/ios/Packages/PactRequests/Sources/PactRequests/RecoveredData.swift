// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// The records of a restored archive and the steps to replace a lost phone.
    struct RecoveredData: View {
        let model: SavedInbox
        let showRequests: (() -> Void)?
        let close: () -> Void
        @Environment(\.scenePhase) private var phase
        @State var data: ArchivedData?
        /// The contacts at the time of the last load. A new pairing changes the steps.
        @State private var paired: [Data]?
        @State private var checkedFile: TransferFile?
        @State private var check: Task<Void, Never>?
        @State private var importing = false
        @State private var reading = false
        @State private var wrongFile = false
        @State private var clearConsent = false

        var body: some View {
            List {
                if let failure = model.failure { DirectoryFailure(text: failure) }
                if reading || model.busy {
                    ProgressView()
                } else if let data {
                    contents(data)
                }
            }
            .navigationTitle(Text(requestsText("Recovered data")))
            .navigationBarTitleDisplayMode(.inline)
            .task {
                let contacts = model.snapshot?.contacts.map(\.id)
                guard data == nil || paired != contacts else { return }
                await perform(.recovered)
                paired = contacts
            }
            .onDisappear { check?.cancel() }
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.capsule.content]
            ) { result in
                guard let url = try? result.get() else { return }
                read(url)
            }
            .onChange(of: phase) { _, next in
                guard next == .background else { return }
                check?.cancel()
                SharePresenter.dismiss()
                close()
            }
            .confirmationDialog(
                Text(requestsText("Delete the restored copy here?")),
                isPresented: $clearConsent
            ) {
                Button(requestsText("Delete recovered data"), role: .destructive) {
                    Task { await perform(.clear) }
                }
            }
            .alert(
                Text(
                    requestsText(
                        "Pact could not verify this file for the phone that created the archive. Choose the .pact revocation file of that phone. If you do not have it, ask each contact to block that phone."
                    )
                ),
                isPresented: $wrongFile
            ) {}
        }

        @ViewBuilder private func contents(_ data: ArchivedData) -> some View {
            if data.isEmpty {
                Text(requestsText("No recovered data on this phone."))
            } else {
                if let plan = data.replacement {
                    replacement(plan, records: data)
                } else {
                    Text(
                        requestsText(
                            "Pair again in person with each contact. If these records come from a phone that you lost, also ask each contact to block that phone."
                        )
                    )
                    pairAgain
                }
                ArchivedRows(data: data) { clearConsent = true }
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
                    importing = true
                }
                if let checkedFile {
                    Text(
                        requestsText(
                            "The file matches the old phone. Send it only to the contacts of the old phone. A recipient can identify and block that phone. Offline contacts must receive and apply the file. Sharing does not confirm a block."
                        )
                    )
                    Button(requestsText("Share the verified file")) {
                        guard phase == .active, model.snapshot != nil else { return }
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
        }

        private func read(_ url: URL) {
            checkedFile = nil
            reading = true
            let generation = model.transferGeneration
            check = Task {
                defer { reading = false }
                let bytes = try? await Task.detached { try TransferType.capsule.read(url) }.value
                guard !Task.isCancelled, generation == model.transferGeneration else { return }
                guard let bytes else { wrongFile = true; return }
                let result = await model.portable(.checkLostDevice(bytes))
                guard !Task.isCancelled, generation == model.transferGeneration else { return }
                if case .checkedLostDevice(true) = result {
                    checkedFile = TransferFile(bytes, type: .capsule)
                } else {
                    wrongFile = true
                }
            }
        }

        private func perform(_ action: PortableAction) async {
            guard case .recovered(let result) = await model.portable(action) else { return }
            data = result
            if result.isEmpty { checkedFile = nil }
        }
    }
#endif
