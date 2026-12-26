// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    extension DeviceLink {
        var participants: [String] { [primary, secondary] }
    }

    struct DevicePanel: View {
        let model: SavedInbox
        @Environment(\.dismiss) private var dismiss
        @State private var links: [DeviceLink] = []
        @State private var selected: SavedContact?
        @State private var importing = false
        @State private var admission = false
        @State private var inspected: DeviceLink?
        @State private var reading = false
        @State private var pending: PortableAction?
        @State private var output: TransferFile?
        @State private var document: TransferFile?
        @State private var failed = false

        var body: some View {
            NavigationStack {
                List {
                    if let snapshot = model.snapshot {
                        selection(snapshot.contacts)
                        operations
                        destinations(snapshot)
                        if let output { delivery(output, proof: true) }
                        forEachLink
                    }
                    if reading || model.busy { ProgressView() }
                }
                .navigationTitle(Text(requestsText("Link devices")))
                .navigationBarTitleDisplayMode(.inline)
                .disabled(model.busy || reading)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { dismiss() }.disabled(model.busy)
                    }
                }
            }
            .privacyCover()
            .onChange(of: model.snapshot?.contacts) { _, contacts in
                guard let selected, contacts?.contains(selected) != true else { return }
                self.selected = nil
                output = nil
            }
            .interactiveDismissDisabled(model.busy)
            .task { await perform(.links) }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.device.content]
            ) {
                result in
                guard let url = try? result.get() else { failed = true; return }
                read(url)
            }
            .sheet(
                isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } })
            ) {
                if let pending {
                    confirmation(pending)
                }
            }
            .alert(
                Text(requestsText("Could not verify or save the device link.")),
                isPresented: $failed
            ) {}
        }

        private func confirmation(_ action: PortableAction) -> some View {
            ConfirmationSheet(
                title: requestsText("Confirm device link"),
                message: action.signs
                    ? requestsText(
                        "Link only your own phones. The primary phone can sign restrictions or revoke the linked phone. Check the ID first."
                    )
                    : requestsText(
                        "Check the primary phone first, then the linked phone. The primary phone can restrict or revoke the linked phone. You review each update separately."
                    ),
                detail: action.signs
                    ? selected.map { $0.name + "\n" + $0.fingerprint }
                    : inspected.map { $0.primary + "\n\n" + $0.secondary },
                action: title(action),
                destructive: false,
                identifier: "devices.confirm"
            ) {
                Task { await perform(action) }
            }
            .privacyCover()
        }

        private func selection(_ contacts: [SavedContact]) -> some View {
            Section {
                Text(
                    requestsText(
                        "Pair both phones in person first. Linking does not copy contacts or permissions."
                    )
                )
                ForEach(contacts.filter { $0.remote == nil }) { contact in
                    Button {
                        selected = contact
                        output = nil
                    } label: {
                        VStack(alignment: .leading) {
                            Text(verbatim: contact.name)
                            Text(verbatim: contact.fingerprint.inValueOrder()).font(
                                .caption.monospaced()
                            )
                        }
                    }
                    .accessibilityAddTraits(selected == contact ? .isSelected : [])
                    .badge(selected == contact ? Text(requestsText("Selected")) : nil)
                }
            } header: {
                Text(requestsText("Select a phone"))
            }
        }

        @ViewBuilder private func destinations(_ snapshot: JournalSnapshot) -> some View {
            NavigationLink {
                TrustPanel(model: model)
            } label: {
                Text(requestsText("Trust history and permissions"))
            }
            if !snapshot.contacts.isEmpty {
                NavigationLink {
                    DeviceKeysPanel(model: model)
                } label: {
                    Text(requestsText("Receive keys"))
                }
            }
            if let selected {
                NavigationLink {
                    RotationPanel(model: model, contact: selected)
                } label: {
                    Text(requestsText("Change receive key"))
                }
                NavigationLink {
                    IntroductionPanel(model: model, contact: selected)
                } label: {
                    Text(requestsText("Introduce a linked phone"))
                }
            }
        }

        private var operations: some View {
            Section {
                if let selected {
                    Button(requestsText("New phone · Create proof")) {
                        pending = .proof(selected.id)
                    }
                    Button(requestsText("Primary phone · Open proof")) {
                        admission = true
                        importing = true
                    }
                }
                Button(requestsText("Open a signed link")) {
                    admission = false
                    importing = true
                }
            } footer: {
                Text(
                    requestsText(
                        "Send the proof to your primary phone. Then open its signed link on the new phone."
                    )
                )
            }
        }

        private var forEachLink: some View {
            ForEach(links, id: \.participants) { link in
                Section {
                    Text(verbatim: link.primary.inValueOrder()).font(.callout.monospaced())
                    Text(verbatim: link.secondary.inValueOrder()).font(.callout.monospaced())
                    if !link.event.isEmpty {
                        delivery(TransferFile(link.event, type: .device), proof: false)
                    }
                } header: {
                    Text(requestsText("Primary and linked phone"))
                }
            }
        }

        @ViewBuilder private func delivery(_ file: TransferFile, proof: Bool) -> some View {
            Button(proof ? requestsText("Save proof") : requestsText("Save signed link")) {
                document = file
            }
            Button(proof ? requestsText("Share proof") : requestsText("Share signed link")) {
                file.share()
            }
        }

        private func read(_ url: URL) {
            let generation = model.transferGeneration
            reading = true
            Task {
                defer { reading = false }
                let bytes = await Task.detached { try? TransferType.device.read(url) }.value
                guard model.transferGeneration == generation else { return }
                guard let bytes else { failed = true; return }
                if admission, let selected {
                    pending = .admit(selected.id, bytes)
                } else if !admission {
                    if case .linkPreview(let link) = await model.portable(.inspectDevice(bytes)) {
                        inspected = link
                        pending = .accept(bytes)
                    }
                }
            }
        }

        private func title(_ action: PortableAction) -> LocalizedStringResource {
            switch action {
            case .proof: requestsText("Create proof for my other phone")
            case .admit: requestsText("Link my new phone")
            default: requestsText("Verify and save link")
            }
        }

        private func perform(_ action: PortableAction) async {
            guard !Task.isCancelled else { return }
            output = nil
            let reason = String(localized: title(action))
            let result = await model.portable(action, reason: reason)
            switch result {
            case .links(let values): links = values
            case .proof(let bytes): output = TransferFile(bytes, type: .device)
            case .admission: await perform(.links)
            default: failed = true
            }
        }
    }
#endif
