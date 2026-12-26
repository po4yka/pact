// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The image has no navigation bar: iOS 27.0 draws its glyphs in a different color.
    @MainActor
    func directoryScreen(_ model: SavedInbox) -> some View {
        SavedRequestsHost(
            model: model,
            scanner: PairingScanner { _ in EmptyView() },
            openSettings: {},
            showRequests: {}
        )
        .overlay(alignment: .top) {
            Color(uiColor: .systemGroupedBackground)
                .frame(height: 120)
                .ignoresSafeArea()
        }
    }

    /// The cards of the contacts in the list, with the search and the access filter above them.
    @MainActor
    struct ContactCardTests {
        private func contact(_ id: UInt8, _ name: String) -> SavedContact {
            SavedContact(
                id: Data([id]),
                name: name,
                fingerprint:
                    "2ABB36F1 76F54A93 9DFF487D 7F9D6AC1 52D0A354 A0CAD884 8B696DCE 99EE118\(id)"
            )
        }

        private func record(_ id: UInt8, _ status: JournalRecord.Status) -> JournalRecord {
            JournalRecord(
                relationship: Data([id]),
                device: "Phone",
                fingerprint: "A",
                incoming: status == .reviewing,
                created: Date(timeIntervalSince1970: 100),
                status: status,
                intent: .contactCheck,
                extra: nil,
                payment: nil,
                remote: nil
            )
        }

        private func model() async -> SavedInbox {
            var named = contact(1, "Nino Beridze iPhone")
            named.localAlias = "Nino, work"
            var remote = contact(2, "Pixel of Boris")
            remote.remote = RemoteChat.signal.rawValue
            let session = FakeJournalSession(contacts: [named, remote], hasIdentity: true)
            session.state.withLock {
                $0.records = [record(1, .declined), record(2, .reviewing)]
            }
            let model = SavedInbox(session: session)
            await model.update(.list)
            return model
        }

        @Test func voiceOverReadsEachNameWithItsSource() throws {
            var named = contact(1, "Nino Beridze iPhone")
            named.localAlias = "Nino, work"
            let labels = try accessibilityLabels(
                of: ContactCard(contact: named, isNew: true) {},
                height: 600
            )
            #expect(
                labels.prefix(5) == [
                    "Nino, work", "Local name", "Nino Beridze iPhone",
                    "Device name (self-reported)", "New contact",
                ]
            )
        }

        @Test(arguments: SnapshotVariant.all)
        func theDirectoryWithContacts(variant: SnapshotVariant) async {
            assertScreen(directoryScreen(await model()), variant, named: "contact-cards")
        }
    }
#endif
