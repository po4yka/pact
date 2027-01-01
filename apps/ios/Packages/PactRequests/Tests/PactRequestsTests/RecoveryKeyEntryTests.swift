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
            for _ in 0..<2 {
                #expect(draft.enter(Self.rows[0] + "b1", in: 0) == 0, "SwiftUI sets it twice")
                #expect(draft.rows == [Self.rows[0], "b1", "", ""])
            }
            #expect(draft.enter(Self.rows[0] + "7", in: 0) == 0)
            #expect(draft.rows[1] == "b1", "The entered rows stay")
            #expect(draft.issue(in: 0) == .rowTooLong)
        }

        @Test func aPasteAfterTypedCharactersGivesOnlyTheKey() {
            for row in 0..<4 {
                var draft = RecoveryKeyDraft()
                _ = draft.enter("9c41", in: row)
                for _ in 0..<2 { _ = draft.enter("9c41" + Self.key, in: row) }
                #expect(draft.rows == Self.rows, "SwiftUI sets the text twice")
            }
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

        /// Types `text` after the characters of the field of `row`. SwiftUI sets each text twice.
        private func type(_ text: String, in row: Int, of draft: inout RecoveryKeyDraft) -> Int {
            var next = row
            for count in 1...text.count {
                let entry = draft.fields[row] + text.dropFirst(count - 1).prefix(1)
                for _ in 0..<2 { next = draft.enter(entry, in: row) }
            }
            return next
        }

        @Test(arguments: [0, 1, 4, 20])
        func charactersTypedBeforeTheFocusMovesStay(late: Int) {
            var draft = RecoveryKeyDraft()
            var rest = Self.key[...]
            var row = 0
            while !rest.isEmpty {
                let missing = RecoveryKeyDraft.rowLength - draft.rows[row].count
                let part = rest.prefix(missing + (row < 3 ? late : 0))
                rest = rest.dropFirst(part.count)
                row = type(String(part), in: row, of: &draft)
                #expect(draft.key == Self.key.prefix(Self.key.count - rest.count))
                #expect(draft.rows.indices.allSatisfy { draft.issue(in: $0) == nil })
            }
            #expect(draft.rows == Self.rows && draft.canSubmit)
        }

        /// The first characters of row 2 are in the field of row 1, and the others in its own field.
        private func draftWithLateCharacters(_ late: String, then own: String) -> RecoveryKeyDraft {
            var draft = RecoveryKeyDraft()
            _ = type(Self.rows[0] + late, in: 0, of: &draft)
            if !own.isEmpty { _ = type(own, in: 1, of: &draft) }
            #expect(draft.rows == [Self.rows[0], late + own, "", ""])
            return draft
        }

        /// The system clears a field at the first edit after the user returns to it.
        @Test func aCorrectionAfterFastTypingChangesOneRow() {
            for (late, own) in [("b", "1704"), ("b170", "4"), ("b", "")] {
                var draft = draftWithLateCharacters(late, then: own)
                _ = draft.enter("", in: 0)
                _ = type(Self.rows[0], in: 0, of: &draft)
                #expect(draft.rows == [Self.rows[0], late + own, "", ""])
            }
            var draft = draftWithLateCharacters("b", then: "1704")
            _ = draft.enter(Self.rows[0], in: 0)
            #expect(draft.rows == [Self.rows[0], "b1704", "", ""], "A pasted row")
            draft = draftWithLateCharacters(Self.rows[1], then: "")
            _ = type("6e", in: 2, of: &draft)
            _ = draft.enter("c", in: 1)
            #expect(draft.rows == [Self.rows[0], "c", "6e", ""])
        }

        @Test func aCorrectionCanRepeatTheCharacterOfTheNextRow() {
            var draft = draft(Self.rows[0], "b")
            _ = draft.enter("", in: 0)
            _ = type("9c41e07b", in: 0, of: &draft)
            #expect(draft.rows == ["9c41e07b", "b", "", ""])
        }

        @Test func aDeletionRemovesOneCharacterAndAClearedFieldClearsItsRow() {
            var draft = draftWithLateCharacters("b17", then: "0")
            _ = draft.enter("", in: 1)
            #expect(draft.rows[1] == "b17", "The user deleted one character")
            draft = draftWithLateCharacters("b17", then: "04")
            _ = draft.enter("", in: 1)
            #expect(draft.rows[1].isEmpty, "The system cleared the field")
        }

        @Test func aLateInvalidCharacterStaysInItsRow() {
            var draft = draft(Self.rows[0])
            _ = type("bG", in: 0, of: &draft)
            #expect(draft.issue(in: 0) == .character(18))
            #expect(draft.rows[1].isEmpty)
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
