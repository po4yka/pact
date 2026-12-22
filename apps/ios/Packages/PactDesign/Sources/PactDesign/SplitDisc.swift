// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// Compact version of the split agreement.
public struct PactMark: View {
    /// Creates a neutral mark.
    public init() {}

    /// The two impressions align at rest.
    public var body: some View { SplitDisc(stage: 0) }
}

/// A split agreement. Only a comparison step changes the balance of the two halves.
public struct SplitDisc: View {
    private let stage: Int
    private let separation: CGFloat
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Use zero for a neutral mark or one and two for comparison steps.
    /// Separation ranges from zero at rest to one at the widest opening.
    public init(stage: Int, separation: CGFloat = 0) {
        self.stage = stage
        self.separation = separation
    }

    /// A fixed drawing area. Only the paper inside it moves. The images do not mirror in a
    /// right-to-left layout, so the rotation and the offset of a half must not mirror.
    public var body: some View {
        ZStack {
            ForEach(1...2, id: \.self) { side in
                let tone = DiscPose.opacity(stage: stage, side: side)
                DiscHalf(upper: side == 1, separation: separation)
                    .animation(PactMotion.fastEffects.animation(reduceMotion: reduceMotion)) {
                        content in
                        content.opacity(tone)
                    }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipped()
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityHidden(true)
        .transaction { transaction in
            if reduceMotion { transaction.disablesAnimations = true }
        }
    }
}

private struct DiscHalf: View, Animatable {
    let upper: Bool
    var separation: CGFloat
    @Environment(\.colorSchemeContrast) private var contrast

    nonisolated var animatableData: CGFloat {
        get { separation }
        set { separation = newValue }
    }

    var body: some View {
        let pose = DiscPose(upper: upper, separation: separation)
        GeometryReader { proxy in
            Image(upper ? "PactNorth" : "PactSouth", bundle: .pactDesign)
                .resizable()
                .scaledToFit()
                .contrast(contrast == .increased ? 1.2 : 1)
                .rotationEffect(.degrees(pose.degrees))
                .offset(x: proxy.size.width * pose.x, y: proxy.size.height * pose.y)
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
