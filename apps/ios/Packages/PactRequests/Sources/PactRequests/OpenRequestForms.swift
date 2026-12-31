// SPDX-License-Identifier: MPL-2.0

import Observation
import PactCoreFFI
import PactDesign
import SwiftUI

#if DEBUG
    /// The state of the form for new details (ADR-053). The presenting view
    /// owns it, as for ``PaymentEditor``.
    @Observable
    final class DetailsEditor: Identifiable {
        var phone = true
        var value = ""
        var reviewed: ApprovalTerms?
        var deferred = false
        var checking = false
        var signing = false
        var invalid = false
        /// Counts the refused checks. Each one moves the accessibility focus to the error.
        var refusals = 0

        var draft: ActionDraft {
            let value = value.filter { !$0.isWhitespace }
            return .details(phone ? .phoneNumber(value) : .bankAccount(value))
        }

        func clear() {
            value = ""
            reviewed = nil
            deferred = false
            checking = false
        }
    }

    struct DetailsForm: View {
        @Bindable var editor: DetailsEditor
        let model: InboxModel
        let directory: SavedInbox
        let contact: String
        let close: () -> Void
        @Environment(\.scenePhase) private var phase
        @AccessibilityFocusState private var errorFocused: Bool

        var body: some View {
            NavigationStack {
                Form {
                    Section {
                        Text(
                            requestsText("Ask \(contact) whether this number or account is theirs.")
                        )
                        .font(.headline)
                        if let saved = model.selectedContact {
                            FingerprintBlock(fingerprint: saved.fingerprint, copyOwner: saved.name)
                        }
                    } footer: {
                        DraftNote().foregroundStyle(.primary)
                    }
                    if let reviewed = editor.reviewed {
                        TermsSection(terms: reviewed)
                        confirm(reviewed)
                    } else {
                        fields
                    }
                }
                .disabled(editor.signing || editor.checking)
                .navigationTitle(Text(requestsText("Number or account check")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Cancel")) { close() }.disabled(editor.signing)
                    }
                }
            }
            .privacyCover()
            .interactiveDismissDisabled(editor.signing)
            .onChange(of: editor.draft) { _, _ in
                editor.reviewed = nil
                editor.invalid = false
            }
            .onChange(of: phase, initial: true) { _, current in
                guard current == .background else { return }
                editor.clear()
                close()
            }
            .task(id: editor.checking) {
                guard editor.checking else { return }
                let input = editor.draft
                let terms = await directory.previewAction(input, in: model)
                guard !Task.isCancelled, directory.inbox === model else { return }
                editor.checking = false
                guard input == editor.draft else { return }
                editor.reviewed = terms
                editor.invalid = terms == nil
                if terms == nil { editor.refusals += 1 }
            }
            .onChange(of: editor.refusals) { errorFocused = true }
        }

        @ViewBuilder private var fields: some View {
            Section {
                Picker(selection: $editor.phone) {
                    Text(requestsText("Phone number")).tag(true)
                    Text(requestsText("Bank account")).tag(false)
                } label: {
                    Text(requestsText("Number or account check"))
                }
                .pickerStyle(.inline)
                .labelsHidden()
            }
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    let title =
                        editor.phone ? requestsText("Phone number") : requestsText("Bank account")
                    Text(title).font(.subheadline).accessibilityHidden(true)
                    TextField("", text: $editor.value, axis: .vertical)
                        .accessibilityLabel(Text(title))
                        .accessibilityIdentifier("details.value")
                        .sensitiveTextEntry()
                        .textInputAutocapitalization(.never)
                        .keyboardType(editor.phone ? .phonePad : .asciiCapable)
                        .monospacedDigit()
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                }
            } footer: {
                Text(
                    editor.phone
                        ? requestsText("Start with + and the country code. Pact removes spaces.")
                        : requestsText("Up to 34 Latin letters and digits. Pact removes spaces.")
                )
                .foregroundStyle(.primary)
            }
            Section {
                Text(requestsText("An approval changes no contact and saves no number or account."))
                if editor.invalid {
                    Label {
                        Text(requestsText("Check this value and try again."))
                    } icon: {
                        Image(systemName: "exclamationmark.triangle").accessibilityHidden(true)
                    }
                    .accessibilityIdentifier("details.error")
                    .accessibilityFocused($errorFocused)
                }
                Button(requestsText("Review request")) { editor.checking = true }
                    .accessibilityIdentifier("details.review")
            }
        }

        private func confirm(_ terms: ApprovalTerms) -> some View {
            Section {
                Toggle(requestsText("Allow 24 hours to reply"), isOn: $editor.deferred)
                    .accessibilityIdentifier("details.deferred")
                Text(
                    editor.deferred
                        ? replyWindowWarning
                        : requestsText("Live request, open for up to 5 minutes")
                )
                PromptCountLine(prompts: 2)
                if model.preparing { PreparingRequest() }
                Button(requestsText("Sign the request")) {
                    guard directory.inbox === model, editor.reviewed == terms, phase == .active,
                        !editor.signing
                    else { return }
                    editor.signing = true
                    let draft = editor.draft
                    let deferred = editor.deferred
                    Task {
                        await model.sendTerms(
                            terms,
                            draft: draft,
                            deferred: deferred,
                            with: directory.session
                        )
                        close()
                    }
                }
                .accessibilityIdentifier("details.sign")
                Button(requestsText("Edit terms")) { editor.reviewed = nil }
            }
        }
    }

    /// Who asks for the money, in the words of the user.
    struct RequesterSection: View {
        @Bindable var editor: PaymentEditor
        @AccessibilityFocusState private var errorFocused: Bool

        var body: some View {
            Section {
                VStack(alignment: .leading, spacing: 4) {
                    Text(requestsText("Who asks for the money"))
                        .font(.subheadline)
                        .accessibilityHidden(true)
                    TextField("", text: $editor.requester, axis: .vertical)
                        .accessibilityLabel(Text(requestsText("Who asks for the money")))
                        .accessibilityIdentifier("opinion.requester")
                        .sensitiveTextEntry()
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                    if editor.requesterInvalid {
                        Label {
                            Text(requestsText("Check this value and try again."))
                        } icon: {
                            Image(systemName: "exclamationmark.triangle").accessibilityHidden(true)
                        }
                        .font(.subheadline)
                        .accessibilityFocused($errorFocused)
                    }
                }
                .onChange(of: editor.requesterRefusals) { errorFocused = true }
            } footer: {
                Text(requestsText("Write it in your own words. Pact cannot check it."))
                    .foregroundStyle(.primary)
            }
        }
    }

    extension PaymentForm {
        func signOpinion(
            _ reviewed: ReviewedPayment,
            model: InboxModel,
            with directory: SavedInbox
        ) {
            let requester = editor.claimedRequester
            let deferred = editor.deferred
            Task {
                await model.sendTerms(
                    reviewed.approvalTerms,
                    draft: .opinion(reviewed.input, claimedRequester: requester),
                    deferred: deferred,
                    with: directory.session
                )
                close()
            }
        }
    }
#endif
