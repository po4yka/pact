// SPDX-License-Identifier: MPL-2.0

public import Foundation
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
    @State private var presented = false

    /// Creates the local action without an exchange.
    public init() {}

    /// Shows the same input fields and terms as the signed request.
    public var body: some View {
        Button(requestsText("Preview a payment request")) { presented = true }
            .accessibilityIdentifier("requests.preview")
            .sheet(isPresented: $presented) { PaymentForm() }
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

struct PaymentForm: View {
    var model: InboxModel?
    var contact: String?
    var session: (any PaymentSession)?
    @State private var draft = PaymentDraft()
    @State private var preview: ReviewedPayment?
    #if DEBUG
        @State private var deferred = false
    #endif
    @State private var checking = false
    @State private var checkingPreview = false
    @Environment(\.scenePhase) private var scenePhase
    @State private var invalid = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                recipient
                if let preview, preview.input == draft {
                    TermsSection(terms: .claimConfirmation(preview.terms))
                    Section {
                        if let model, let session {
                            #if DEBUG
                                if model.selectedContact != nil {
                                    Toggle(requestsText("Allow 24 hours to reply"), isOn: $deferred)
                                        .accessibilityIdentifier("payment.deferred")
                                    if deferred { Text(replyWindowWarning) }
                                }
                            #endif
                            PromptCountLine(prompts: 2)
                            Button(requestsText("Sign the request")) {
                                guard let reviewed = preview.reviewedInput(for: draft) else {
                                    return
                                }
                                sign(reviewed, model: model, session: session)
                            }
                        }
                        Button(requestsText("Edit terms")) { self.preview = nil }
                    }
                } else {
                    fields
                }
            }
            .disabled(checking)
            .navigationTitle(Text(requestsText("Payment request")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(requestsText("Cancel")) { dismiss() }.disabled(checking)
                }
            }
        }
        .interactiveDismissDisabled(checking)
        .privacyCover()
        .onChange(of: draft) { _, _ in preview = nil }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background {
                draft = PaymentDraft()
                preview = nil
                checkingPreview = false
                dismiss()
            }
        }
        .task(id: checkingPreview) {
            guard checkingPreview else { return }
            let input = draft
            let result: PaymentClaimText?
            if let session {
                result = try? await session.preview(input)
            } else {
                result = try? await input.localPreview()
            }
            guard !Task.isCancelled, checkingPreview else { return }
            if draft == input {
                preview = result.map { ReviewedPayment(input: input, terms: $0) }
                invalid = result == nil
            }
            checkingPreview = false
            checking = false
        }
    }

    private func sign(_ reviewed: PaymentDraft, model: InboxModel, session: any PaymentSession) {
        checking = true
        #if DEBUG
            if deferred {
                Task {
                    await model.sendDeferred(reviewed)
                    dismiss()
                }
                return
            }
        #endif
        Task {
            await model.sendPayment(reviewed, with: session)
            dismiss()
        }
    }

    private var recipient: some View {
        Section {
            if let contact {
                Text(requestsText("Ask \(contact) whether they requested this transfer."))
                if let saved = model?.selectedContact {
                    Text(verbatim: saved.fingerprint).font(.caption.monospaced())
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
            field(requestsText("Amount"), text: $draft.amount)
                .keyboardType(.decimalPad)
            field(requestsText("Currency code"), text: $draft.currency)
                .textInputAutocapitalization(.characters)
            field(requestsText("Payee"), text: $draft.beneficiary)
            field(requestsText("Account"), text: $draft.account)
                .textInputAutocapitalization(.never)
            field(requestsText("Purpose"), text: $draft.purpose, axis: .vertical)
            if invalid {
                Text(
                    requestsText(
                        "Check all fields. Use a currency code such as GEL and an account without spaces."
                    )
                )
            }
            Button(requestsText("Review request")) {
                checking = true
                invalid = false
                checkingPreview = true
            }
        }
    }

    private func field(
        _ title: LocalizedStringResource,
        text: Binding<String>,
        axis: Axis = .horizontal
    ) -> some View {
        LabeledContent {
            TextField("", text: text, axis: axis)
                .accessibilityLabel(Text(title))
                .multilineTextAlignment(.trailing)
                .sensitiveTextEntry()
        } label: {
            Text(title)
        }
    }
}
