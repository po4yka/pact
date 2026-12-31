// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI

/// The journal keeps the contact and its requests after a failure closes an exchange.
extension InboxModel {
    /// A parallel failure can have selected the contact again already.
    func recoverSelection() async -> Bool {
        if await session.hasContact() { return true }
        return await reselect()
    }

    /// Selects the same contact in the journal that the session reopened after a failure.
    func reselect() async -> Bool {
        guard let contact = selectedContact, let journal = session as? any JournalSession else {
            return false
        }
        let start = generation
        guard let snapshot = try? await journal.perform(.select(contact.id), reason: ""),
            start == generation, let selection = snapshot.selected,
            selection.contact.id == contact.id
        else { return false }
        restore(selection, records: snapshot.records)
        return true
    }

    /// Opens the kept review. A review of a contact that stored the biometric key is read again
    /// from the journal, because the reason of the key can change in Settings.
    func reopen(_ review: ApprovalReview) async {
        if review.biometricKey != .notUsed, session is any JournalSession {
            await reviewSaved()
        } else {
            openReview(review)
        }
    }

    /// A restored request has no capsule here. The journal keeps it and gives a fresh review.
    func reviewSaved() async {
        guard incoming != nil, let contact = selectedContact,
            let journal = session as? any JournalSession
        else {
            closeReview()
            return
        }
        await exclusive {
            let start = self.generation
            do {
                let snapshot = try await journal.perform(.select(contact.id), reason: "")
                guard start == self.generation else { return }
                guard let value = snapshot.selected, value.contact.id == contact.id else {
                    await self.fail(nil, .couldNotOpen)
                    return
                }
                self.restore(value, records: snapshot.records)
                if let review = value.review {
                    self.openReview(review)
                } else {
                    self.closeReview()
                    self.discardExpiredRequest()
                }
            } catch {
                guard start == self.generation else { return }
                await self.fail(error as? ApprovalError, .couldNotOpen)
            }
        }
    }
}
