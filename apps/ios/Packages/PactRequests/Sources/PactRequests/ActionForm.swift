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
        enum Field { case subject, place }
        var editing: Field?
        var action = FamilyAction()
        var date = ActionTime.nextHour(after: .now)
        var mode = ApprovalIntent.actionApproval
        var selected: SavedContact?
        var reviewed: ApprovalTerms?
        var checking = false
        var signing = false
        var invalid = false

        func clear() {
            editing = nil
            action = FamilyAction()
            date = ActionTime.nextHour(after: .now)
            selected = nil
            reviewed = nil
            checking = false
        }
    }

    struct ActionForm: View {
        @Bindable var editor: ActionEditor
        @FocusState private var focus: ActionEditor.Field?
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
                            Text(verbatim: contact.fingerprint.inValueOrder()).font(
                                .caption.monospaced()
                            )
                        } header: {
                            Text(requestsText("Ask for approval from"))
                        }
                        Section { DraftNote().font(.subheadline) }
                        if let reviewed = editor.reviewed {
                            TermsSection(terms: reviewed)
                            confirm(reviewed)
                        } else {
                            fields
                        }
                    }
                }
                .disabled(editor.signing || editor.checking)
                .onChange(of: focus) { _, field in editor.editing = field }
                .task {
                    guard let field = editor.editing, editor.reviewed == nil,
                        !editor.checking, !editor.signing, editor.mode == .actionApproval
                    else { return }
                    await Task.yield()
                    guard !Task.isCancelled, phase == .active else { return }
                    focus = field
                }
                .readingPane()
                .navigationTitle(Text(requestsText("Ask for approval")))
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
            case .actionApproval:
                .family(ActionTime.apply(editor.date, to: editor.action))
            case .deviceAdmission:
                editor.selected.map { .device(.admission, relationshipID: $0.id) }
            case .deviceRevocation:
                editor.selected.map { .device(.revocation, relationshipID: $0.id) }
            case .contactCheck, .claimConfirmation, .detailsConfirmation, .paymentOpinion: nil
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
                    editor.editing = nil
                }
            }
            if editor.mode == .actionApproval {
                family
            } else {
                devices
            }
            Section {
                if editor.invalid {
                    Text(directory.failure ?? requestsText("Check the name and place. Try again."))
                }
                Button(requestsText("Review request")) {
                    editor.invalid = false
                    editor.editing = nil
                    editor.checking = true
                }
                .disabled(draft == nil)
                if draft == nil { Text(requestsText("Select a device to continue.")) }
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
                field(.subject, editor.action.kind.subjectLabel, text: $editor.action.subject)
                field(.place, requestsText("Place"), text: $editor.action.place)
                DatePicker(selection: $editor.date) {
                    Text(requestsText("Date and time"))
                }
                .environment(\.calendar, Calendar(identifier: .gregorian))
                .accessibilityIdentifier("action.date")
            } footer: {
                Text(
                    requestsText(
                        "Use the time zone of this phone. The request also shows the time in UTC."
                    )
                )
            }
        }

        private func field(
            _ key: ActionEditor.Field,
            _ label: LocalizedStringResource,
            text: Binding<String>
        ) -> some View {
            VStack(alignment: .leading) {
                Text(label)
                TextField("", text: text, axis: .vertical)
                    .focused($focus, equals: key)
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
                            Text(verbatim: contact.fingerprint.inValueOrder()).font(
                                .caption.monospaced()
                            )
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
                if model.preparing { PreparingRequest() }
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
