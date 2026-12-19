// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import PactCoreFFI
import PactDesign
public import SwiftUI

/// A service that verifies and signs requests to confirm a payment claim.
public protocol PaymentSession: RequestSession {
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

struct PaymentForm: View {
    var model: InboxModel?
    var contact: String?
    var session: (any PaymentSession)?
    @State private var draft = PaymentDraft()
    @State private var preview: PaymentClaimText?
    @State private var checking = false
    @State private var checkingPreview = false
    @Environment(\.scenePhase) private var scenePhase
    @State private var invalid = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if let contact {
                        Text(requestsText("Ask \(contact) whether they requested this transfer."))
                    } else {
                        Text(
                            requestsText(
                                "Local preview only. Use sample data. Pact cannot sign or send this draft."
                            )
                        )
                    }
                }
                if let preview {
                    TermsSection(terms: .claimConfirmation(preview))
                    Section {
                        if let model, let session {
                            PromptCountLine(prompts: 2)
                            Button(requestsText("Sign the request")) {
                                checking = true
                                let reviewed = draft
                                Task {
                                    await model.sendPayment(reviewed, with: session)
                                    dismiss()
                                }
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
            let result: PaymentClaimText?
            if let session {
                result = try? await session.preview(draft)
            } else {
                result = try? await draft.localPreview()
            }
            guard !Task.isCancelled, checkingPreview else { return }
            preview = result
            invalid = result == nil
            checkingPreview = false
            checking = false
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
