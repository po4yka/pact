// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import PactCoreFFI
import PactDesign
import SwiftUI

/// A service that verifies and signs requests to confirm a payment claim.
public protocol PaymentSession: RequestSession {
    /// Returns the terms as the responder will see them.
    func preview(_ draft: PaymentDraft) async throws(RequestFailure) -> PaymentClaimText
    /// Signs the reviewed input and returns its committed capsule.
    func requestPayment(_ draft: PaymentDraft) async throws(RequestFailure) -> Data
}

struct PaymentForm: View {
    let model: InboxModel
    let contact: String
    let session: any PaymentSession
    @State private var draft = PaymentDraft()
    @State private var preview: PaymentClaimText?
    @State private var checking = false
    @State private var invalid = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(requestsText("Ask \(contact) whether they requested this transfer."))
                }
                if let preview {
                    TermsSection(terms: .claimConfirmation(preview))
                    Section {
                        PromptCountLine(prompts: 2)
                        Button(requestsText("Sign the request")) {
                            checking = true
                            let reviewed = draft
                            Task {
                                await model.sendPayment(reviewed, with: session)
                                dismiss()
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
    }

    private var fields: some View {
        Section {
            TextField(text: $draft.amount) { Text(requestsText("Amount")) }
                .keyboardType(.decimalPad)
                .sensitiveTextEntry()
            TextField(text: $draft.currency) { Text(requestsText("Currency code")) }
                .textInputAutocapitalization(.characters)
                .sensitiveTextEntry()
            TextField(text: $draft.beneficiary) { Text(requestsText("Payee")) }
                .sensitiveTextEntry()
            TextField(text: $draft.account) { Text(requestsText("Account")) }
                .textInputAutocapitalization(.never)
                .sensitiveTextEntry()
            TextField(text: $draft.purpose, axis: .vertical) { Text(requestsText("Purpose")) }
                .sensitiveTextEntry()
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
                Task {
                    preview = try? await session.preview(draft)
                    invalid = preview == nil
                    checking = false
                }
            }
        }
    }
}
