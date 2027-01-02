// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

extension GeometryProxy {
    /// The active division in the local layout direction. Ignore a hinge outside this window.
    public var readingDivision: CGRect? {
        guard #available(iOS 27.1, *),
            let fold = reservedRegions(kind: .division).first?.frame,
            fold.maxX > 0, fold.minX < size.width, fold.maxY > 0, fold.minY < size.height
        else { return nil }
        return fold
    }
}

/// A single reading order keeps the actions after the facts, including at large text sizes.
extension View {
    /// On the short outer display a scroll can hide Cancel while the keyboard is open.
    @ViewBuilder
    public func keepsNavigationActionsVisible() -> some View {
        if #available(iOS 27.1, *) {
            toolbarMinimizationBehavior(.never, for: .navigationBar)
        } else {
            self
        }
    }

    /// Use on the viewport of a list or a scroll view, not on the rows that move through it.
    public func readingPane() -> some View {
        GeometryReader { proxy in
            let bounds = CGRect(origin: .zero, size: proxy.size)
            let pane = proxy.readingDivision.map { readingArea(in: bounds, avoiding: $0) } ?? bounds
            self.padding(
                EdgeInsets(
                    top: pane.minY,
                    leading: pane.minX,
                    bottom: bounds.maxY - pane.maxY,
                    trailing: bounds.maxX - pane.maxX
                )
            )
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

/// Choose the larger contiguous area. A division can have zero width or height.
public func readingArea(in bounds: CGRect, avoiding fold: CGRect) -> CGRect {
    guard fold.maxX > bounds.minX, fold.minX < bounds.maxX,
        fold.maxY > bounds.minY, fold.minY < bounds.maxY
    else { return bounds }
    let vertical = fold.height > fold.width
    let start = vertical ? fold.minX - bounds.minX : fold.minY - bounds.minY
    let end = vertical ? bounds.maxX - fold.maxX : bounds.maxY - fold.maxY
    if start >= end {
        return bounds.divided(atDistance: max(0, start), from: vertical ? .minXEdge : .minYEdge)
            .slice
    }
    return bounds.divided(atDistance: end, from: vertical ? .maxXEdge : .maxYEdge).slice
}
