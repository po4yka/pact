// SPDX-License-Identifier: MPL-2.0

import Foundation
import Synchronization
import Testing

@testable import PactCoreFFI
@testable import PactRequests

/// The deadline that the inbox shows for a request of this device.
struct SentDeadlineTests {
    private let created = Date(timeIntervalSince1970: 1_800_000_000)

    private func record(_ intent: ApprovalIntent, created: Date? = nil) -> JournalRecord {
        JournalRecord(
            relationship: Data([1]),
            device: "Peer iPhone",
            fingerprint: "0000 0001",
            incoming: false,
            created: created ?? self.created,
            status: .pending,
            intent: intent,
            extra: nil,
            payment: nil
        )
    }

    @Test func aSentRequestKeepsItsWindowAfterARestore() throws {
        let deferred = try #require(
            SentDeadline(restored: record(.contactCheck), known: .deferred, now: created)
        )
        #expect(deferred.expiresAt == created.addingTimeInterval(86_400))
        let live = try #require(
            SentDeadline(restored: record(.contactCheck), known: .interactive, now: created)
        )
        #expect(live.expiresAt == created.addingTimeInterval(300))
    }

    @Test func theWindowStartsAtAWholeSecond() {
        let deadline = SentDeadline(
            created: created.addingTimeInterval(0.9),
            freshness: .interactive
        )
        #expect(deadline.expiresAt == created.addingTimeInterval(300))
    }

    @Test func anUnknownWindowShowsNoDeadlineUntilTheShortOneIsOver() {
        let record = record(.claimConfirmation)
        #expect(
            SentDeadline(restored: record, known: nil, now: created.addingTimeInterval(329)) == nil
        )
        #expect(
            SentDeadline(restored: record, known: nil, now: created.addingTimeInterval(331))?
                .freshness == .deferred
        )
    }

    #if DEBUG
        /// A later request to the same contact can be saved although its call failed.
        @Test func onlyTheSentPacketGetsTheWindowOfTheLastRequest() async throws {
            let contact = savedContact(1)
            let session = FakeJournalSession(contacts: [contact], hasIdentity: true)
            let packet = Data([1])
            func select(_ outgoing: Data?) {
                session.state.withLock {
                    $0.packet = packet
                    $0.records = outgoing == nil ? [] : [record(.contactCheck, created: .now)]
                    $0.selected = ResumedContact(
                        contact: contact,
                        pending: outgoing != nil,
                        outgoing: outgoing,
                        review: nil,
                        reply: nil
                    )
                }
            }
            let model = SavedInbox(session: session)
            select(nil)
            await model.update(.list)
            await model.update(.select(contact.id))
            let inbox = try #require(model.inbox)
            await inbox.sendDeferred()
            #expect(inbox.outgoingDeadline?.freshness == .deferred)
            inbox.back()
            select(packet)
            await model.update(.select(contact.id))
            #expect(model.inbox?.outgoingDeadline?.freshness == .deferred)
            select(Data([2]))
            await model.update(.select(contact.id))
            #expect(model.inbox?.outgoing == true)
            #expect(model.inbox?.outgoingDeadline == nil)
        }

        @Test func theWaitingNoteEndsWithTheFile() {
            let model = SavedInbox(session: FakeJournalSession())
            model.fileWaiting = true
            model.receive(bytes: nil)
            #expect(!model.fileWaiting)
            model.invitation = Data([1])
            model.fileWaiting = true
            model.invitation = nil
            #expect(!model.fileWaiting)
        }

        @Test func aProposalAlwaysHasTheShortWindow() {
            let deadline = SentDeadline(
                restored: record(.actionApproval),
                known: nil,
                now: created.addingTimeInterval(400)
            )
            #expect(deadline?.expiresAt == created.addingTimeInterval(300))
        }
    #endif
}
