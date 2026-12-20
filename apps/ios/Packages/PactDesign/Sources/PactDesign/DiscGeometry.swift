// SPDX-License-Identifier: MPL-2.0

import CoreFoundation

nonisolated struct DiscPose {
    let x: CGFloat
    let y: CGFloat
    let degrees: Double

    init(upper: Bool, separation: CGFloat) {
        let travel = min(max(separation, 0), 1) * (upper ? -1 : 1)
        x = travel * 0.068
        y = travel * 0.078
        degrees = Double(travel) * 2.6
    }

    static func opacity(stage: Int, side: Int) -> Double {
        guard stage == 1 || stage == 2, side != stage else { return 1 }
        return 0.52
    }
}
