// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactDesign
    import SwiftUI

    /// The recovery key that the user enters in the four rows of the written key.
    struct RecoveryKeyDraft: Equatable {
        static let rowLength = 16

        enum Issue: Equatable {
            /// The position in the row, from 1.
            case character(Int)
            case rowTooLong
            case keyTooLong
        }

        private(set) var rows = Array(repeating: "", count: 4)

        var key: String { rows.joined() }
        var canSubmit: Bool {
            rows.indices.allSatisfy { rows[$0].count == Self.rowLength && issue(in: $0) == nil }
        }

        func issue(in row: Int) -> Issue? {
            if let position = Self.invalid(rows[row]) { return .character(position) }
            guard rows[row].count > Self.rowLength else { return nil }
            return key.count > rows.count * Self.rowLength ? .keyTooLong : .rowTooLong
        }

        private static func invalid(_ text: some StringProtocol) -> Int? {
            text.enumerated().first { !"0123456789abcdef".contains($0.element) }.map {
                $0.offset + 1
            }
        }

        /// Stores the text without spaces. A pasted key fills all rows, also after typed characters.
        /// A long part continues in the next rows only if they are empty and its first row is
        /// valid. Returns the row that the user enters next.
        mutating func enter(_ text: String, in row: Int) -> Int {
            let length = rows.count * Self.rowLength
            var entry = text.filter { !$0.isWhitespace }
            if entry.count == rows[row].count + length, entry.hasPrefix(rows[row]) {
                entry.removeFirst(rows[row].count)
            }
            let isWholeKey = entry.count >= length
            let continues =
                Self.invalid(entry.prefix(Self.rowLength)) == nil
                && rows[(row + 1)...].allSatisfy(\.isEmpty)
            guard entry.count > Self.rowLength, isWholeKey || continues else {
                rows[row] = entry
                return next(after: row)
            }
            var rest = entry[...]
            for index in (isWholeKey ? 0 : row)..<rows.count {
                let part = index == rows.count - 1 ? rest : rest.prefix(Self.rowLength)
                rows[index] = String(part)
                rest = rest.dropFirst(part.count)
            }
            return next(after: row)
        }

        /// Only an empty row, because the system clears a hidden field that gets new characters.
        private func next(after row: Int) -> Int {
            guard rows[row].count == Self.rowLength, issue(in: row) == nil,
                let next = rows[row...].firstIndex(where: { $0.count < Self.rowLength }),
                rows[next].isEmpty
            else { return row }
            return next
        }
    }

    /// Four hidden rows. A correction changes one row, because the system clears a hidden field when
    /// the user starts to edit it again.
    struct RecoveryKeyEntry: View {
        @Binding var draft: RecoveryKeyDraft
        @FocusState private var focused: Int?

        var body: some View {
            Section {
                ForEach(draft.rows.indices, id: \.self) { row($0) }
            } header: {
                Text(requestsText("Recovery key"))
            } footer: {
                VStack(alignment: .leading, spacing: 4) {
                    Text(requestsText("\(draft.key.count) of 64 characters"))
                        .monospacedDigit()
                        .accessibilityIdentifier("archive.key.count")
                    Text(
                        requestsText(
                            "Enter the 64 characters. Use 0–9 and lowercase a–f. You can include spaces."
                        )
                    )
                    Text(requestsText("Do not enter the row numbers."))
                }
                .foregroundStyle(Color(uiColor: .label))
            }
        }

        private func row(_ index: Int) -> some View {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 8) {
                    RowNumber(number: index + 1, marked: focused == index)
                        .accessibilityHidden(true)
                    field(index)
                    Text(verbatim: "\(draft.rows[index].count)/\(RecoveryKeyDraft.rowLength)")
                        .font(.subheadline)
                        .monospacedDigit()
                        .fixedSize()
                        .accessibilityLabel(
                            Text(requestsText("\(draft.rows[index].count) of 16 characters"))
                        )
                }
                .frame(minHeight: 44)
                .contentShape(.rect)
                .onTapGesture { focused = index }
                if let issue = draft.issue(in: index) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Image(systemName: "exclamationmark.circle")
                            .accessibilityHidden(true)
                        Text(message(issue, row: index + 1))
                    }
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("archive.key.error")
                }
            }
        }

        private func field(_ index: Int) -> some View {
            SecureField(text: text(index), prompt: Text(verbatim: "")) {
                Text(requestsText("Row \(index + 1)"))
            }
            .textInputAutocapitalization(.never)
            // Without this type iOS offers a strong password and saves it in Passwords.
            .textContentType(.oneTimeCode)
            .sensitiveTextEntry()
            .focused($focused, equals: index)
            .keyboardType(.asciiCapable)
            .privacySensitive()
            .accessibilityLabel(Text(requestsText("Row \(index + 1)")))
            .accessibilityIdentifier("archive.key.entry.\(index + 1)")
        }

        private func text(_ index: Int) -> Binding<String> {
            Binding {
                draft.rows[index]
            } set: { entry in
                let old = draft.rows.indices.map { draft.issue(in: $0) }
                let next = draft.enter(entry, in: index)
                if focused == index, next != index { focused = next }
                for row in draft.rows.indices {
                    guard let issue = draft.issue(in: row), issue != old[row] else { continue }
                    AccessibilityNotification.Announcement(
                        String(localized: message(issue, row: row + 1))
                    ).post()
                    break
                }
            }
        }

        private func message(_ issue: RecoveryKeyDraft.Issue, row: Int) -> LocalizedStringResource {
            switch issue {
            case .character(let position):
                requestsText(
                    "Row \(row), character \(position) is not valid. Use only 0–9 and lowercase a–f."
                )
            case .rowTooLong:
                requestsText("Row \(row) is too long. Each row has 16 characters.")
            case .keyTooLong:
                requestsText("The key is too long. Enter exactly 64 characters.")
            }
        }
    }
#endif
