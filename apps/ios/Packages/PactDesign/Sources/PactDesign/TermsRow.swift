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
/// The value is below the title, so that a large text size truncates
/// neither of them.
///
/// Put the rows in a `Section` of a `List` or a `Form`. VoiceOver reads the
/// title, then the value, in the order of the screen (docs/DESIGN.md §7).
/// The row does not combine them into one element: a combined element has
/// no font of its own, and the Dynamic Type audit reports it.
public struct TermsRow: View {
    private let title: LocalizedStringResource
    private let value: String
    private let style: TermsValueStyle
    private let spokenValue: String?

    /// Creates a row that shows `value` under `title`. `spokenValue` is an
    /// optional text that VoiceOver reads in place of `value`, for example an
    /// amount with the name of its currency (docs/DESIGN.md §6.1). The screen
    /// still shows `value` without a change.
    public init(
        _ title: LocalizedStringResource,
        value: String,
        style: TermsValueStyle = .text,
        spokenValue: String? = nil
    ) {
        self.title = title
        self.value = value
        self.style = style
        self.spokenValue = spokenValue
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
            Text(verbatim: value.inValueOrder())
                .font(valueFont)
                .monospacedDigit(style == .tabularFigures || style == .amount)
                .foregroundStyle(.primary)
                .multilineTextAlignment(.leading)
                .lineLimit(nil)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityLabel(Text(verbatim: spokenValue ?? value))
        } label: {
            Text(title)
                .font(.body)
                .accessibilityIdentifier("terms.title")
        }
        .labeledContentStyle(TermsLabeledContentStyle())
    }
}

/// The value below the title, at the full width of the row. A critical
/// value thus never competes with its title for space, at each text size.
private struct TermsLabeledContentStyle: LabeledContentStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            configuration.label
            configuration.content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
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
