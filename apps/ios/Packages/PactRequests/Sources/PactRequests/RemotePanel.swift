// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct RemotePanel: View {
        nonisolated static func codeTooLong(_ value: String) -> Bool {
            value.utf8.count > 256
        }

        let model: SavedInbox
        @Environment(\.dismiss) private var dismiss
        @State private var view: RemoteProgress?
        @State private var importing = false
        @State private var importAction: RemoteCommand = .open
        @State private var witness = Data()
        @State private var reviewed = Data()
        @State private var editing = false
        @State private var document: TransferFile?
        @State private var error: LocalizedStringResource?
        @State private var closing = false
        @State private var reading = false
        @AccessibilityFocusState private var focused: Bool

        private var step: RemoteStep { editing ? .plan : RemoteStep(view?.stage ?? "") }

        var body: some View {
            NavigationStack {
                List {
                    if let view { content(view) }
                    if model.busy || reading { ProgressView() }
                }
                .id(step)
                .scrollsToRefusedDeviceName(model.deviceName)
                .navigationTitle(Text(step.title))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button {
                            dismiss()
                        } label: {
                            Label {
                                Text(requestsText("Continue later"))
                            } icon: {
                                Image(systemName: "xmark")
                            }
                        }
                    }
                }
            }
            .privacyCover()
            .disabled(model.busy || reading)
            .interactiveDismissDisabled(model.busy || reading)
            .task { await run(.resume) }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.invite.content]
            ) { result in
                guard case .success(let url) = result else { return }
                reading = true
                Task {
                    let data = await Task.detached { try? TransferType.invite.read(url) }.value
                    reading = false
                    guard let data else {
                        error = requestsText(
                            "Check the file and step. Unlock again if necessary. Ask for the original attachment."
                        ); return
                    }
                    await run(importAction, data)
                }
            }
            .confirmationDialog(
                Text(
                    step == .saved
                        ? requestsText(
                            "You cannot send this confirmation again from Pact after closing. The saved contact stays on this device."
                        )
                        : requestsText(
                            "Stop on this device? You cannot use this invitation here again. Files already shared cannot be recalled."
                        )
                ),
                isPresented: $closing,
                titleVisibility: .visible
            ) {
                Button(
                    step == .saved
                        ? requestsText("Close exchange") : requestsText("Cancel invitation"),
                    role: .destructive
                ) {
                    Task { await run(.close) }
                }
            }
            .alert(
                Text(
                    error
                        ?? requestsText(
                            "Cannot verify this step. Check the file, code, and selected contact. If the codes differ, stop and contact the person independently."
                        )
                ),
                isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } })
            ) {}
        }

        @ViewBuilder private func content(_ state: RemoteProgress) -> some View {
            let asking = step == .first && state.verification == "Witness"
            Text(
                asking
                    ? requestsText(
                        "Send this request to someone who checked both devices in person. Ask them to open it with “Introduce two people” and send the signed file to both of you."
                    ) : step.instruction
            )
            .accessibilityFocused($focused)
            .onAppear { focused = true }
            switch step {
            case .start, .expired: entry
            case .plan:
                RemotePlan(
                    delivery: RemoteChat(rawValue: state.delivery),
                    check: RemoteChat(rawValue: state.verification)
                ) { files, checks in
                    Task { await run(.plan, Data(checks.rawValue.utf8), files.rawValue) }
                }
            case .first, .second:
                if asking {
                    witnesses(state)
                } else {
                    let first = step == .first
                    let channel = first ? state.verification : state.method
                    RemoteCheck(
                        first: first,
                        own: state.code,
                        chat: RemoteChat(rawValue: channel),
                        peer: state.peer
                    ) { bytes in
                        Task { await run(first ? .compare : .sign, bytes, channel) }
                    }
                }
            case .preview, .confirm: authorize(state)
            case .offer, .reply, .introduction, .receipt, .saved, .endorsed: files(state)
            case .unknown: EmptyView()
            }
            if model.invitation != nil {
                Button(requestsText("Discard received file")) { model.invitation = nil }
            }
            details(state)
        }

        @ViewBuilder private var entry: some View {
            if model.snapshot?.hasIdentity == false {
                Section { DeviceNameField(draft: model.deviceName) }
            }
            if model.invitation != nil {
                received
            } else {
                Button(requestsText("Create invitation")) { Task { await run(.create) } }
                    .buttonStyle(.borderedProminent)
                Button(requestsText("Open a .pactinvite file")) { pick(.open) }
            }
            RemoteGuides(files: true)
            Section { Button(requestsText("Introduce two people")) { pick(.preview) } }
        }

        private var received: some View {
            Button(requestsText("Review received file")) { pick(.open) }.buttonStyle(
                .borderedProminent
            )
        }

        @ViewBuilder private func authorize(_ state: RemoteProgress) -> some View {
            Text(verbatim: state.peer).font(.callout.monospaced())
            if step == .preview {
                Button(requestsText("Sign this introduction")) {
                    Task { await run(.endorse, reviewed) }
                }
                .buttonStyle(.borderedProminent)
            } else {
                LabeledContent {
                    Text(verbatim: state.method)
                } label: {
                    Text(requestsText("Verification method"))
                }
                Text(requestsText("Remote · Contact checks only"))
                Button(requestsText("Check and sign for contact checks only")) {
                    Task { await run(.sign) }
                }.buttonStyle(.borderedProminent)
            }
        }

        @ViewBuilder private func witnesses(_ state: RemoteProgress) -> some View {
            let contacts = model.snapshot?.contacts.filter { state.witnesses.contains($0.id) } ?? []
            if contacts.isEmpty {
                Text(
                    requestsText(
                        "No eligible contact. Both people must have paired with the same witness in person. Meet in person or continue later."
                    )
                )
            } else {
                Button(requestsText("Ask a mutual contact")) {
                    TransferFile(state.reference, type: .invite, filename: "Pact-Witness").share()
                }.buttonStyle(.borderedProminent)
                Section {
                    ForEach(contacts) { contact in
                        Button {
                            witness = contact.id; pick(.delegate)
                        } label: {
                            Text(verbatim: contact.name + " · " + contact.fingerprint)
                        }
                    }
                } header: {
                    Text(requestsText("Select your witness and open their signed file"))
                }
            }
        }

        @ViewBuilder private func files(_ state: RemoteProgress) -> some View {
            let incoming = step.incoming != nil && model.invitation != nil
            if incoming { received }
            fileChannel(state)
            let file = TransferFile(state.packet, type: .invite, filename: step.filename)
            Button(step.send) { file.share() }.buttonStyle(.borderedProminent)
            if step == .reply {
                Button(requestsText("They opened my reply")) { Task { await run(.replySent) } }
            }
            if let label = step.incoming, !incoming { Button(label) { pick(.open) } }
            Button(requestsText("Save this file")) { document = file }
            RemoteGuides(chat: RemoteChat(rawValue: state.delivery), files: true)
        }

        @ViewBuilder private func fileChannel(_ state: RemoteProgress) -> some View {
            if let chat = RemoteChat(rawValue: state.delivery) {
                LabeledContent {
                    chat.label
                } label: {
                    Text(requestsText("Private chat for files"))
                }
                if let guide = chat.fileGuide { Text(guide).font(.callout) }
            }
        }

        @ViewBuilder private func recovery(_ state: RemoteProgress) -> some View {
            if [.first, .second, .confirm].contains(step) && !state.packet.isEmpty {
                DisclosureGroup {
                    fileChannel(state)
                    let file = TransferFile(state.packet, type: .invite, filename: step.filename)
                    Button(step.send) { file.share() }
                    Button(requestsText("Save this file")) { document = file }
                } label: {
                    Text(requestsText("Did they miss the previous step?"))
                }
            } else if [.introduction, .receipt].contains(step) && !state.code.isEmpty {
                DisclosureGroup {
                    LabeledContent {
                        Text(verbatim: state.method)
                    } label: {
                        Text(requestsText("Previously verified chat for codes"))
                    }
                    Button(
                        step == .introduction
                            ? requestsText("Send my code 1") : requestsText("Send my code 2")
                    ) { SharePresenter.present(state.code) }
                } label: {
                    Text(requestsText("Did they miss the previous step?"))
                }
            }
        }

        @ViewBuilder private func details(_ state: RemoteProgress) -> some View {
            if [.offer, .reply, .first].contains(step) {
                Button(requestsText("Change channels or method")) { editing = true }
            }
            recovery(state)
            if !state.peer.isEmpty && ![.preview, .confirm, .second].contains(step) {
                DisclosureGroup {
                    Text(verbatim: state.peer).font(.callout.monospaced())
                } label: {
                    Text(requestsText("Device and fingerprint"))
                }
            }
            if !state.method.isEmpty && [.receipt, .saved].contains(step) {
                LabeledContent {
                    Text(verbatim: state.method)
                } label: {
                    Text(requestsText("Verification method"))
                }
            }
            if state.expires.timeIntervalSince1970 > 0 {
                LabeledContent {
                    Text(state.expires, format: .dateTime)
                } label: {
                    Text(
                        step == .saved
                            ? requestsText("Can send again until") : requestsText("Valid until")
                    )
                }
            }
            if step == .saved {
                Button(requestsText("Close exchange")) { closing = true }
            } else if ![.start, .expired, .preview, .endorsed].contains(step) {
                Button(requestsText("Cancel invitation"), role: .destructive) { closing = true }
            }
        }

    }

    extension RemotePanel {
        private func pick(_ command: RemoteCommand) {
            if command == .open, !model.acceptsDeviceName() { return }
            if let data = model.invitation {
                Task { await run(command, data) }
            } else {
                importAction = command
                importing = true
            }
        }

        private func run(_ command: RemoteCommand, _ data: Data = Data(), _ method: String = "")
            async
        {
            if command == .open && !data.isEmpty && data == view?.packet {
                error = requestsText("This is your file. Wait for the other file.")
                return
            }
            if [.create, .open].contains(command), !model.acceptsDeviceName() { return }
            let action = PortableAction.remote(command, data, method, witness)
            let reason = String(
                localized: command == .endorse
                    ? requestsText("Sign this introduction")
                    : requestsText("Check and sign for contact checks only")
            )
            guard case .remote(let next) = await model.portable(action, reason: reason) else {
                error = requestsText(
                    "Cannot verify this step. Check the file, code, and selected contact. If the codes differ, stop and contact the person independently."
                )
                return
            }
            if [.open, .preview, .delegate].contains(command) && model.invitation == data {
                model.invitation = nil
            }
            reviewed = command == .preview ? data : Data()
            editing = false
            view = next
            if command == .close { dismiss() }
        }
    }
#endif
