// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// One row with a symbol, a short label, and an optional detail line, on the
/// container color of its status role (docs/DESIGN.md §3.1, §9.4).
///
/// The view draws an opaque background. Candidate rule (docs/DESIGN.md
/// §9.1, §9.2, §10.2): put it only in the content layer, never on Liquid
/// Glass, in a bar, or in a toolbar. The contrast of the status colors is
/// tested only on their own containers (docs/DESIGN.md §2.1).
///
/// VoiceOver reads the label and the detail line as one element. The symbol
/// is hidden from VoiceOver, because the label states the status.
public struct StatusView: View {
    private let content: StatusContent
    private let compactVerification: Bool

    @Environment(\.colorScheme) private var colorScheme

    /// The width of the symbol column, so that the text of the rows of a
    /// list starts at the same position. It grows with Dynamic Type.
    @ScaledMetric(relativeTo: .body) private var symbolWidth = 28

    /// Creates a status view that shows `content`.
    /// For a verified result without detail, the compact style colors only the symbol.
    public init(_ content: StatusContent, compactVerification: Bool = false) {
        self.content = content
        self.compactVerification =
            compactVerification && content.role == .verified && content.detail == nil
    }

    /// The symbol, the label, and the detail line on the container color.
    public var body: some View {
        let tone = content.role.tone(for: colorScheme)
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(content.label)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(compactVerification ? Color.primary : tone.content.color)
                if let detail = content.detail {
                    Text(detail)
                        .font(.subheadline)
                }
            }
        } icon: {
            Image(systemName: content.symbolName)
                .symbolRenderingMode(.monochrome)
                .frame(width: symbolWidth)
                .background {
                    if compactVerification {
                        RoundedRectangle(cornerRadius: 8)
                            .fill(tone.container.color)
                            .frame(width: symbolWidth + 4, height: symbolWidth + 4)
                    }
                }
                .accessibilityHidden(true)
        }
        .labelStyle(StatusLabelStyle())
        .foregroundStyle(tone.content.color)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(
            compactVerification ? Color.clear : tone.container.color,
            in: .rect(cornerRadius: 12)
        )
        .accessibilityElement(children: .combine)
    }
}

extension View {
    /// Shows a status view as a row of a `List` with the edges of the cards of
    /// the list: no row background and no horizontal row inset. A status view
    /// is a container, so it aligns with the other containers, not with the
    /// text inside them (docs/DESIGN.md §3.1). Give the row a section of its
    /// own, or a section with only status rows, so that it does not break a
    /// card.
    public func statusRow() -> some View {
        listRowInsets(.horizontal, 0)
            .listRowBackground(Color.clear)
    }
}

/// The symbol next to the text column. At a large text size, a long label
/// wraps inside the text column, not below the symbol.
private struct StatusLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            configuration.icon
            configuration.title
        }
    }
}

#if DEBUG
    #Preview("Trust states") {
        List {
            ForEach(TrustStatePresentation.allCases, id: \.self) { state in
                StatusView(state.content)
            }
        }
    }

    #Preview("Long label and detail") {
        List {
            StatusView(
                StatusContent(
                    role: .attention,
                    symbolName: "clock.arrow.circlepath",
                    label: "Data may be out of date",
                    detail: """
                        The response arrived 3 hours after your request. Its freshness depends on \
                        the clock of this device.
                        """
                )
            )
        }
    }
#endif
