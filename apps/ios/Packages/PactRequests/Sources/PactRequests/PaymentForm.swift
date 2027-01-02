// SPDX-License-Identifier: MPL-2.0

public import Foundation
import Observation
public import PactCoreFFI
import PactDesign
public import SwiftUI

/// A service that verifies and signs requests to confirm a payment claim.
public protocol PaymentSession: RequestSession {
    #if DEBUG
        /// Signs a 24-hour contact check or a payment with the reviewed input.
        func requestDeferred(_ payment: PaymentDraft?) async throws(RequestFailure) -> Data
    #endif
    /// Returns the terms as the responder will see them.
    func preview(_ draft: PaymentDraft) async throws(RequestFailure) -> PaymentClaimText
    /// Signs the reviewed input and returns its committed capsule.
    func requestPayment(_ draft: PaymentDraft) async throws(RequestFailure) -> Data
}

/// A local preview for builds where signing requests is unavailable.
public struct LocalPaymentPreview: View {
    @State private var editor: PaymentEditor?

    private let compact: Bool

    /// Use the short title in the navigation bar.
    public init(compact: Bool = true) { self.compact = compact }

    /// Shows the same input fields and terms as the signed request.
    public var body: some View {
        Button {
            editor = PaymentEditor()
        } label: {
            if compact {
                Text(requestsText("Draft"))
            } else {
                Label(requestsText("Preview a payment request"), systemImage: "square.and.pencil")
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(minHeight: 44)
            }
        }
        .accessibilityLabel(Text(requestsText("Preview a payment request")))
        .accessibilityIdentifier("requests.preview")
        .sheet(item: $editor) { editor in
            PaymentForm(editor: editor) { if self.editor === editor { self.editor = nil } }
        }
    }
}

/// Only the input that produced these terms can be signed.
struct ReviewedPayment {
    let input: PaymentDraft
    let terms: PaymentClaimText
    /// For a request for an opinion: who asks for the money.
    var requester: String?

    var approvalTerms: ApprovalTerms {
        guard let requester else { return .claimConfirmation(terms) }
        return .paymentOpinion(PaymentOpinionText(payment: terms, claimedRequester: requester))
    }

    func reviewedInput(for current: PaymentDraft) -> PaymentDraft? {
        current == input ? input : nil
    }
}

/// The state of one payment form. The presenting view owns it: the system builds the content of a
/// sheet again when the user opens an iPhone Duo, and that drops the `@State` of the form.
/// The state ends with the presentation, and ``clear()`` removes the input at background entry.
@Observable
final class PaymentEditor: Identifiable {
    /// True for a request for an opinion on a payment (ADR-053).
    let opinion: Bool
    var requester = ""
    var requesterInvalid = false
    /// Counts the refused requester texts, to move the accessibility focus again.
    var requesterRefusals = 0
    var draft = PaymentDraft()
    var preview: ReviewedPayment?
    var deferred = false
    var checking = false
    var checkingPreview = false
    var invalid = false
    var invalidField: PaymentField?
    var editing: PaymentField?

    init(opinion: Bool = false) { self.opinion = opinion }

    var claimedRequester: String { requester.trimmingCharacters(in: .whitespacesAndNewlines) }

    func clear() {
        editing = nil
        requester = ""
        requesterInvalid = false
        draft = PaymentDraft()
        preview = nil
        deferred = false
        checkingPreview = false
        invalid = false
        invalidField = nil
    }
}

struct PaymentForm: View {
    @Bindable var editor: PaymentEditor
    var model: InboxModel?
    var contact: String?
    var session: (any PaymentSession)?
    /// Previews and signs a request for an opinion.
    var directory: SavedInbox?
    /// Ends the presentation. The dismiss action of the environment does not work after the system
    /// built the sheet again, because a signature that continues belongs to the earlier view.
    let close: () -> Void
    @Environment(\.scenePhase) private var scenePhase
    @FocusState private var focusedField: PaymentField?
    @AccessibilityFocusState private var errorFocused: PaymentField?

    private var title: LocalizedStringResource {
        editor.opinion ? requestsText("Opinion on a payment") : requestsText("Payment request")
    }

