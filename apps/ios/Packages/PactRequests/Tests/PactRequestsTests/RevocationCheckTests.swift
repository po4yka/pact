// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The check of a signed revocation that a contact made for a lost phone.
    @MainActor
    struct RevocationCheckTests {
        private let target = RevocationPreview(
            event: Data([7]),
            relationship: Data([1]),
            name: "Peer iPhone",
            fingerprint: "0000 0001"
        )

        private let failed = RevocationProblem.notVerified(
            requestsText("Pact could not verify the signed revocation for a saved device.")
        )

        private func modelAndSession() async -> (SavedInbox, FakeJournalSession) {
            let session = FakeJournalSession(contacts: [savedContact(1)], hasIdentity: true)
            let model = SavedInbox(session: session)
            await model.update(.list)
            return (model, session)
        }

        private func screen(_ problem: RevocationProblem? = nil) async -> some View {
            RevocationCheck(model: await modelAndSession().0, close: {}, problem: problem)
                .environment(\.nearbyScanner, PairingScanner { _ in EmptyView() })
        }

        @Test(arguments: SnapshotVariant.all)
        func theWaysToGiveACode(variant: SnapshotVariant) async {
            assertScreen(await screen(), variant, named: "revocation-check")
        }

        @Test(arguments: SnapshotVariant.all)
        func aCodeOfAnUnknownDevice(variant: SnapshotVariant) async {
            assertScreen(await screen(failed), variant, named: "revocation-check-failed")
        }

        @Test func aFileThatDoesNotOpenIsNotTheFaultOfTheContact() async throws {
            let advice = "Ask your contact for the full code."
            func labels(_ problem: RevocationProblem) async throws -> [String] {
                try accessibilityLabels(of: await screen(problem), height: 1400)
            }
            #expect(try await labels(.notCode).contains(advice))
            let unreadable = try await labels(.unreadableFile)
            #expect(unreadable.contains("Could not open the Pact file."))
            #expect(!unreadable.contains(advice))
        }

        @Test func eachCheckGivesTheDeviceOrItsOwnProblem() async {
            let (model, session) = await modelAndSession()
            var result = await RevocationCheck.result(of: target.event, in: model)
            #expect(result == (nil, failed))
            result = await RevocationCheck.result(of: nil, in: model)
            #expect(result == (nil, .notCode))
            session.state.withLock { $0.preview = target }
            result = await RevocationCheck.result(of: target.event, in: model)
            #expect(result == (target, nil))
            #expect(model.failure == nil)
        }

        @Test func aFileWithOtherDataGivesNoEvent() {
            #expect(RevocationCheck.event(in: Data([0])) == nil)
        }
    }
#endif
