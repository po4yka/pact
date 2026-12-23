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

    func reviewedInput(for current: PaymentDraft) -> PaymentDraft? {
        current == input ? input : nil
    }
}

/// The state of one payment form. The presenting view owns it: the system builds the content of a
/// sheet again when the user opens an iPhone Duo, and that drops the `@State` of the form.
/// The state ends with the presentation, and ``clear()`` removes the input at background entry.
@Observable
final class PaymentEditor: Identifiable {
    var draft = PaymentDraft()
    var preview: ReviewedPayment?
    var deferred = false
    var checking = false
    var checkingPreview = false
    var invalid = false
    var invalidField: PaymentField?
    var editing: PaymentField?

    func clear() {
        editing = nil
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
    /// Ends the presentation. The dismiss action of the environment does not work after the system
    /// built the sheet again, because a signature that continues belongs to the earlier view.
    let close: () -> Void
    @Environment(\.scenePhase) private var scenePhase
    @FocusState private var focusedField: PaymentField?
    @AccessibilityFocusState private var errorFocused: PaymentField?

    var body: some View {
        NavigationStack {
            ScrollViewReader { scroll in
                content
                    .disabled(editor.checking)
                    .onChange(of: focusedField) { _, field in
                        if !editor.checking { editor.editing = field }
                    }
                    .task(id: focusedField) {
                        guard let field = focusedField, field != .amount, field != .currency else {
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
                        scroll.scrollTo(field, anchor: .center)
                        await Task.yield()
                        guard !Task.isCancelled, scenePhase == .active else { return }
                        focusedField = field
                        errorFocused = field
                    }
            }
            .navigationTitle(Text(requestsText("Payment request")))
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
            editor.preview = nil
            editor.invalidField = nil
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
            let field = try? await input.invalidField()
            guard !Task.isCancelled, editor.checkingPreview else { return }
            let result: PaymentClaimText?
            if field != nil {
                result = nil
            } else if let session {
                result = try? await session.preview(input)
            } else {
                result = try? await input.localPreview()
            }
            guard !Task.isCancelled, editor.checkingPreview else { return }
            if editor.draft == input {
                editor.preview = result.map { ReviewedPayment(input: input, terms: $0) }
                editor.invalidField = field
                editor.invalid = result == nil && field == nil
            }
            editor.checkingPreview = false
            editor.checking = false
        }
    }

    private var content: some View {
        Form {
            recipient
            DraftNote()
            if let preview = editor.preview, preview.input == editor.draft {
                reviewedTerms(preview)
            } else {
                fields
            }
        }
    }

    @ViewBuilder private func reviewedTerms(_ preview: ReviewedPayment) -> some View {
        TermsSection(terms: .claimConfirmation(preview.terms))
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
                Text(requestsText("Ask \(contact) whether they requested this transfer."))
                if let saved = model?.selectedContact {
                    Text(verbatim: saved.fingerprint.inValueOrder()).font(.caption.monospaced())
                }
            } else {
                Text(
                    requestsText(
                        "Local preview only. Use sample data. Pact cannot sign or send this draft."
                    )
                )
            }
        }
    }

    private var fields: some View {
        Section {
            field(.amount, requestsText("Amount"), text: $editor.draft.amount)
                .keyboardType(.decimalPad)
            field(.currency, requestsText("Currency code"), text: $editor.draft.currency)
                .textInputAutocapitalization(.characters)
            field(.beneficiary, requestsText("Payee"), text: $editor.draft.beneficiary)
            field(.account, requestsText("Account"), text: $editor.draft.account)
                .textInputAutocapitalization(.never)
                .keyboardType(.asciiCapable)
            field(.purpose, requestsText("Purpose"), text: $editor.draft.purpose)
            if editor.invalid {
                Text(
                    requestsText(
                        "Pact could not check the payment details. Try again."
                    )
                )
            }
            Button(requestsText("Review request")) {
                editor.editing = nil
                editor.draft.account.removeAll(where: \.isWhitespace)
                editor.checking = true
                editor.invalid = false
                editor.invalidField = nil
                editor.checkingPreview = true
            }
        }
    }

    @ViewBuilder private func field(
        _ field: PaymentField,
        _ title: LocalizedStringResource,
        text: Binding<String>
    ) -> some View {
        let wide = field == .account || field == .beneficiary || field == .purpose
        let input = TextField("", text: text, axis: wide ? .vertical : .horizontal)
            .accessibilityLabel(Text(title))
            .sensitiveTextEntry()
            .focused($focusedField, equals: field)
        Group {
            if wide {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.subheadline).accessibilityHidden(true)
                    input
                        .monospacedDigit()
                        .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                }
            } else {
                LabeledContent {
                    input.multilineTextAlignment(.trailing)
                } label: {
                    Text(title)
                }
            }
        }
        .id(field)
        if editor.invalidField == field {
            Text(field.correction)
                .accessibilityFocused($errorFocused, equals: field)
                .accessibilityIdentifier("payment.error.\(field)")
        } else if let hint = field.hint {
            Text(hint).font(.subheadline)
        }
    }
}

/// The background entry clears the form, so the user must know it before typing.
struct DraftNote: View {
    var body: some View {
        Section {
            Text(requestsText("Pact clears this form when you leave the app."))
                .font(.subheadline)
        }
    }
}

struct PreparingRequest: View {
    var body: some View {
        ProgressView { Text(requestsText("Preparing the request")) }
            .accessibilityIdentifier("request.preparing")
    }
}

extension PaymentField {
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