    var body: some View {
        NavigationStack {
            ScrollViewReader { scroll in
                content
                    .disabled(editor.checking)
                    .onChange(of: focusedField) { _, field in
                        if !editor.checking { editor.editing = field }
                    }
                    .task(id: focusedField) {
                        guard let field = focusedField, !field.isAmount else {
                            return
                        }
                        try? await Task.sleep(for: .milliseconds(300))
                        guard !Task.isCancelled, scenePhase == .active else { return }
                        scroll.scrollTo(field, anchor: .center)
                    }
                    .task {
                        guard let field = editor.editing, editor.preview == nil,
                            !editor.checking, editor.invalidField == nil
                        else { return }
                        await Task.yield()
                        guard !Task.isCancelled, scenePhase == .active else { return }
                        focusedField = field
                    }
                    .task(id: editor.invalidField) {
                        guard let field = editor.invalidField else { return }
                        scroll.scrollTo(field.isAmount ? .amount : field, anchor: .center)
                        await Task.yield()
                        guard !Task.isCancelled, scenePhase == .active else { return }
                        focusedField = field
                        errorFocused = field
                    }
            }
            .readingPane()
            .keepsNavigationActionsVisible()
            .navigationTitle(Text(title))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(requestsText("Cancel")) { close() }.disabled(editor.checking)
                }
            }
        }
        .interactiveDismissDisabled(editor.checking)
        .privacyCover()
        .onChange(of: editor.draft) { _, _ in
            editor.draft.amount.removeAll(where: \.isNewline)
            editor.preview = nil
            editor.invalidField = nil
            editor.invalid = false
        }
        .onChange(of: editor.requester) { _, _ in
            editor.requester.removeAll(where: \.isNewline)
            editor.preview = nil
            editor.requesterInvalid = false
            editor.invalid = false
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            if phase == .background {
                editor.clear()
                close()
            }
        }
        .task(id: editor.checkingPreview) {
            guard editor.checkingPreview else { return }
            let input = editor.draft
            let requester = editor.claimedRequester
            let (field, result) = await check(input, requester: requester)
            guard !Task.isCancelled, editor.checkingPreview else { return }
            if editor.draft == input, editor.claimedRequester == requester {
                editor.preview = result
                editor.invalidField = field
                editor.invalid = result == nil && field == nil && !editor.requesterInvalid
            } else {
                editor.requesterInvalid = false
            }
            editor.checkingPreview = false
            editor.checking = false
        }
    }

    /// The form without the privacy cover, for the snapshot tests.
    var content: some View {
        Form {
            recipient
            if let preview = editor.preview, preview.input == editor.draft {
                reviewedTerms(preview)
            } else {
                fields
            }
        }
    }

    @ViewBuilder private func reviewedTerms(_ preview: ReviewedPayment) -> some View {
        TermsSection(terms: preview.approvalTerms)
        Section {
            if let model, let session {
                #if DEBUG
                    if model.selectedContact != nil {
                        Toggle(
                            requestsText("Allow 24 hours to reply"),
                            isOn: $editor.deferred
                        )
                        .accessibilityIdentifier("payment.deferred")
                        Text(
                            editor.deferred
                                ? replyWindowWarning
                                : requestsText("Live request, open for up to 5 minutes")
                        )
                    }
                #endif
                PromptCountLine(prompts: 2)
                if model.preparing { PreparingRequest() }
                Button(requestsText("Sign the request")) {
                    guard preview.reviewedInput(for: editor.draft) != nil else { return }
                    sign(preview, model: model, session: session)
                }
            }
            Button(requestsText("Edit terms")) { editor.preview = nil }
        }
    }

    private func sign(_ reviewed: ReviewedPayment, model: InboxModel, session: any PaymentSession) {
        editor.checking = true
        #if DEBUG
            if editor.opinion {
                guard let directory else { return editor.checking = false }
                signOpinion(reviewed, model: model, with: directory)
                return
            }
            if editor.deferred {
                Task {
                    await model.sendDeferred(reviewed)
                    close()
                }
                return
            }
        #endif
        Task {
            await model.sendPayment(reviewed, with: session)
            close()
        }
    }

    private var recipient: some View {
        Section {
            if let contact {
                Text(
                    editor.opinion
                        ? requestsText("Ask \(contact) for an opinion on this transfer.")
                        : requestsText("Ask \(contact) whether they requested this transfer.")
                )
                .font(.headline)
                if editor.opinion {
                    Text(requestsText("Ask a person who is not the one asking for money."))
                }
                if let saved = model?.selectedContact {
                    FingerprintBlock(fingerprint: saved.fingerprint, copyOwner: saved.name)
                }
            } else {
                Text(
                    requestsText(
                        "Local preview only. Use sample data. Pact cannot sign or send this draft."
                    )
                )
            }
        } footer: {
            DraftNote().foregroundStyle(.primary)
        }
    }

    @ViewBuilder private var fields: some View {
        Section {
            AmountLayout {
                field(.amount, requestsText("Amount"), text: $editor.draft.amount)
                    .keyboardType(.decimalPad)
                VStack { correction(.amount) }
                Color(.separator).accessibilityHidden(true)
                field(.currency, requestsText("Currency code"), text: $editor.draft.currency)
                    .textInputAutocapitalization(.characters)
                VStack { correction(.currency) }
                Group {
                    Text(verbatim: editor.draft.amount)
                    Text(verbatim: "WWW")
                }
                .font(PaymentField.amount.font)
                .monospacedDigit()
                .hidden()
            }
            .id(PaymentField.amount)
        } footer: {
            PaymentField.amount.hint.map(Text.init).foregroundStyle(.primary)
        }
        Section {
            row(.beneficiary, requestsText("Payee"), text: $editor.draft.beneficiary)
            row(.account, requestsText("Account"), text: $editor.draft.account)
                .textInputAutocapitalization(.never)
                .keyboardType(.asciiCapable)
        } footer: {
            PaymentField.account.hint.map(Text.init).foregroundStyle(.primary)
        }
        Section {
            row(.purpose, requestsText("Purpose"), text: $editor.draft.purpose)
        }
        #if DEBUG
            if editor.opinion { RequesterSection(editor: editor) }
        #endif
        Section {
            if editor.invalid {
                warning(requestsText("Pact could not check the payment details. Try again."))
            }
            Button {
                editor.editing = nil
                editor.draft.account.removeAll(where: \.isWhitespace)
                if editor.opinion, !(1...128).contains(editor.claimedRequester.utf8.count) {
                    editor.requesterInvalid = true
                    editor.requesterRefusals += 1
                    return
                }
                editor.requesterInvalid = false
                editor.checking = true
                editor.invalid = false
                editor.invalidField = nil
                editor.checkingPreview = true
            } label: {
                Text(requestsText("Review request")).frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
        }
    }

    private func row(
        _ key: PaymentField,
        _ title: LocalizedStringResource,
        text: Binding<String>
    ) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            field(key, title, text: text)
            correction(key)
        }
        .id(key)
    }

    /// A vertical field wraps a long value. A horizontal field hides its start.
    private func field(
        _ key: PaymentField,
        _ title: LocalizedStringResource,
        text: Binding<String>
    ) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.subheadline).accessibilityHidden(true)
            TextField("", text: text, axis: key == .currency ? .horizontal : .vertical)
                .accessibilityLabel(Text(title))
                .sensitiveTextEntry()
                .focused($focusedField, equals: key)
                .font(key.font)
                .monospacedDigit()
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
        }
    }

    @ViewBuilder private func correction(_ key: PaymentField) -> some View {
        if editor.invalidField == key {
            warning(key.correction)
                .accessibilityFocused($errorFocused, equals: key)
                .accessibilityIdentifier("payment.error.\(key)")
        }
    }

    private func warning(_ text: LocalizedStringResource) -> some View {
        Label {
            Text(text)
        } icon: {
            Image(systemName: "exclamationmark.triangle")
                .foregroundStyle(.primary)
                .accessibilityHidden(true)
        }
        .font(.subheadline)
    }
}

