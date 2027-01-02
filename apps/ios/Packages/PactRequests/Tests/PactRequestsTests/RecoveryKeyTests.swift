// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Testing

    @testable import PactRequests

    /// The recovery key of a new archive. The key shows only after the file is saved.
    @MainActor
    struct RecoveryKeyTests {
        private static let key = "9c41e07b5fd2a836b1704ec928f6d35a6e0d97c4f3b85a12d7a94c600e52b8f1"

        private func screen(marked: Int? = nil) -> some View {
            NavigationStack {
                List { RecoveryKeyRows(key: Self.key, stored: {}, marked: .constant(marked)) }
                    .navigationTitle(Text(requestsText("Recovery key")))
                    .navigationBarTitleDisplayMode(.inline)
            }
            .environment(\.scenePhase, .active)
        }

        @Test func aRebuiltPanelSharesOnlyItsOwnSessionUntilLockOrClose() {
            let session = ArchiveSession(restores: false)
            session.created.create(Self.key)
            session.created.finishSave(true)
            session.marked = 3
            let rebuilt = session
            #expect(rebuilt.created.visible == Self.key && rebuilt.marked == 3)
            #expect(!ArchiveSession(restores: false).created.exists)
            session.retire()
            #expect(!rebuilt.created.exists && rebuilt.marked == nil)
            let restore = ArchiveSession(restores: true)
            restore.file = Data([1])
            _ = restore.key.enter(Self.key, in: 0)
            #expect(restore.key.canSubmit)
            restore.retire()
            #expect(restore.file == nil && restore.key == RecoveryKeyDraft())
        }

        @Test func theKeyIsHiddenUntilTheFileIsSaved() {
            var created = NewArchiveKey()
            #expect(!created.exists && created.visible == nil)
            created.create(Self.key)
            #expect(created.exists && created.visible == nil)
            created.finishSave(true)
            #expect(created.exists && created.visible == Self.key)
        }

        @Test func aCanceledSaveDiscardsTheKey() {
            var created = NewArchiveKey()
            created.create(Self.key)
            created.finishSave(false)
            #expect(!created.exists && created.visible == nil)
            created.finishSave(true)
            #expect(created.visible == nil, "A late answer shows no key")
            created.create(Self.key)
            #expect(created.visible == nil, "Each archive needs its own save")
        }

        @Test(arguments: SnapshotVariant.all)
        func theKeyInFourRows(variant: SnapshotVariant) {
            assertScreen(screen(marked: 2), variant, named: "recovery-key")
        }

        @Test func voiceOverReadsTheRowsInOrder() throws {
            let labels = try accessibilityLabels(of: screen(), height: 1300)
            let rows = labels.filter { $0.hasPrefix("Row ") }
            #expect(rows == ["Row 1", "Row 2", "Row 3", "Row 4"])
        }
    }
#endif
