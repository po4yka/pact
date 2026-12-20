// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct RemotePanel: View {
        let model: SavedInbox
        @Environment(\.dismiss) private var dismiss
        @State private var view: RemoteProgress?
        @State private var importing = false
        @State private var importAction: RemoteCommand = .open
        @State private var witness = Data()
        @State private var reviewed = Data()
        @State private var channel = ""
        @State private var code = ""
        @State private var document: TransferFile?
        @State private var failed = false
        @State private var cancelling = false
        @State private var reading = false

        var body: some View {
            NavigationStack {
                List {
                    if let view {
                        Section {
                            Text(Self.instruction(view.stage))
                            if !view.peer.isEmpty {
                                Text(verbatim: view.peer).font(.callout.monospaced())
                            }
                            if !view.method.isEmpty { Text(verbatim: view.method) }
                            if view.expires.timeIntervalSince1970 > 0 {
                                LabeledContent {
                                    Text(view.expires, format: .dateTime)
                                } label: {
                                    Text(requestsText("Valid until"))
                                }
                            }
                        }
                        RemoteGuides()
                        actions(view)
                    } else if failed {
                        Button(requestsText("Cancel invitation"), role: .destructive) {
                            cancelling = true
                        }
                    }
                    if model.busy || reading { ProgressView() }
                }
                .navigationTitle(Text(requestsText("Add a contact remotely")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Continue later")) { dismiss() }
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
                    guard let data else { failed = true; return }
                    await run(importAction, data)
                }
            }
            .confirmationDialog(
                Text(
                    requestsText(
                        "Stop this exchange on this device? The old invitation cannot be used again here."
                    )
                ),
                isPresented: $cancelling,
                titleVisibility: .visible
            ) {
                Button(requestsText("Cancel invitation"), role: .destructive) {
                    Task { await run(.close) }
                }
            }
            .alert(
                Text(
                    requestsText(
                        "Cannot verify this step. Check the file, code, and selected contact. If the codes differ, stop and contact the person independently."
                    )
                ),
                isPresented: $failed
            ) {}
        }

        static func instruction(_ stage: String) -> LocalizedStringResource {
            switch stage {
            case "offer":
                requestsText(
                    "Send the invitation. Open the reply here. This device is not verified yet."
                )
            case "first":
                requestsText(
                    "Check 1 of 2 · Exchange the invitation and reply first. Then send your code in a separate verified chat and paste the other code here."
                )
            case "introduction":
                requestsText(
                    "Exchange the next files in the original chat. Open the other file here."
                )
            case "second":
                requestsText(
                    "Check 2 of 2 · Send your new code through the same independent channel. Paste the new code from the other person."
                )
            case "confirm":
                requestsText("Review the device and the witness. Both devices must sign to finish.")
            case "receipt":
                requestsText(
                    "Send your signed confirmation and open the signed confirmation from the other device. The contact is still pending."
                )
            case "saved":
                requestsText(
                    "Contact saved. Make sure the other person receives your confirmation too."
                )
            case "preview":
                requestsText(
                    "Both devices match your in-person contacts. Sign only if you know both people and they asked you to introduce them."
                )
            case "endorsed":
                requestsText(
                    "Send this signed introduction to both people. Each must select you as the witness."
                )
            case "expired": requestsText("This invitation expired. Start again.")
            case "":
                requestsText(
                    "Send a 24-hour invitation in a private chat. The file includes your device name and public keys. Only send it to the intended person."
                )
            default:
                requestsText(
                    "Cannot verify this step. Check the file, code, and selected contact. If the codes differ, stop and contact the person independently."
                )
            }
        }

        @ViewBuilder private func actions(_ state: RemoteProgress) -> some View {
            let stage = state.stage
            if stage.isEmpty || stage == "expired" {
                Button(requestsText("Create invitation")) { Task { await run(.create) } }
                Button(requestsText("Introduce two people")) { pick(.preview) }
            }
            filesAndCodes(state)
            if stage == "first" {
                Section {
                    Text(
                        requestsText(
                            "Send this request to someone who checked both devices in person. Ask them to open it with “Introduce two people” and send the signed file to both of you."
                        )
                    )
                    Button(requestsText("Ask a mutual contact")) {
                        TransferFile(state.reference, type: .invite).share()
                    }
                    if model.invitation == nil { witnesses(nil) }
                }
            }
            if stage == "confirm" {
                Button(requestsText("Check and sign for contact checks only")) {
                    Task { await run(.sign) }
                }
            }
            if stage == "preview" {
                Button(requestsText("Sign this introduction")) {
                    Task { await run(.endorse, reviewed) }
                }
            }
            if stage == "saved" {
                Button(requestsText("Finish sharing")) { Task { await run(.close) } }
            } else if !["", "expired", "preview", "endorsed"].contains(stage) {
                Button(requestsText("Cancel invitation"), role: .destructive) { cancelling = true }
            }
        }

        @ViewBuilder private func filesAndCodes(_ state: RemoteProgress) -> some View {
            let stage = state.stage
            if !state.packet.isEmpty {
                Section {
                    Button(requestsText("Share current file")) {
                        TransferFile(state.packet, type: .invite).share()
                    }
                    Button(requestsText("Save current file")) {
                        document = TransferFile(state.packet, type: .invite)
                    }
                }
            }
            if ["", "expired", "offer", "introduction", "receipt"].contains(stage) {
                Button(requestsText("Open a .pactinvite file")) { pick(.open) }
            }
            sharedFile(stage)
            if !state.code.isEmpty {
                if stage == "first" || stage == "second" {
                    comparison(state)
                } else {
                    Button(requestsText("Send my code separately")) {
                        SharePresenter.present(state.code)
                    }
                }
            }
        }

        @ViewBuilder private func sharedFile(_ stage: String) -> some View {
            if let input = model.invitation {
                if ["", "expired", "offer", "introduction", "receipt"].contains(stage) {
                    Button(requestsText("Open shared invitation")) {
                        Task { await run(.open, input) }
                    }
                }
                if stage == "first" {
                    witnesses(input)
                }
                Button(requestsText("Introduce two people")) { Task { await run(.preview, input) } }
                Button(requestsText("Discard file")) { model.invitation = nil }
            }
        }

        @ViewBuilder private func witnesses(_ input: Data?) -> some View {
            Menu {
                ForEach(model.snapshot?.contacts.filter { $0.remote == nil } ?? []) { contact in
                    Button {
                        witness = contact.id
                        if let input {
                            Task { await run(.delegate, input) }
                        } else {
                            pick(.delegate)
                        }
                    } label: {
                        Text(verbatim: contact.name + " · " + contact.fingerprint)
                    }
                }
            } label: {
                Text(requestsText("Select your witness and open their signed file"))
            }
        }

        static func codeTooLong(_ value: String) -> Bool {
            value.utf8.count > 256
        }

        private func comparison(_ state: RemoteProgress) -> some View {
            Section {
                Button(requestsText("Send my code separately")) {
                    SharePresenter.present(state.code)
                }
                Text(
                    requestsText("I received this code in a separate chat that I verified earlier")
                )
                if state.stage == "first" {
                    ForEach(["Signal", "Telegram", "iMessage"], id: \.self) { name in
                        Button {
                            channel = name
                        } label: {
                            HStack {
                                Text(verbatim: name);
                                if channel == name { Image(systemName: "checkmark") }
                            }
                        }.accessibilityAddTraits(channel == name ? .isSelected : [])
                    }
                }
                codeInput
                let first = state.stage == "first"
                Button(
                    first
                        ? requestsText("Compare the full code")
                        : requestsText("Check and sign for contact checks only")
                ) {
                    guard !Self.codeTooLong(code) else { return }
                    let input = Data(code.utf8)
                    Task { await run(first ? .compare : .sign, input) }
                }
                .disabled(code.isEmpty || Self.codeTooLong(code) || (first && channel.isEmpty))
            }
        }

        private func pick(_ command: RemoteCommand) {
            importAction = command
            importing = true
        }

        private func run(_ command: RemoteCommand, _ data: Data = Data()) async {
            let method = command == .sign ? view?.method ?? "" : channel
            let action = PortableAction.remote(command, data, method, witness)
            let reason = String(
                localized: command == .endorse
                    ? requestsText("Sign this introduction")
                    : requestsText("Check and sign for contact checks only")
            )
            guard case .remote(let next) = await model.portable(action, reason: reason) else {
                failed = true
                return
            }
            if model.invitation == data { model.invitation = nil }
            reviewed = command == .preview ? data : Data()
            code = ""
            channel = ""
            view = next
            if next.stage == "saved" || command == .close { await model.update(.list) }
        }
    }

    private extension RemotePanel {
        @ViewBuilder var codeInput: some View {
            TextField(text: $code, axis: .vertical) {
                Text(requestsText("Code from the other person"))
            }
            .autocorrectionDisabled()
            .textInputAutocapitalization(.never)
            .lineLimit(1...4)
            .sensitiveTextEntry()
            .accessibilityIdentifier("remote.code")
            if Self.codeTooLong(code) {
                Text(
                    requestsText(
                        "This code is too long. Enter only the code from the other person."
                    )
                )
                .accessibilityIdentifier("remote.code.error")
            }
        }
    }

    struct RemoteGuides: View {
        @State private var expanded: Bool

        init(expanded: Bool = false) {
            self.expanded = expanded
        }

        var body: some View {
            Section {
                Text(
                    requestsText(
                        "Use a different chat that you verified before this exchange for both code checks. Pact cannot check which chat you use. If you only have one chat, return later or ask a mutual contact."
                    )
                )
                DisclosureGroup(isExpanded: $expanded) {
                    Text(
                        requestsText(
                            "Signal · Open the private chat. Tap the name and view the safety number. Stop if it changed. For delivery, tap + and attach the file."
                        )
                    )
                    Text(
                        requestsText(
                            "Telegram · Open the profile → … → Start Secret Chat. Attach the file inside that chat. For code checks, use the original secret chat on the same device only if you already checked its encryption key. Do not use a cloud chat."
                        )
                    )
                    Text(
                        requestsText(
                            "iMessage · On Apple devices, tap the name in Messages → Verify Contact. Use a previously verified conversation with Contact Key Verification. Stop if you see a warning."
                        )
                    )
                } label: {
                    Text(requestsText("How to choose a chat"))
                }
            }
        }

    }
#endif
