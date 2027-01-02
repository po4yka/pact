// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// Declaration order is reading order within a review or a comparison.
enum ReadingRow: Comparable, Hashable {
    case start, question, opinion, term(Int), deadline, freshness, keyStatus, transfer, prompts
    case caller, decision
    case code(Int)
}

/// Store only row identities, not the request or the comparison codes.
/// A change of display can produce several widths before the list settles.
@MainActor
struct ReadingPlace: ViewModifier {
    final class Rows {
        var visible: Set<ReadingRow> = []
        private(set) var pending: ReadingRow?

        func finishResize() { pending = nil }

        func resize() {
            if pending == nil { pending = visible.min() }
        }
    }

    fileprivate let rows = Rows()
    @State private var size = CGSize.zero

    func body(content: Content) -> some View {
        ScrollViewReader { reader in
            content
                .onGeometryChange(for: CGSize.self) {
                    $0.size
                } action: { old, new in
                    guard old.width > 0, old.height > 0, new.width > 0, new.height > 0 else {
                        return
                    }
                    rows.resize()
                    size = new
                }
                .task(id: size) {
                    guard let target = rows.pending else { return }
                    try? await Task.sleep(for: .milliseconds(300))
                    guard !Task.isCancelled else { return }
                    rows.finishResize()
                    guard target != .start else { return }
                    reader.scrollTo(target, anchor: .top)
                }
        }
    }
}

extension View {
    /// Keep the ID outside the visibility callback so List can locate a row
    /// before it creates its content on the new display.
    func readingRow(_ row: ReadingRow, in place: ReadingPlace?) -> some View {
        onScrollVisibilityChange(threshold: 0.25) { shown in
            if shown {
                place?.rows.visible.insert(row)
            } else {
                place?.rows.visible.remove(row)
            }
        }
        .onDisappear { place?.rows.visible.remove(row) }
        .id(row)
    }
}
