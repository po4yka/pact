// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The small outline mark uses the same cut as the application icon.
public struct PactMark: View {
    /// Creates a mark that follows the foreground color.
    public init() {}

    /// Both outlines leave the cut open at small sizes.
    public var body: some View {
        Canvas { context, size in
            let unit = min(size.width, size.height) / 110
            context.scaleBy(x: unit, y: unit)
            context.translateBy(x: 1, y: 5)
            let pen = StrokeStyle(lineWidth: 7, lineJoin: .round)
            context.stroke(DiscGeometry.left, with: .foreground, style: pen)
            context.translateBy(x: 8, y: 0)
            context.stroke(DiscGeometry.right, with: .foreground, style: pen)
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityHidden(true)
    }
}

/// A disc with two separate halves. A change in tone identifies a comparison step only.
public struct SplitDisc: View {
    private let stage: Int
    private let separation: CGFloat
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorSchemeContrast) private var contrast

    /// Use zero for a neutral disc or one and two for comparison steps.
    /// Separation ranges from zero at rest to one at the widest opening.
    public init(stage: Int, separation: CGFloat = 0) {
        self.stage = stage
        self.separation = separation
    }

    /// A fixed drawing area. Only the paths inside it move.
    public var body: some View {
        ZStack {
            ForEach(1...2, id: \.self) { side in
                let tone = DiscPose.opacity(
                    stage: stage,
                    side: side,
                    increased: contrast == .increased
                )
                DiscHalf(left: side == 1, separation: separation)
                    .animation(PactMotion.fastEffects.animation(reduceMotion: reduceMotion)) {
                        content in
                        content.opacity(tone)
                    }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipped()
        .accessibilityHidden(true)
        .transaction { transaction in
            if reduceMotion { transaction.disablesAnimations = true }
        }
    }
}

/// The cut stops moving before the engraving. The shared pattern aligns at rest.
nonisolated struct DiscPose {
    let offset: CGFloat
    let engravingOffset: CGFloat

    init(separation: CGFloat) {
        let fraction = min(max(separation, 0), 1)
        offset = max(0, (fraction - 0.16) / 0.84) * 5.4
        engravingOffset = fraction * 5.4
    }

    static func opacity(stage: Int, side: Int, increased: Bool) -> Double {
        guard stage == 1 || stage == 2, side != stage else { return 1 }
        return increased ? 0.5 : 0.36
    }
}

private struct DiscHalf: View, Animatable {
    let left: Bool
    var separation: CGFloat
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast

    nonisolated var animatableData: CGFloat {
        get { separation }
        set { separation = newValue }
    }

    var body: some View {
        let face = scheme == .dark ? Color.white : Color.black
        let ink = scheme == .dark ? Color.black : Color.white
        let increased = contrast == .increased
        let pose = DiscPose(separation: separation)
        let direction: CGFloat = left ? -1 : 1
        let outline = left ? DiscGeometry.left : DiscGeometry.right
        Canvas { context, size in
            let width = min(size.width, size.height)
            let compact = width <= 68
            let scale = width / 102
            context.translateBy(x: size.width / 2, y: size.height / 2)
            context.scaleBy(x: scale, y: scale)
            context.translateBy(x: direction * pose.offset - 50, y: -50)
            context.fill(outline, with: .color(face.opacity(increased ? 1 : 0.88)))
            context.clip(to: outline)
            context.translateBy(x: direction * (pose.engravingOffset - pose.offset), y: 0)
            context.stroke(
                compact ? DiscGeometry.compact : DiscGeometry.large,
                with: .color(ink.opacity(increased ? 0.94 : 0.68)),
                lineWidth: compact ? 1 : 0.72
            )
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
