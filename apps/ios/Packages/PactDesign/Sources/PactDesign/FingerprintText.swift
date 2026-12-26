// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

extension String {
    /// The characters of a fingerprint without the spaces of its text form.
    public nonisolated var fingerprintCode: String { filter { !$0.isWhitespace } }

    /// The rows of 16 characters of a fingerprint, without spaces.
    public nonisolated var fingerprintRows: [String] {
        fingerprintLines(of: 4).split(separator: "\n").map { String($0).fingerprintCode }
    }

    /// Groups of four characters, with `groups` groups on each line.
    public nonisolated func fingerprintLines(of groups: Int) -> String {
        var text = ""
        for (index, character) in fingerprintCode.enumerated() {
            if index > 0, index.isMultiple(of: 4) {
                text.append(index.isMultiple(of: 4 * groups) ? "\n" : " ")
            }
            text.append(character)
        }
        return text
    }
}

/// A full fingerprint in groups of four characters. A list shows eight groups on a line, and a
/// screen of one contact shows four larger groups. A narrow row or a large text size gets fewer
/// groups on a line, so that a group never breaks.
public struct FingerprintText: View {
    private let fingerprint: String
    private let large: Bool

    /// Shows `fingerprint` in the size of a list, or in the larger size of one contact.
    public init(_ fingerprint: String, large: Bool) {
        self.fingerprint = fingerprint
        self.large = large
    }

    /// The lines with the most groups that fit in the width.
    public var body: some View {
        ViewThatFits(in: .horizontal) {
            if !large { lines(of: 8) }
            lines(of: 4)
            lines(of: 2)
        }
        .font((large ? Font.body : .footnote).monospaced().weight(.medium))
        .accessibilityElement()
        .accessibilityLabel(Text(verbatim: fingerprint.fingerprintCode).speechSpellsOutCharacters())
    }

    private func lines(of groups: Int) -> some View {
        Text(verbatim: fingerprint.fingerprintLines(of: groups).inValueOrder())
            .accessibilityIdentifier("fingerprint.text")
    }
}
