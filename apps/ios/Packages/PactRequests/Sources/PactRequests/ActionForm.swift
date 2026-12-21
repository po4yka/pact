// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Observation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// The state of one action form. The presenting view owns it, for the reason in
    /// ``PaymentEditor``.
    @Observable
    final class ActionEditor: Identifiable {
        var action = FamilyAction()
        var mode = ApprovalIntent.actionApproval
        var selected: SavedContact?
        var reviewed: ApprovalTerms?
        var checking = false
        var signing = false
        var invalid = false

        func clear() {
            action = FamilyAction()
            selected = nil
            reviewed = nil
            checking = false
        }
    }

    struct ActionForm: View {
        @Bindable var editor: ActionEditor
        let model: InboxModel
        let directory: SavedInbox
        let close: () -> Void
        @Environment(\.scenePhase) private var phase

        var body: some View {
            NavigationStack {
                Form {
                    if let contact = model.selectedContact, directory.inbox === model {
                        Section {
                            Text(verbatim: contact.name).font(.headline)
                            Text(verbatim: contact.fingerprint).font(.caption.monospaced())
                        } header: {
                            Text(requestsText("Ask for approval from"))
                        }
                        if let reviewed = editor.reviewed {
                            TermsSection(terms: reviewed)
                            confirm(reviewed)
                        } else {
                            fields
                        }
                    }
                }
                .disabled(editor.signing || editor.checking)
                .navigationTitle(Text(requestsText("Propose an action")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Cancel")) { close() }.disabled(editor.signing)
                    }
                }
            }
            .privacyCover()
            .interactiveDismissDisabled(editor.signing)
            .onChange(of: phase, initial: true) { _, current in
                guard current == .background else { return }
                editor.clear()
                close()
            }
            .task(id: editor.checking) {
                guard editor.checking, let input = draft else { return }
                let terms = await directory.previewAction(input, in: model)
                guard !Task.isCancelled, directory.inbox === model else { return }
                editor.checking = false
                guard input == draft else { return }
                editor.reviewed = terms
                editor.invalid = terms == nil
            }
        }

        private var draft: ActionDraft? {
            switch editor.mode {
            case .actionApproval: .family(editor.action)
            case .deviceAdmission:
                editor.selected.map { .device(.admission, relationshipID: $0.id) }
            case .deviceRevocation:
                editor.selected.map { .device(.revocation, relationshipID: $0.id) }
            case .contactCheck, .claimConfirmation: nil
            }
        }

        @ViewBuilder private var fields: some View {
            Section {
                Picker(selection: $editor.mode) {
                    ForEach(
                        [ApprovalIntent.actionApproval, .deviceAdmission, .deviceRevocation],
                        id: \.self
                    ) { item in
                        Text(item.title).tag(item)
                    }
                } label: {
                    Text(requestsText("Request type"))
                }
                .pickerStyle(.inline)
                .onChange(of: editor.mode) { _, _ in
                    editor.invalid = false
                    editor.selected = nil
                }
            }
            if editor.mode == .actionApproval {
                family
            } else {
                devices
            }
            Section {
                if editor.invalid {
                    Text(requestsText("Check the name, place and UTC time. Try again."))
                }
                Button(requestsText("Review request")) {
                    editor.invalid = false
                    editor.checking = true
                }
                .disabled(draft == nil)
            }
        }

        private var family: some View {
            Section {
                Picker(selection: $editor.action.kind) {
                    Text(requestsText("Pick up a child")).tag(FamilyAction.Kind.collectChild)
                    Text(requestsText("Hand over keys")).tag(FamilyAction.Kind.handOverKeys)
                } label: {
                    Text(requestsText("I want to"))
                }
                .onChange(of: editor.action.kind) { _, _ in editor.action.subject = "" }
                field(editor.action.kind.subjectLabel, text: $editor.action.subject)
                field(requestsText("Place"), text: $editor.action.place)
                field(requestsText("Date and time (UTC)"), text: $editor.action.atUTC)
                    .keyboardType(.numbersAndPunctuation)
            } footer: {
                Text(requestsText("Enter UTC time in this format, for example 2027-01-31 19:30."))
            }
        }

        private func field(_ label: LocalizedStringResource, text: Binding<String>) -> some View {
            VStack(alignment: .leading) {
                Text(label)
                TextField("", text: text, axis: .vertical)
                    .sensitiveTextEntry()
                    .accessibilityLabel(Text(label))
                    .textFieldStyle(.roundedBorder)
            }
        }

        private var devices: some View {
            Section {
                ForEach(directory.snapshot?.contacts ?? []) { contact in
                    Button {
                        editor.selected = contact
                    } label: {
                        VStack(alignment: .leading) {
                            Text(verbatim: contact.name).font(.headline)
                            Text(verbatim: contact.fingerprint).font(.caption.monospaced())
                            if editor.selected == contact { Image(systemName: "checkmark") }
                        }
                    }
                    .accessibilityAddTraits(editor.selected == contact ? .isSelected : [])
                }
            } header: {
                Text(requestsText("Select the device in the proposal"))
            }
        }

        private func confirm(_ terms: ApprovalTerms) -> some View {
            Section {
                PromptCountLine(prompts: 2)
                Button(requestsText("Sign the request")) {
                    guard directory.inbox === model, editor.reviewed == terms, phase == .active,
                        !editor.signing
                    else { return }
                    editor.signing = true
                    Task {
                        await model.sendAction(terms, with: directory.session)
                        close()
                    }
                }
                Button(requestsText("Edit terms")) { editor.reviewed = nil }
            }
        }
    }
#endif
