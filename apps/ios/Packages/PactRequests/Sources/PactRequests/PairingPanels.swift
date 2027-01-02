// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// The code or camera goes first in the local reading direction. Keep both
/// frames within the window, including when a sheet covers part of the hinge.
struct PairingPanels {
    let horizontal: Bool
    let first: CGFloat
    let second: CGFloat
    let gap: CGFloat

    init?(_ proxy: GeometryProxy) {
        if let fold = proxy.readingDivision {
            horizontal = fold.height > fold.width
            first = horizontal ? fold.minX : fold.minY
            second = horizontal ? proxy.size.width - fold.maxX : proxy.size.height - fold.maxY
            gap = horizontal ? fold.width : fold.height
        } else {
            guard proxy.size.width > proxy.size.height, proxy.size.height < 540 else { return nil }
            horizontal = true
            first = min(proxy.size.height, proxy.size.width / 2)
            second = proxy.size.width - first
            gap = 0
        }
        guard first >= 240, second >= 200 else { return nil }
    }

    var layout: AnyLayout {
        horizontal ? AnyLayout(HStackLayout(spacing: gap)) : AnyLayout(VStackLayout(spacing: gap))
    }

    var firstWidth: CGFloat? { horizontal ? first : nil }
    var firstHeight: CGFloat? { horizontal ? nil : first }
    var secondWidth: CGFloat? { horizontal ? second : nil }
    var secondHeight: CGFloat? { horizontal ? nil : second }
}
