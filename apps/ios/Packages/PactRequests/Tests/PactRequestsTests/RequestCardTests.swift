// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The cards of a saved contact, with the action that closes or removes the request.
    @MainActor
    struct RequestCardTests {
        private func screen(pending: Bool, review: Bool, now: Date = snapshotNow) async throws
            -> some View
        {
            let contact = savedContact(1, "Nino Beridze iPhone")
            let session = FakeJournalSession(contacts: [contact], hasIdentity: true)
            session.state.withLock {
                $0.packet = Data([1])
                $0.records = [
                    JournalRecord(
                        relationship: contact.id,
                        device: contact.name,
                        fingerprint: contact.fingerprint,
                        incoming: false,
                        created: snapshotNow,
                        status: .pending,
                        intent: .actionApproval,
                        extra: nil,
                        payment: nil
                    )
                ]
                $0.selected = ResumedContact(
                    contact: contact,
                    pending: pending,
                    outgoing: pending ? Data([1]) : nil,
                    review: review ? sampleReview(terms: .contactCheck) : nil,
                    reply: nil
                )
            }
            let model = SavedInbox(session: session)
            await model.update(.list)
            await model.update(.select(contact.id))
            let inbox = try #require(model.inbox)
            return InboxScreen(model: inbox, onEndSession: nil, directory: model, now: now)
        }

        @Test(arguments: [SnapshotVariant.light, .russianDark, .russianLargeText])
        func anOpenRequestCanCloseWithoutAnAnswer(variant: SnapshotVariant) async throws {
            let screen = try await screen(pending: false, review: true)
            assertScreen(NavigationStack { screen }, variant, named: "card-incoming")
        }

        @Test(arguments: [SnapshotVariant.light, .russianDark])
        func aSentRequestCanBeRemovedFromThisDevice(variant: SnapshotVariant) async throws {
            let screen = try await screen(pending: true, review: false)
            assertScreen(NavigationStack { screen }, variant, named: "card-outgoing")
        }

        /// An arrow points to the reader of the text, thus it turns with the layout direction.
        @Test func theDirectionTurnsWithTheLayout() {
            let cards = VStack(spacing: 24) {
                ForEach([RequestDirection.received, .sent, .answered], id: \.self) { direction in
                    RequestCard(direction: direction, headline: "Pact") {
                    } actions: {
                    }
                }
            }
            .padding()
            assertScreen(
                cards.environment(\.layoutDirection, .rightToLeft),
                .light,
                named: "card-directions-rtl"
            )
        }

        /// After the deadline nobody waits, but the user can still remove the request.
        @Test func anEndedRequestKeepsOnlyItsRemoval() async throws {
            func labels(_ now: Date) async throws -> [String] {
                let screen = try await screen(pending: true, review: false, now: now)
                return try accessibilityLabels(of: screen, height: 1400)
            }
            let open = try await labels(snapshotNow)
            #expect(open.contains("Waiting for an answer"), "\(open)")
            #expect(open.contains { $0.hasPrefix("Send this request. ") }, "\(open)")
            #expect(open.contains("Cancel request locally"), "\(open)")
            let ended = try await labels(snapshotNow.addingTimeInterval(301))
            #expect(!ended.contains("Waiting for an answer"), "\(ended)")
            #expect(!ended.contains { $0.hasPrefix("Send this request. ") }, "\(ended)")
            #expect(ended.contains("Cancel request locally"), "\(ended)")
        }
    }
#endif
