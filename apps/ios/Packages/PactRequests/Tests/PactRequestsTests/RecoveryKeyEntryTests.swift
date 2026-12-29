// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactDesign
    import SwiftUI
    import Testing

    @testable import PactRequests

    @MainActor
    struct RecoveryKeyEntryTests {
        private static let key = "9c41e07b5fd2a836b1704ec928f6d35a6e0d97c4f3b85a12d7a94c600e52b8f1"
        private static let rows = key.fingerprintRows

        private func draft(_ rows: String...) -> RecoveryKeyDraft {
            var draft = RecoveryKeyDraft()
            for (index, row) in rows.enumerated() { _ = draft.enter(row, in: index) }
            return draft
        }

        @Test(arguments: 0..<4)
        func aPastedKeyFillsAllRows(row: Int) {
            for text in [Self.key, " \(Self.key.fingerprintLines(of: 4))\r\n"] {
                var draft = draft("0a")
                _ = draft.enter(text, in: row)
                #expect(draft.rows == Self.rows && draft.key == Self.key && draft.canSubmit)
            }
        }

        @Test func aLongPartContinuesOnlyInEmptyRows() {
            var draft = RecoveryKeyDraft()
            #expect(draft.enter(Self.rows[0] + "b1", in: 0) == 0)
            #expect(draft.rows == [Self.rows[0], "b1", "", ""])
            #expect(draft.enter(Self.rows[0] + "7", in: 0) == 0)
            #expect(draft.rows[1] == "b1", "The entered rows stay")
            #expect(draft.issue(in: 0) == .rowTooLong)
        }

        @Test func aPasteAfterTypedCharactersGivesOnlyTheKey() {
            var draft = draft("9c41")
            _ = draft.enter("9c41" + Self.key, in: 0)
            #expect(draft.rows == Self.rows)
        }

        @Test func anInvalidRowDoesNotContinueInTheNextRow() {
            var draft = draft("9g41e07b5fd2a836")
            #expect(draft.enter("9g41e07b5fd2a836b", in: 0) == 0)
            #expect(draft.rows[1].isEmpty && draft.issue(in: 0) == .character(2))
        }

        @Test func aFullRowMovesTheEntryOnlyToAnEmptyRow() {
            var draft = draft(Self.rows[0], "b1", Self.rows[2])
            #expect(draft.enter("9c41", in: 0) == 0)
            #expect(draft.enter(Self.rows[0], in: 0) == 0, "Row 2 has characters")
            #expect(draft.enter(Self.rows[1], in: 1) == 3)
            #expect(draft.enter(Self.rows[3], in: 3) == 3)
            #expect(draft.canSubmit)
        }

        @Test(arguments: ["G", "A", "а", "٣", "-", "e\u{301}"])
        func anErrorHasItsRowAndPosition(character: String) {
            var draft = draft(Self.rows[0], Self.rows[1], "6e0d 9" + character, Self.rows[3])
            #expect(draft.issue(in: 2) == .character(6))
            #expect([0, 1, 3].allSatisfy { draft.issue(in: $0) == nil })
            _ = draft.enter("6e0d97c4f3b85a1" + character, in: 2)
            #expect(draft.key.count == 64 && !draft.canSubmit)
        }

        @Test func aKeyOfAnotherLengthIsRefused() {
            for text in [String(Self.key.dropLast()), Self.key + "f"] {
                var draft = RecoveryKeyDraft()
                _ = draft.enter(text, in: 0)
                #expect(!draft.canSubmit)
            }
            var draft = RecoveryKeyDraft()
            _ = draft.enter(Self.key + "f", in: 0)
            #expect(draft.issue(in: 3) == .keyTooLong)
        }

        @Test(arguments: SnapshotVariant.all)
        func theRowsWithAnError(variant: SnapshotVariant) {
            let draft = draft(Self.rows[0], Self.rows[1], "6e0d 9g")
            let screen = NavigationStack {
                List { RecoveryKeyEntry(draft: .constant(draft)) }
                    .navigationTitle(Text(requestsText("Restore archive")))
                    .navigationBarTitleDisplayMode(.inline)
            }
            .environment(\.scenePhase, .active)
            assertScreen(screen, variant, named: "recovery-key-entry")
        }

        @Test func voiceOverDoesNotReadTheKey() throws {
            let draft = draft(Self.rows[0], "b1g")
            let labels = try accessibilityLabels(
                of: List { RecoveryKeyEntry(draft: .constant(draft)) },
                height: 1300
            )
            #expect(!labels.contains("Row 1"), "Only the field has the name of the row")
            #expect(labels.contains("16 of 16 characters"))
            #expect(labels.contains { $0.hasPrefix("Row 2, character 3 is not valid.") })
            #expect(!labels.contains { $0.contains("9c41") || $0.contains("b1g") })
        }
    }
#endif
