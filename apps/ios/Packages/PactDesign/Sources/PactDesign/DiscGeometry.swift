// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// Geometry in the same 100 by 100 coordinate system as the application icon.
nonisolated enum DiscGeometry {
    static let left = leftHalf()
    static let right = left.applying(
        CGAffineTransform(a: -1, b: 0, c: 0, d: -1, tx: 100, ty: 100)
    )
    static let compact = engraving(count: 8)
    static let large = engraving(count: 12)

    static func leftHalf() -> Path {
        var path = Path()
        path.move(to: CGPoint(x: 47, y: 5.1))
        path.addQuadCurve(to: CGPoint(x: 49, y: 7.5), control: CGPoint(x: 49.4, y: 5))
        path.addLine(to: CGPoint(x: 43.1, y: 45.25))
        path.addQuadCurve(to: CGPoint(x: 44.5, y: 48.2), control: CGPoint(x: 42.7, y: 47.25))
        path.addLine(to: CGPoint(x: 48.5, y: 51.8))
        path.addQuadCurve(to: CGPoint(x: 49.9, y: 54.75), control: CGPoint(x: 50.3, y: 52.75))
        path.addLine(to: CGPoint(x: 44, y: 92.5))
        path.addQuadCurve(to: CGPoint(x: 41.4, y: 94.17), control: CGPoint(x: 43.6, y: 94.7))
        path.addCurve(
            to: CGPoint(x: 5, y: 50),
            control1: CGPoint(x: 20.66, y: 90.15),
            control2: CGPoint(x: 5, y: 71.92)
        )
        path.addCurve(
            to: CGPoint(x: 47, y: 5.1),
            control1: CGPoint(x: 5, y: 26.16),
            control2: CGPoint(x: 23.55, y: 6.65)
        )
        path.closeSubpath()
        return path
    }

    private static func engraving(count: Int) -> Path {
        var pattern = Path()
        let ellipse = Path(ellipseIn: CGRect(x: -38, y: -16, width: 76, height: 32))
        for index in 0..<count {
            let transform = CGAffineTransform(translationX: 50, y: 50)
                .rotated(by: .pi * CGFloat(index) / CGFloat(count))
            pattern.addPath(ellipse, transform: transform)
        }
        return pattern
    }
}
