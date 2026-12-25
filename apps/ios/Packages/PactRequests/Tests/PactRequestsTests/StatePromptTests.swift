// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactRequests

    /// The locked directory and the directory without a contact, in the two tabs.
    @MainActor
    struct StatePromptTests {
        private let session = FakeJournalSession()

        /// The image has no Lock button: iOS 27.0 draws the glyphs of a light navigation bar in a
        /// different color than the later versions.
        private func directory(_ model: SavedInbox, contactsTab: Bool = true) -> some View {
            SavedRequestsHost(
                model: model,
                scanner: PairingScanner { _ in EmptyView() },
                openSettings: {},
                showRequests: contactsTab ? {} : nil
            )
            .overlay(alignment: .topTrailing) {
                Color(uiColor: .systemGroupedBackground)
                    .frame(width: 80, height: 120)
                    .ignoresSafeArea()
            }
        }

        @Test(arguments: SnapshotVariant.all)
        func theLockedDirectory(variant: SnapshotVariant) {
            let model = SavedInbox(session: session)
            assertScreen(directory(model), variant, named: "locked")
        }

        @Test func theLockedRequests() {
            let model = SavedInbox(session: session)
            assertScreen(directory(model, contactsTab: false), .light, named: "locked-requests")
        }

        /// The user must see why the unlock failed and must be able to try again.
        @Test func aFailedUnlockKeepsTheTitleAndTheButton() async {
            session.state.withLock { $0.unlockFailure = .lockedOut }
            let model = SavedInbox(session: session)
            await model.update(.list)
            #expect(model.failure != nil)
            #expect(model.snapshot == nil)
            assertScreen(directory(model), .light, named: "locked-failure")
        }

        @Test func theNotesAboutAFileStay() {
            let model = SavedInbox(session: session)
            model.invitation = Data([1])
            model.fileWaiting = true
            model.invalidFile = true
            assertScreen(directory(model), .light, named: "locked-file")
        }

        @Test func theRightToLeftDirectory() async {
            let model = SavedInbox(session: session)
            await model.update(.list)
            assertScreen(
                directory(model).environment(\.layoutDirection, .rightToLeft),
                .light,
                named: "empty-rtl"
            )
        }

        @Test func anUnknownOutcomeOffersTheHistory() {
            let model = SavedInbox(session: session)
            model.lockForHistory(Data([1]))
            assertScreen(
                directory(model, contactsTab: false),
                .russianLight,
                named: "locked-history"
            )
        }

        @Test(arguments: SnapshotVariant.all)
        func theDirectoryWithoutAContact(variant: SnapshotVariant) async {
            let model = SavedInbox(session: session)
            await model.update(.list)
            assertScreen(directory(model), variant, named: "empty")
        }

        /// An update can remove the contacts and keep the identity of the device.
        @Test func theNoteAboutRemovedContactsStays() async {
            session.state.withLock { $0.hasIdentity = true }
            let model = SavedInbox(session: session)
            await model.update(.list)
            assertScreen(directory(model), .light, named: "empty-after-update")
        }
    }
#endif
