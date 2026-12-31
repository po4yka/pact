// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// A row with the paste control of the system, which reads the clipboard only when the user taps
/// it. At an accessibility text size the control is below the title.
struct PasteRow: View {
    let title: LocalizedStringResource
    let identifier: String
    let paste: (String?) async -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout =
            typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading)) : AnyLayout(HStackLayout())
        layout {
            SymbolRow(symbol: "doc.on.clipboard") {
                Text(title).accessibilityIdentifier("\(identifier)Note")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            PasteButton(payloadType: String.self) { strings in
                Task { @MainActor [text = strings.first] in await paste(text) }
            }
            .systemAccent()
            .accessibilityIdentifier(identifier)
        }
    }
}
