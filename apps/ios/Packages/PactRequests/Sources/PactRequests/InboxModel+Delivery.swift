// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI

extension InboxModel {
    /// The core checks the live deadline and the exact bytes before each handoff.
    func delivery(_ kind: SendKind) async -> Data? {
        guard route == .send(kind), !busy, let original = packetToSend(kind) else { return nil }
        guard let contact = selectedContact else { return original }
        guard let journal = session as? any JournalSession else { return nil }
        let start = generation
        busy = true
        defer { busy = false }
        do {
            let snapshot = try await journal.perform(.select(contact.id), reason: "")
            guard start == generation, route == .send(kind),
                let value = snapshot.selected, value.contact.id == contact.id
            else { return nil }
            let packet = kind == .request ? value.outgoing : value.reply
            guard packet == original else {
                journalChanged = true
                restore(value, records: snapshot.records, sent: outgoingDeadline?.freshness)
                route = .inbox
                message = .expired
                return nil
            }
            return original
        } catch {
            guard start == generation else { return nil }
            await fail(error as? ApprovalError, .couldNotOpen)
            return nil
        }
    }

    /// Checks the packet again between two code parts. The core reads only the live operation. A
    /// full read of the journal for each part would repeat every 250 ms. If the packet changed,
    /// `delivery` restores the state and sets the message.
    func stillDelivers(_ kind: SendKind, _ packet: Data) async -> Bool {
        if route == .send(kind), !busy, selectedContact != nil,
            let journal = session as? any JournalSession
        {
            let start = generation
            let saved = try? await journal.handoff()
            guard start == generation, route == .send(kind) else { return false }
            if saved == packet { return true }
        }
        return await delivery(kind) == packet
    }
}
