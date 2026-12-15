// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The two halves show the comparison step. They do not indicate trust.
public struct SplitDisc: View {
    private let stage: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var appeared = false

    /// Use zero at setup and one or two when comparing codes.
    public init(stage: Int) {
        self.stage = stage
    }

    /// The disc with the current half highlighted. The step label is outside this view.
    public var body: some View {
        ZStack {
            ForEach(1...2, id: \.self) { side in
                let direction: CGFloat = side == 1 ? -1 : 1
                let active = stage == 0 || stage == side
                DiscHalf(left: side == 1)
                    .opacity(active ? 1 : 0.36)
                    .offset(x: direction * (reduceMotion || appeared ? 0 : 5))
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityHidden(true)
        .animation(reduceMotion ? nil : .smooth(duration: 0.24), value: appeared)
        .animation(reduceMotion ? nil : .smooth(duration: 0.18), value: stage)
        .onAppear { appeared = true }
    }
}

private struct DiscHalf: View {
    let left: Bool
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let face = scheme == .dark ? Color.white : Color.black
        let ink = scheme == .dark ? Color.black : Color.white
        Canvas { context, size in
            let scale = min(size.width, size.height) / 100
            context.scaleBy(x: scale, y: scale)
            var cut = Path()
            cut.move(to: CGPoint(x: 54, y: 0))
            cut.addLine(to: CGPoint(x: 48, y: 48))
            cut.addLine(to: CGPoint(x: 55, y: 52))
            cut.addLine(to: CGPoint(x: 49, y: 100))
            let edge: CGFloat = left ? 0 : 100
            cut.addLine(to: CGPoint(x: edge, y: 100))
            cut.addLine(to: CGPoint(x: edge, y: 0))
            cut.closeSubpath()
            context.clip(to: cut.offsetBy(dx: left ? -3 : 3, dy: 0))
            let disc = Path(ellipseIn: CGRect(x: 5, y: 5, width: 90, height: 90))
            context.fill(disc, with: .color(face.opacity(left ? 0.87 : 0.73)))
            context.translateBy(x: 50, y: 50)
            let ellipse = Path(ellipseIn: CGRect(x: -39, y: -17, width: 78, height: 34))
            for _ in 0..<16 {
                context.stroke(ellipse, with: .color(ink.opacity(0.68)), lineWidth: 0.7)
                context.rotate(by: .degrees(11.25))
            }
        }
    }
}

/// Progress of one multipart code. The caller supplies the zero-based indices
/// of the parts that the decoder accepted for this code only.
public struct ScanProgress: View {
    let count: Int
    let total: Int

    /// Unknown or invalid totals give an indeterminate indicator.
    public init(accepted: Set<Int>, total: Int?) {
        let limit = max(0, total ?? 0)
        self.total = limit
        count = accepted.filter { (0..<limit).contains($0) }.count
    }

    /// The accepted count or an indeterminate indicator.
    public var body: some View {
        if total > 0 {
            ProgressView(value: Double(count), total: Double(total)) {
                Text("Code parts read: \(count) of \(total)", bundle: .pactDesign)
                    .monospacedDigit()
            }
            .tint(.primary)
        } else {
            ProgressView(String(localized: "Reading code", bundle: .pactDesign))
        }
    }
}
