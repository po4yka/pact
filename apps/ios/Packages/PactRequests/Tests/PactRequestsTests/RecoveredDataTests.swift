// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The data that a restored archive leaves on a phone with a new identity.
    @MainActor
    struct RecoveredDataTests {
        private let old = "2ABB36F1 76F54A93 9DFF487D 7F9D6AC1 52D0A354 A0CAD884 8B696DCE 99EE1186"
        private let new = "91C0D5E2 3B7A6F48 0D1E2C3B 4A596877 8695A4B3 C2D1E0FF 10213243 54657687"
        private let peer = "4F5E6D7C 8B9AA9B8 C7D6E5F4 03122130 4F5E6D7C 8B9AA9B8 C7D6E5F4 03122131"

        private func archived(replacement: Bool) -> ArchivedData {
            ArchivedData(
                replacement: replacement
                    ? ReplacementPlan(
                        sourceName: "Anna iPhone",
                        sourceID: old,
                        replacementID: new,
                        remainingIDs: [peer]
                    ) : nil,
                contacts: [
                    ArchivedContact(name: "Nino Beridze iPhone", fingerprint: peer, revoked: false)
                ],
                history: [],
                haptics: .enabled
            )
        }

        private func model(_ data: ArchivedData?) async -> SavedInbox {
            let session = FakeJournalSession(hasIdentity: true)
            if let data { session.state.withLock { $0.recovered = data } }
            let model = SavedInbox(session: session)
            await model.update(.list)
            return model
        }

        private func screen(_ data: ArchivedData) async -> some View {
            RecoveredData(model: await model(data), showRequests: nil, close: {}, data: data)
                .environment(\.scenePhase, .active)
        }

        @Test(arguments: SnapshotVariant.all)
        func theStepsToReplaceALostPhone(variant: SnapshotVariant) async {
            assertScreen(
                await screen(archived(replacement: true)),
                variant,
                named: "recovered-replacement"
            )
        }

        @Test func anArchiveWithoutTheOldDeviceCardOffersOnlyANewPairing() async throws {
            let labels = try accessibilityLabels(
                of: await screen(archived(replacement: false)),
                height: 1400
            )
            #expect(labels.contains("Pair with a contact"))
            #expect(!labels.contains("Check the old revocation file"))
            #expect(labels.contains("Delete recovered data"))
        }

        @Test func aPhoneWithNoRecoveredDataSaysSo() async throws {
            let empty = ArchivedData(replacement: nil, contacts: [], history: [], haptics: nil)
            let labels = try accessibilityLabels(of: await screen(empty), height: 900)
            #expect(labels.contains("No recovered data on this phone."))
            #expect(!labels.contains("Delete recovered data"))
        }
    }
#endif
