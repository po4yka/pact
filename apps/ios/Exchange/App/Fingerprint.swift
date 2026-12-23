// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI
import UIKit

struct Fingerprint: View {
    let code: String
    @State private var current: Int?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ScaledMetric(relativeTo: .body) private var minimumWidth = 148.0

    nonisolated static func groups(_ value: String) -> [String] {
        value.components(separatedBy: " ")
    }

    var body: some View {
        let groups = Self.groups(code)
        VStack(alignment: .leading, spacing: 10) {
            Text("Tap a group to highlight it while you read. This does not confirm a match.")
                .font(.callout)
            let column: GridItem.Size =
                dynamicTypeSize.isAccessibilitySize ? .flexible() : .adaptive(minimum: minimumWidth)
            LazyVGrid(columns: [GridItem(column, spacing: 8)], spacing: 8) {
                ForEach(groups.indices, id: \.self) { index in
                    let group = groups[index]
                    let active = current == index
                    Button {
                        let highlight = PactMotion.fastEffects.animation(reduceMotion: reduceMotion)
                        withAnimation(highlight) { current = active ? nil : index }
                    } label: {
                        HStack(spacing: 10) {
                            Text(verbatim: String(index + 1)).font(.caption.bold())
                            Text(verbatim: group.inValueOrder()).font(.body.monospaced())
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .foregroundStyle(active ? Color(uiColor: .systemBackground) : Color.primary)
                        .padding(.horizontal, 8)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(
                            active ? Color.primary : Color(uiColor: .tertiarySystemFill),
                            in: .rect(cornerRadius: 12)
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(
                        "Group \(index + 1) of \(groups.count), \(group.map(String.init).joined(separator: " "))"
                    )
                    .accessibilityAddTraits(active ? .isSelected : [])
                }
            }
        }
        .onChange(of: code) { current = nil }
    }
}
