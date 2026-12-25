// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// What the locked directory says about a lock that the user did not ask for.
    @MainActor
    struct LockReasonTests {
        private func openInbox() async -> SavedInbox {
            let model = SavedInbox(
                session: FakeJournalSession(contacts: [savedContact(1)], hasIdentity: true)
            )
            await model.update(.list)
            return model
        }

        private func text(_ value: LocalizedStringResource?) -> String? {
            value.map { String(localized: $0) }
        }

        @Test(arguments: [
            (SavedInbox.LockReason.screenshot, "Pact locked because you took a screenshot."),
            (.background, "Pact locked because it was in the background for 5 minutes or more."),
            (.capture, "Pact locked because the screen was recorded or shared."),
        ])
        func anOpenDirectoryTellsWhyItLocked(
            reason: SavedInbox.LockReason,
            expected: String
        ) async {
            let model = await openInbox()
            model.lock(reason)
            #expect(model.snapshot == nil)
            #expect(text(model.failure) == expected)
        }

        @Test func aManualLockGivesNoReason() async {
            let model = await openInbox()
            model.lock()
            #expect(model.failure == nil)
        }

        @Test func aLockedDirectoryKeepsItsFirstReason() async {
            let model = await openInbox()
            model.lock(.background)
            model.lock(.screenshot)
            #expect(text(model.failure) == text(SavedInbox.LockReason.background.text))
        }

        @Test func aDirectoryThatWasNeverOpenGivesNoReason() {
            let model = SavedInbox(session: FakeJournalSession())
            model.lock(.screenshot)
            #expect(model.failure == nil)
        }

        @Test func closingThePairingBeforeItStartsKeepsTheDirectoryOpen() async throws {
            let model = await openInbox()
            await model.update(.pair)
            await (try #require(model.pairing)).close()
            #expect(model.pairing == nil)
            #expect(model.snapshot != nil)
            #expect(model.canSwitch)
        }

        /// Starts a pairing in the open directory of `session`.
        private func startedPairing(
            _ session: FakeJournalSession
        ) async throws -> (model: SavedInbox, pairing: PairingModel) {
            let model = SavedInbox(session: session)
            await model.update(.list)
            await model.update(.pair)
            let pairing = try #require(model.pairing)
            pairing.person.select(.unknown)
            await pairing.start()
            return (model, pairing)
        }

        @Test func closingAStartedPairingDropsItAndKeepsTheDirectoryOpen() async throws {
            let session = FakeJournalSession(contacts: [savedContact(1)], hasIdentity: true)
            let (model, pairing) = try await startedPairing(session)
            try #require(pairing.inProgress)
            await pairing.close()
            #expect(model.pairing == nil)
            #expect(model.snapshot != nil)
            #expect(model.failure == nil)
            #expect(session.pairing.state.withLock { $0.saved } == nil)
        }

        @Test func closingAStoppedPairingLocksAndSaysSo() async throws {
            let session = FakeJournalSession(contacts: [savedContact(1)], hasIdentity: true)
            session.pairing.state.withLock { $0.failures = [.outcomeUnknown] }
            let (model, pairing) = try await startedPairing(session)
            await pairing.close()
            #expect(model.snapshot == nil)
            #expect(text(model.failure) == "Pairing stopped. Unlock contacts to continue.")
        }

        @Test func aStoredChannelNameGetsItsLabelAndAWitnessStaysVerbatim() {
            #expect(text(remoteMethod("Telegram")) == "Telegram · Secret Chat")
            #expect(text(remoteMethod("Other")) == "Another private channel")
            #expect(text(remoteMethod("Mia · 0011 2233")) == "Mia · 0011 2233".isolatedWitness)
        }
    }
#endif
