// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI

extension InboxModel {
    /// Makes a contact check and opens the send screen.
    public func sendContactCheck() async {
        await sendRequest(terms: .contactCheck) { () throws(RequestFailure) in
            try await self.session.request()
        }
    }

    func sendPayment(_ reviewed: ReviewedPayment, with payments: any PaymentSession) async {
        await sendRequest(terms: .claimConfirmation(reviewed.terms)) {
            () throws(RequestFailure) in
            try await payments.requestPayment(reviewed.input)
        }
    }

    #if DEBUG
        func sendDeferred(_ payment: ReviewedPayment? = nil) async {
            guard let payments, selectedContact != nil else { return }
            let terms = payment.map { ApprovalTerms.claimConfirmation($0.terms) } ?? .contactCheck
            await sendRequest(terms: terms, freshness: .deferred) { () throws(RequestFailure) in
                try await payments.requestDeferred(payment?.input)
            }
        }

        /// Sends new details or a request for an opinion.
        func sendTerms(
            _ terms: ApprovalTerms,
            draft: ActionDraft,
            deferred: Bool,
            with journal: any JournalSession
        ) async {
            await sendRequest(terms: terms, freshness: deferred ? .deferred : .interactive) {
                () throws(RequestFailure) in
                try await journal.requestTerms(draft, deferred: deferred)
            }
        }

        func sendAction(_ terms: ApprovalTerms, with journal: any JournalSession) async {
            await sendRequest(terms: terms) { () throws(RequestFailure) in
                try await journal.requestAction(terms)
            }
        }
    #endif
}
