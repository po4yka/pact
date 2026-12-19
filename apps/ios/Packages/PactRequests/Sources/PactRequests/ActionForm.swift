// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct ActionForm: View {
        let model: InboxModel
        let directory: SavedInbox
        @State private var action = FamilyAction()
        @State private var mode = ApprovalIntent.actionApproval
        @State private var selected: SavedContact?
        @State private var reviewed: ApprovalTerms?
        @State private var checking = false
        @State private var signing = false
        @State private var invalid = false
        @Environment(\.dismiss) private var dismiss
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
                        if let reviewed {
                            TermsSection(terms: reviewed)
                            confirm(reviewed)
                        } else {
                            fields
                        }
                    }
                }
                .disabled(signing || checking)
                .navigationTitle(Text(requestsText("Propose an action")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Cancel")) { dismiss() }.disabled(signing)
                    }
                }
            }
            .privacyCover()
            .interactiveDismissDisabled(signing)
            .onChange(of: phase) { _, current in
                guard current == .background else { return }
                action = FamilyAction()
                selected = nil
                reviewed = nil
                checking = false
                dismiss()
            }
            .task(id: checking) {
                guard checking, let input = draft else { return }
                let terms = try? await directory.session.previewAction(input)
                guard !Task.isCancelled, directory.inbox === model else { return }
                checking = false
                guard input == draft else { return }
                reviewed = terms
                invalid = terms == nil
            }
        }

        private var draft: ActionDraft? {
            switch mode {
            case .actionApproval: .family(action)
            case .deviceAdmission: selected.map { .device(.admission, relationshipID: $0.id) }
            case .deviceRevocation: selected.map { .device(.revocation, relationshipID: $0.id) }
            case .contactCheck, .claimConfirmation: nil
            }
        }

        @ViewBuilder private var fields: some View {
            Section {
                Picker(selection: $mode) {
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
                .onChange(of: mode) { _, _ in
                    invalid = false
                    selected = nil
                }
            }
            if mode == .actionApproval {
                family
            } else {
                devices
            }
            Section {
                if invalid {
                    Text(requestsText("Check the fields and the selected device. Try again."))
                }
                Button(requestsText("Review request")) {
                    invalid = false
                    checking = true
                }
                .disabled(draft == nil)
            }
        }

        private var family: some View {
            Section {
                Picker(selection: $action.kind) {
                    Text(requestsText("Pick up a child")).tag(FamilyAction.Kind.collectChild)
                    Text(requestsText("Hand over keys")).tag(FamilyAction.Kind.handOverKeys)
                } label: {
                    Text(requestsText("I want to"))
                }
                .onChange(of: action.kind) { _, _ in action.subject = "" }
                field(action.kind.subjectLabel, text: $action.subject)
                field(requestsText("Place"), text: $action.place)
                field(requestsText("Date and time (UTC)"), text: $action.atUTC)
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
                        selected = contact
                    } label: {
                        VStack(alignment: .leading) {
                            Text(verbatim: contact.name).font(.headline)
                            Text(verbatim: contact.fingerprint).font(.caption.monospaced())
                            if selected == contact { Image(systemName: "checkmark") }
                        }
                    }
                    .accessibilityAddTraits(selected == contact ? .isSelected : [])
                }
            } header: {
                Text(requestsText("Select the device in the proposal"))
            }
        }

        private func confirm(_ terms: ApprovalTerms) -> some View {
            Section {
                PromptCountLine(prompts: 2)
                Button(requestsText("Sign the request")) {
                    guard directory.inbox === model, reviewed == terms, phase == .active, !signing
                    else { return }
                    signing = true
                    Task {
                        await model.sendAction(terms, with: directory.session)
                        dismiss()
                    }
                }
                Button(requestsText("Edit terms")) { reviewed = nil }
            }
        }
    }
#endif
