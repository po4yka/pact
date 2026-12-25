// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// Puts the amount and the currency on one line, or the currency below when they do not fit. One
/// layout for both keeps the keyboard open when a longer amount changes the line.
///
/// The views are the amount, its error, the separator, the currency, its error, and two hidden
/// texts: a copy of the amount and the widest currency code. They give the necessary
/// widths, because a text field does not report the width of its text.
struct AmountLayout: Layout {
    private let gap: CGFloat = 8
    /// The space for the cursor after the last character.
    private let cursor: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions().width
        return CGSize(width: width, height: frames(width, subviews).map(\.maxY).max() ?? 0)
    }

    func placeSubviews(
        in bounds: CGRect,
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) {
        for (view, frame) in zip(subviews, frames(bounds.width, subviews)) {
            view.place(
                at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                proposal: ProposedViewSize(frame.size)
            )
        }
    }

    private func frames(_ width: CGFloat, _ views: Subviews) -> [CGRect] {
        func ideal(_ index: Int) -> CGFloat { views[index].sizeThatFits(.unspecified).width }
        /// A text field reports a fraction of a point less until it has laid out its text.
        func height(_ index: Int, _ width: CGFloat) -> CGFloat {
            views[index].sizeThatFits(ProposedViewSize(width: width, height: nil)).height
                .rounded(.up)
        }
        let code = max(ideal(3), ideal(6) + cursor)
        let amount = width - code - 4 * gap - 1
        let oneLine = ideal(5) + cursor <= amount
        var frames = [CGRect](repeating: .zero, count: views.count)
        var y: CGFloat = 0
        func add(_ index: Int, height: CGFloat) {
            guard height > 0 else { return }
            if y > 0 { y += gap }
            frames[index] = CGRect(x: 0, y: y, width: width, height: height)
            y += height
        }
        if oneLine {
            let line = max(height(0, amount), height(3, code))
            frames[0] = CGRect(x: 0, y: 0, width: amount, height: line)
            frames[2] = CGRect(x: amount + 2 * gap, y: 0, width: 1, height: line)
            frames[3] = CGRect(x: width - code, y: 0, width: code, height: line)
            y = line
            for error in [1, 4] { add(error, height: height(error, width)) }
        } else {
            for index in 0...4 { add(index, height: index == 2 ? 1 : height(index, width)) }
        }
        return frames
    }
}
