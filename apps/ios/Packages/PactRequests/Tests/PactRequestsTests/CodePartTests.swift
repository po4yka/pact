// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    @Suite struct CodePartTests {
        private let packet = Data([1, 2, 3])
        private let journal = FakeJournalSession()

        private func saved(_ outgoing: Data?) -> ResumedContact {
            ResumedContact(
                contact: savedContact(1),
                pending: true,
                outgoing: outgoing,
                review: nil,
                reply: nil
            )
        }

        private func model() -> InboxModel {
            let selection = saved(packet)
            journal.state.withLock { $0.selected = selection }
            let model = InboxModel(session: journal)
            model.restore(selection, records: [])
            model.send(.request)
            return model
        }

        @Test func aPartChecksThePacketWithoutAReadOfTheJournal() async {
            let model = model()
            #expect(await model.stillDelivers(.request, packet))
            #expect(journal.state.withLock { $0.handoffs } == 1)
            #expect(journal.state.withLock { $0.actions }.isEmpty)
        }

        @Test func aChangedPacketStopsTheCodeAndShowsTheExpiry() async {
            let model = model()
            let next = saved(nil)
            journal.state.withLock { $0.selected = next }
            #expect(await model.stillDelivers(.request, packet) == false)
            #expect(model.route == .inbox)
            #expect(model.message == .expired)
        }
    }
#endif
