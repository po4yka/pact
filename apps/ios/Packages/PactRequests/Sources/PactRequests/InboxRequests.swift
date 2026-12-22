// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI

extension InboxModel {
    /// Makes a contact check and opens the send screen.
    public func sendContactCheck() async {
        await sendRequest(intent: .contactCheck) { () throws(RequestFailure) in
            try await self.session.request()
        }
    }

    func sendPayment(_ draft: PaymentDraft, with payments: any PaymentSession) async {
        await sendRequest(intent: .claimConfirmation) { () throws(RequestFailure) in
            try await payments.requestPayment(draft)
        }
    }

    #if DEBUG
        func sendDeferred(_ payment: PaymentDraft? = nil) async {
            guard let payments, selectedContact != nil else { return }
            let intent: ApprovalIntent = payment == nil ? .contactCheck : .claimConfirmation
            await sendRequest(intent: intent) { () throws(RequestFailure) in
                try await payments.requestDeferred(payment)
            }
        }

        func sendAction(_ terms: ApprovalTerms, with journal: any JournalSession) async {
            await sendRequest(intent: terms.intent) { () throws(RequestFailure) in
                try await journal.requestAction(terms)
            }
        }
    #endif
}