/// The background entry clears the form, so the user must know it before typing.
struct DraftNote: View {
    var body: some View {
        Text(requestsText("Pact clears this form when you leave the app."))
    }
}

struct PreparingRequest: View {
    var body: some View {
        ProgressView { Text(requestsText("Preparing the request")) }
            .accessibilityIdentifier("request.preparing")
    }
}

extension PaymentField {
    var isAmount: Bool { self == .amount || self == .currency }

    var font: Font { isAmount ? .largeTitle.weight(.semibold) : .body }

    var hint: LocalizedStringResource? {
        switch self {
        case .amount: requestsText("For example, 1200.50. Do not group thousands.")
        case .account: requestsText("Up to 34 Latin letters and digits. Pact removes spaces.")
        case .currency, .beneficiary, .purpose: nil
        }
    }

    var correction: LocalizedStringResource {
        switch self {
        case .amount:
            requestsText(
                "Enter a positive amount without spaces. Check the decimal places for this currency."
            )
        case .currency:
            requestsText("Enter a supported three-letter currency code in uppercase, such as GEL.")
        case .beneficiary:
            requestsText("Enter the payee’s name on one line. Remove any hidden formatting.")
        case .account:
            requestsText("Use 1 to 34 Latin letters and digits for the account.")
        case .purpose:
            requestsText("Enter the payment purpose on one line. Remove any hidden formatting.")
        }
    }
}
