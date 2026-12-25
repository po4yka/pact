// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactRequests

    /// The steps of the pairing that the user reads before a decision.
    @MainActor
    struct PairingStepSnapshotTests {
        private func screen(
            _ saved: PairingProgress?,
            contacts: [SavedContact] = [],
            _ prepare: (FakePairingSession, PairingModel) async -> Void = { _, _ in }
        ) async -> some View {
            let session = FakePairingSession()
            session.state.withLock { $0.saved = saved }
            let model = PairingModel(session: session, contacts: contacts) {}
            await model.resume()
            await prepare(session, model)
            return PairingFlowView(
                model: model,
                scanner: PairingScanner { _ in EmptyView() },
                onOpenSettings: {}
            )
        }

        @Test(arguments: SnapshotVariant.all)
        func theStartAsksWhoThePersonIs(variant: SnapshotVariant) async {
            let contacts = [savedContact(1, "Pixel of Anna"), savedContact(2, "iPhone of Boris")]
            let start = await screen(nil, contacts: contacts) { _, model in
                model.person.select(.newPhone)
                model.person.select(contacts[0])
            }
            assertScreen(start, variant, named: "pairing-person")
        }

        /// The keys are not checked, and the earlier phone of a contact will be blocked.
        @Test(arguments: SnapshotVariant.all)
        func theFirstConfirmationShowsAnUnverifiedName(variant: SnapshotVariant) async {
            let saved = FakePairingSession.progress(.review, replacing: "Pixel of Anna")
            assertScreen(await screen(saved), variant, named: "pairing-review")
        }

        @Test(arguments: SnapshotVariant.all)
        func aCancelledPromptShowsANotice(variant: SnapshotVariant) async {
            let view = await screen(FakePairingSession.progress(.finish)) { session, model in
                session.state.withLock { $0.failures = [.cancelled] }
                await model.confirm()
            }
            assertScreen(view, variant, named: "pairing-finish-cancelled")
        }

        @Test(arguments: SnapshotVariant.all)
        func aFailurePausesThePairing(variant: SnapshotVariant) async {
            let view = await screen(FakePairingSession.progress(.finish)) { session, model in
                session.state.withLock { $0.failures = [.failure] }
                await model.confirm()
            }
            assertScreen(view, variant, named: "pairing-paused")
        }
    }
#endif
