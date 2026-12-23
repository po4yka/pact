// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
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
            try #require(model.pairing).close()
            #expect(model.pairing == nil)
            #expect(model.snapshot != nil)
            #expect(model.canSwitch)
        }

        @Test func closingAStartedPairingLocksAndSaysSo() async throws {
            let model = await openInbox()
            await model.update(.pair)
            let pairing = try #require(model.pairing)
            await pairing.start()
            try #require(pairing.inProgress)
            pairing.close()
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
