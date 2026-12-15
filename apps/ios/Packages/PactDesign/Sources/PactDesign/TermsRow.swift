// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// How a terms row shows its value.
public nonisolated enum TermsValueStyle: Sendable, Equatable, CaseIterable {
    /// Text, for example a payee or a purpose.
    case text
    /// An amount and currency as supplied by the core.
    case amount
    /// The full name of the recipient.
    case payee
    /// Tabular figures, for an amount, an account number, a code, or a date
    /// (docs/DESIGN.md §2.2).
    case tabularFigures
}

/// One field of the terms of a request: a `LabeledContent` row with a title
/// and the full value (docs/DESIGN.md §4, §9.4).
///
/// The value is never truncated: a long value wraps to the next line
/// (docs/DESIGN.md §2.2). The row shows the value exactly as the caller gives
/// it. The caller formats it with the rules of the intent, for example
/// `500.00 GEL`. Candidate rule (docs/DESIGN.md §4, §10.2): the currency
/// shows as its ISO 4217 code.
///
/// Put the rows in a `Section` of a `List` or a `Form`. VoiceOver reads the
/// title and the value as one element.
public struct TermsRow: View {
    private let title: LocalizedStringResource
    private let value: String
    private let style: TermsValueStyle

    /// Creates a row that shows `value` under `title`.
    public init(_ title: LocalizedStringResource, value: String, style: TermsValueStyle = .text) {
        self.title = title
        self.value = value
        self.style = style
    }

    private var valueFont: Font {
        switch style {
        case .amount: .title2.bold()
        case .payee: .headline
        case .text, .tabularFigures: .body
        }
    }

    /// The title and the full value.
    public var body: some View {
        LabeledContent {
            Text(verbatim: value)
                .font(valueFont)
                .monospacedDigit(style == .tabularFigures || style == .amount)
                .foregroundStyle(.primary)
                .multilineTextAlignment(.leading)
                .lineLimit(nil)
                .fixedSize(horizontal: false, vertical: true)
        } label: {
            Text(title)
        }
        .accessibilityElement(children: .combine)
    }
}

extension Text {
    /// Applies `monospacedDigit()` only when `isOn` is true.
    fileprivate func monospacedDigit(_ isOn: Bool) -> Text {
        isOn ? monospacedDigit() : self
    }
}

#if DEBUG
    #Preview("Terms of a request") {
        List {
            Section("Terms") {
                TermsRow("Amount", value: "500.00 GEL", style: .amount)
                TermsRow("Payee", value: "Boris Ivanov", style: .payee)
                TermsRow("Account", value: "GE29 NB00 0000 0101 9049 17", style: .tabularFigures)
                TermsRow("Purpose", value: "Rent for December, the flat on the second floor")
                TermsRow("Answer by", value: "2 December 2026, 14:05", style: .tabularFigures)
            }
        }
    }
#endif
