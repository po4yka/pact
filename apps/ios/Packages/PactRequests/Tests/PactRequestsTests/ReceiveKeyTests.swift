// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The screen that changes the receive key for one contact or for all contacts.
    @MainActor
    struct ReceiveKeyTests {
        private let paused = savedContact(1, "Trust iPhone")
        private let waiting = savedContact(2, "Key iPhone")
        private let ready = savedContact(3, "Ready iPhone")

        private func session() -> FakeJournalSession {
            let session = FakeJournalSession(contacts: [paused, waiting, ready], hasIdentity: true)
            session.state.withLock {
                $0.history = [
                    TrustHistory(
                        primaryID: "0000 0009",
                        primaryName: "Primary",
                        secondaryID: paused.fingerprint,
                        secondaryName: paused.name,
                        canManage: false,
                        revocationOnly: false,
                        localSecondary: false,
                        status: .missing,
                        version: 2,
                        events: []
                    )
                ]
            }
            return session
        }

        private func model(_ session: FakeJournalSession) async -> SavedInbox {
            let model = SavedInbox(session: session)
            await model.update(.list)
            return model
        }

        @Test(arguments: SnapshotVariant.all)
        func oneScreenChangesTheKeyForOneContactOrForAll(variant: SnapshotVariant) async {
            let progress = ReceiveGeneration(
                generation: 2,
                pending: [paused.id, waiting.id],
                overlap: true
            )
            let session = session()
            session.state.withLock { $0.keys = progress }
            let model = await model(session)
            assertScreen(
                NavigationStack { DeviceKeysPanel(model: model, progress: progress) },
                variant,
                named: "receive-key"
            )
        }

        @Test func aPausedContactCannotChangeTheKey() async throws {
            let session = session()
            let model = await model(session)
            #expect(model.trust.paused(paused))
            for contact in [paused, ready] {
                let window = windowWithoutScene(frame: CGRect(x: 0, y: 0, width: 440, height: 900))
                window.rootViewController = UIHostingController(
                    rootView: RotationPanel(model: model, contact: contact)
                )
                window.isHidden = false
                defer { window.isHidden = true }
                window.layoutIfNeeded()
                for _ in 0..<50 where session.state.withLock({ $0.rotations.isEmpty }) {
                    try await Task.sleep(for: .milliseconds(20))
                }
            }
            #expect(session.state.withLock { $0.rotations } == [ready.id])
        }
    }
#endif
