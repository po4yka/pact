// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Observation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// The state of one remote exchange sheet. The presenting view owns it, for the reason in
    /// ``PaymentEditor``. The code of the other person ends with the presentation, with a lock of the
    /// journal, and with the step that it is for.
    @Observable
    final class RemoteEditor: Identifiable {
        var view: RemoteProgress?
        var importAction: RemoteCommand = .open
        var witness = Data()
        var reviewed = Data()
        var error: LocalizedStringResource?
        var reading = false
        var plan = RemotePlanDraft()
        var check = RemoteCheckDraft()
        private(set) var editing = false
        @ObservationIgnored private var started = false

        var step: RemoteStep { editing ? .plan : RemoteStep(view?.stage ?? "") }

        /// True one time. The exchange continues in the editor after the system built the sheet again.
        func start() -> Bool {
            defer { started = true }
            return !started
        }

        /// Shows the committed step. No input of an earlier step stays.
        func show(_ next: RemoteProgress) {
            view = next
            begin(editing: false)
        }

        func changePlan() { begin(editing: true) }

        private func begin(editing: Bool) {
            self.editing = editing
            plan = RemotePlanDraft(
                delivery: RemoteChat(rawValue: view?.delivery ?? ""),
                check: RemoteChat(rawValue: view?.verification ?? "")
            )
            check = RemoteCheckDraft()
        }
    }

    struct RemotePanel: View {
        nonisolated static func codeTooLong(_ value: String) -> Bool {
            value.utf8.count > 256
        }

        @Bindable var editor: RemoteEditor
        let model: SavedInbox
        /// Ends the presentation, for the reason in ``PaymentForm/close``.
        let close: () -> Void
        @State private var importing = false
        @State private var document: TransferFile?
        @State private var closing = false
        @AccessibilityFocusState private var focused: Bool

        private var step: RemoteStep { editor.step }

        var body: some View {
            NavigationStack {
                List {
                    if let view = editor.view { content(view) }
                    if model.busy || editor.reading { ProgressView() }
                }
                .id(step)
                .scrollsToRefusedDeviceName(model.deviceName)
                .readingPane()
                .navigationTitle(Text(step.title))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button {
                            close()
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
            .disabled(model.busy || editor.reading)
            .interactiveDismissDisabled(model.busy || editor.reading)
            .onAppear {
                guard editor.start() else { return }
                Task { await run(.resume) }
            }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.invite.content]
            ) { result in
                guard case .success(let url) = result else { return }
                editor.reading = true
                Task {
                    let data = await Task.detached { try? TransferType.invite.read(url) }.value
                    editor.reading = false
                    guard let data else {
                        editor.error = requestsText(
                            "Check the file and step. Ask for the original attachment."
                        ); return
                    }
                    await run(editor.importAction, data)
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
                    editor.error
                        ?? requestsText(
                            "Cannot verify this step. Check the file, step, and selected contact. If the code from the other person does not pass the check, stop and contact them independently."
                        )
                ),
                isPresented: Binding(
                    get: { editor.error != nil },
                    set: { if !$0 { editor.error = nil } }
                )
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
                RemotePlan(draft: $editor.plan) { files, checks in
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
                        peer: state.peer,
                        draft: $editor.check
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
            Text(verbatim: state.peer.inValueOrder()).font(.callout.monospaced())
            if step == .preview {
                Button(requestsText("Sign this introduction")) {
                    Task { await run(.endorse, editor.reviewed) }
                }
                .buttonStyle(.borderedProminent)
            } else {
                LabeledContent {
                    Text(remoteMethod(state.method))
                } label: {
                    Text(requestsText("Verification method"))
                }
                Text(requestsText("Remote · Keys not checked in person"))
                Button(requestsText("Check and sign as a remote contact")) {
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
                            editor.witness = contact.id; pick(.delegate)
                        } label: {
                            Text(
                                verbatim: contact.name.isolated + " · "
                                    + contact.fingerprint.inValueOrder()
                            )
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
                        Text(remoteMethod(state.method))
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
                Button(requestsText("Change channels or method")) { editor.changePlan() }
            }
            recovery(state)
            if !state.peer.isEmpty && ![.preview, .confirm, .second].contains(step) {
                DisclosureGroup {
                    Text(verbatim: state.peer.inValueOrder()).font(.callout.monospaced())
                } label: {
                    Text(requestsText("Device and fingerprint"))
                }
            }
            if !state.method.isEmpty && [.receipt, .saved].contains(step) {
                LabeledContent {
                    Text(remoteMethod(state.method))
                } label: {
                    Text(requestsText("Verification method"))
                }
            }
            if state.expires.timeIntervalSince1970 > 0 {
                LabeledContent {
                    Text(
                        state.expires,
                        format: Date.FormatStyle(
                            date: .abbreviated,
                            time: .shortened,
                            locale: .current.latinDigits,
                            calendar: Calendar(identifier: .gregorian)
                        )
                    )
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
                editor.importAction = command
                importing = true
            }
        }

        private func run(_ command: RemoteCommand, _ data: Data = Data(), _ method: String = "")
            async
        {
            if command == .open && !data.isEmpty && data == editor.view?.packet {
                editor.error = requestsText("This is your file. Wait for the other file.")
                return
            }
            if [.create, .open].contains(command), !model.acceptsDeviceName() { return }
            let action = PortableAction.remote(command, data, method, editor.witness)
            let reason = String(
                localized: command == .endorse
                    ? requestsText("Sign this introduction")
                    : requestsText("Check and sign as a remote contact")
            )
            guard case .remote(let next) = await model.portable(action, reason: reason) else {
                editor.error =
                    model.authorizationFailure
                    ?? requestsText(
                        "Cannot verify this step. Check the file, step, and selected contact. If the code from the other person does not pass the check, stop and contact them independently."
                    )
                return
            }
            if [.open, .preview, .delegate].contains(command) && model.invitation == data {
                model.invitation = nil
            }
            editor.reviewed = command == .preview ? data : Data()
            editor.show(next)
            if command == .close { close() }
        }
    }
#endif
