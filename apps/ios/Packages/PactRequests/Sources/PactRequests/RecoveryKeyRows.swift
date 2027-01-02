// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactDesign
    import SwiftUI

    /// The recovery key of a new archive. Nobody can open the archive without the key, so the key
    /// stays hidden until the system saves the file. A canceled or failed save discards both.
    struct NewArchiveKey {
        private var key: String?
        private var saved = false

        /// The key, only after the file is saved.
        var visible: String? { saved ? key : nil }
        /// True from the creation of the archive until the user confirms or discards the key.
        var exists: Bool { key != nil }

        mutating func create(_ key: String) { self = NewArchiveKey(key: key) }

        mutating func finishSave(_ success: Bool) {
            if success { saved = key != nil } else { self = NewArchiveKey() }
        }
    }

    /// The recovery key in four numbered rows that the user writes down. The user cannot select or
    /// copy the key, because other applications can read the clipboard.
    struct RecoveryKeyRows: View {
        let key: String
        let stored: () -> Void
        /// The number of the row where the user writes. It is only a memory aid.
        @Binding var marked: Int?

        var body: some View {
            Section {
                RevocationNote(
                    symbol: "checkmark",
                    title: requestsText("File saved"),
                    text: requestsText("Store the key separately from the file.")
                )
                .listRowBackground(Color.clear)
            }
            Section {
                ForEach(Array(key.fingerprintRows.enumerated()), id: \.offset) { index, code in
                    row(index + 1, code: code)
                }
            } footer: {
                Text(
                    requestsText(
                        "Write down the four rows. The numbers show their order. Do not enter the numbers when you restore. Tap a row to mark your place."
                    )
                )
                .foregroundStyle(Color(uiColor: .label))
            }
            Section {
                RevocationNote(
                    symbol: "square.and.pencil",
                    title: requestsText("Pact cannot show this key again"),
                    text: requestsText(
                        "Nobody can open the archive without this key. If Pact locks before you store the key, create a new archive."
                    )
                )
                .listRowBackground(Color.clear)
            }
            Section {
                Button {
                    stored()
                } label: {
                    Text(requestsText("I stored the key"))
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
                .tint(Color(uiColor: .label))
                .accessibilityIdentifier("archive.key.stored")
            }
        }

        private func row(_ number: Int, code: String) -> some View {
            Button {
                marked = marked == number ? nil : number
            } label: {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) {
                        RowNumber(number: number, marked: marked == number)
                        text(number, code: code, groups: 4)
                        Spacer(minLength: 0)
                    }
                    stacked(number, code: code, groups: 4)
                    stacked(number, code: code, groups: 2)
                    stacked(number, code: code, groups: 1)
                }
                .frame(minHeight: 44)
                .contentShape(.rect)
            }
            .buttonStyle(.borderless)
            .tint(Color(uiColor: .label))
            .privacySensitive()
            .listRowBackground(marked == number ? Color(uiColor: .systemGray5) : nil)
            .accessibilityElement()
            .accessibilityLabel(Text(requestsText("Row \(number)")))
            .accessibilityValue(Text(verbatim: code).speechSpellsOutCharacters())
            .accessibilityAddTraits(marked == number ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction { marked = marked == number ? nil : number }
            .accessibilityIdentifier("archive.key.row.\(number)")
        }

        private func stacked(_ number: Int, code: String, groups: Int) -> some View {
            VStack(alignment: .leading, spacing: 4) {
                RowNumber(number: number, marked: marked == number)
                text(number, code: code, groups: groups)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }

        private func text(_ number: Int, code: String, groups: Int) -> some View {
            Text(verbatim: code.fingerprintLines(of: groups).inValueOrder())
                .font(.title3.monospaced().weight(.medium))
                .foregroundStyle(
                    Color(uiColor: .label).opacity(marked == nil || marked == number ? 1 : 0.6)
                )
                .fixedSize()
        }
    }
#endif
