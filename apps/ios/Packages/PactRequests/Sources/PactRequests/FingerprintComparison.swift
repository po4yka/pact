// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// The saved fingerprint of a contact next to a full code that the user pasted.
struct FingerprintComparison: Equatable {
    /// Rows of 16 characters.
    let saved: [String]
    let pasted: [String]

    /// Nil when `text` is not 64 hexadecimal characters. Spaces, line breaks and the case do not
    /// count.
    init?(saved: String, pasted text: String) {
        let code = text.fingerprintCode.lowercased()
        guard code.count == 64, code.allSatisfy("0123456789abcdef".contains) else { return nil }
        self.saved = saved.lowercased().fingerprintRows
        pasted = code.fingerprintRows
    }

    /// The numbers of the rows that are not equal.
    var differentRows: [Int] {
        zip(saved, pasted).enumerated().filter { $1.0 != $1.1 }.map { $0.offset + 1 }
    }
}

/// The result of one paste.
enum PastedFingerprint: Equatable {
    case compared(FingerprintComparison)
    case notFullCode
    /// The clip is a copy that Pact made, so a comparison would always match.
    case copiedFromPact

    init(_ text: String?, saved: String, copiedFromPact: Bool) {
        if copiedFromPact {
            self = .copiedFromPact
        } else if let comparison = FingerprintComparison(saved: saved, pasted: text ?? "") {
            self = .compared(comparison)
        } else {
            self = .notFullCode
        }
    }

    var problem: LocalizedStringResource? {
        switch self {
        case .compared: nil
        case .notFullCode:
            requestsText(
                "This is not a full code. Copy all 64 characters of the code that your contact sent you."
            )
        case .copiedFromPact:
            requestsText(
                "Pact copied this code on this phone. Copy the code that your contact sent you."
            )
        }
    }
}

/// The paste control of a comparison, with the problem of the last paste below it.
struct FingerprintPasteSection: View {
    let open: OpenFingerprint
    let title: LocalizedStringResource

    var body: some View {
        Section {
            PasteRow(title: title, identifier: "fingerprint.compare.paste") { text in
                open.compare(text, copiedFromPact: FingerprintClip.isLast(on: .general))
            }
            if let problem = open.pasted?.problem {
                SymbolRow(symbol: "exclamationmark.circle.fill") {
                    Text(problem).font(.subheadline.weight(.semibold))
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("fingerprint.compare.problem")
            }
        }
    }
}

/// The result of a comparison. It never changes the status of the contact, and a match is not
/// green, because another person can change a code in a message (docs/DESIGN.md §4).
struct FingerprintComparisonScreen: View {
    let open: OpenFingerprint
    @State private var place = ReadingPlace()
    let close: () -> Void

    var body: some View {
        List {
            Section { FingerprintOwner(contact: open.contact).readingRow(.start, in: place) }
            if case .compared(let comparison) = open.pasted {
                Section { StatusView(comparison.status).statusRow() }
                    .accessibilityIdentifier("fingerprint.compare.result")
                Section {
                    ForEach(Array(comparison.saved.indices), id: \.self) { index in
                        ComparedRow(
                            number: index + 1,
                            saved: comparison.saved[index],
                            pasted: comparison.pasted[index],
                            allMatch: comparison.differentRows.isEmpty
                        )
                        .readingRow(.code(index), in: place)
                    }
                }
            }
            FingerprintPasteSection(open: open, title: requestsText("Compare a different code"))
        }
        .modifier(place)
        .readingPane()
        .tint(Color(uiColor: .label))
        .navigationTitle(Text(requestsText("Compare codes")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button(requestsText("Close")) { close() }
            }
        }
    }
}

extension FingerprintComparison {
    var status: StatusContent {
        guard !differentRows.isEmpty else {
            return StatusContent(
                role: .neutral,
                symbolName: "equal.circle",
                label: requestsText("The codes match"),
                detail: requestsText(
                    "This result does not change the status of this contact. Another person can change a code in a message."
                )
            )
        }
        let rows = differentRows.map { $0.formatted(.number.locale(.current.latinDigits)) }
            .formatted(.list(type: .and))
        return StatusContent(
            role: .rejected,
            symbolName: "exclamationmark.octagon",
            label: requestsText("The codes are different"),
            detail: requestsText(
                "Different rows: \(rows). The pasted code is not the code that Pact saved for this contact. Do not use the pasted code. Meet your contact and compare the codes on both phones."
            )
        )
    }
}

/// One row of both codes. An equal row shows the code one time.
private struct ComparedRow: View {
    let number: Int
    let saved: String
    let pasted: String
    let allMatch: Bool

    var body: some View {
        if saved == pasted {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) {
                    RowNumber(number: number, marked: false)
                    code(saved, groups: 4)
                    Spacer(minLength: 0)
                    checkmark
                }
                stacked(groups: 4)
                stacked(groups: 2)
                stacked(groups: 1)
            }
            .accessibilityElement()
            .accessibilityLabel(Text(requestsText("Row \(number) matches.")))
            .accessibilityValue(Text(verbatim: saved).speechSpellsOutCharacters())
            .accessibilityIdentifier("fingerprint.compare.row.\(number)")
        } else {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    RowNumber(number: number, marked: true)
                    Text(requestsText("Row \(number) is different."))
                        .font(.headline)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(Text(requestsText("Row \(number) is different.")))
                .accessibilityIdentifier("fingerprint.compare.row.\(number)")
                version(requestsText("Saved for this contact"), saved)
                version(requestsText("In the pasted code"), pasted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private var checkmark: some View { Image(systemName: "checkmark") }

    private func stacked(groups: Int) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                RowNumber(number: number, marked: false)
                Spacer()
                checkmark
            }
            code(saved, groups: groups)
        }
    }

    private func version(_ title: LocalizedStringResource, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.subheadline)
            ViewThatFits(in: .horizontal) {
                code(text, groups: 4)
                code(text, groups: 2)
                code(text, groups: 1)
            }
        }
        .accessibilityElement()
        .accessibilityLabel(Text(title))
        .accessibilityValue(Text(verbatim: text).speechSpellsOutCharacters())
    }

    /// The groups that are not equal have a line below them and a gray background, not only a
    /// color.
    private func code(_ text: String, groups: Int) -> some View {
        let parts = zip(text.fingerprintGroups, saved.fingerprintGroups)
        let others = pasted.fingerprintGroups
        return VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(stride(from: 0, to: 4, by: groups)), id: \.self) { start in
                HStack(spacing: 0) {
                    ForEach(Array(parts.enumerated())[start..<(start + groups)], id: \.offset) {
                        index,
                        part in
                        group(part.0, different: part.1 != others[index])
                    }
                }
            }
        }
        .font(.title3.monospaced().weight(.medium))
        .foregroundStyle(Color(uiColor: .label).opacity(allMatch || saved != pasted ? 1 : 0.6))
        .environment(\.layoutDirection, .leftToRight)
        .fixedSize()
    }

    private func group(_ text: String, different: Bool) -> some View {
        Text(verbatim: text)
            .underline(different)
            .padding(.horizontal, 4)
            .background(
                Color(uiColor: different ? .systemGray4 : .clear),
                in: .rect(cornerRadius: 4)
            )
    }
}

extension String {
    fileprivate var fingerprintGroups: [String] {
        fingerprintLines(of: 1).split(separator: "\n").map(String.init)
    }
}
