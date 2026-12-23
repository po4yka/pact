// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

/// Shared controls stay in place. A replacement enters after the old control clears.
enum WelcomeControl {
    case brand, back, skip, meter, playback, arrows, primary, secondary

    private struct Phase {
        let enter: CGFloat
        let finish: CGFloat
        let leave: CGFloat
    }

    private var phase: Phase {
        switch self {
        case .brand, .back: Phase(enter: 0.42, finish: 0.94, leave: 0.42)
        case .skip: Phase(enter: 0.44, finish: 0.94, leave: 0.42)
        case .meter: Phase(enter: 0.46, finish: 0.9, leave: 0.44)
        case .playback: Phase(enter: 0.56, finish: 0.97, leave: 0.38)
        case .arrows: Phase(enter: 0.64, finish: 1, leave: 0.44)
        case .primary: Phase(enter: 0.46, finish: 0.94, leave: 0.44)
        case .secondary: Phase(enter: 0.68, finish: 1, leave: 0.36)
        }
    }

    private func amount(_ pose: WelcomePose) -> CGFloat {
        let step = pose.step
        let present: Bool
        switch self {
        case .brand: present = step != .practice
        case .back: present = step == .practice
        case .skip: present = step.previous != nil
        case .meter, .playback, .arrows: present = step.sceneIndex != nil
        case .primary, .secondary:
            if step == .practice { return pose.beat(self == .primary ? 1 : 2) }
            present = step == .ready
        }
        return present ? 1 : 0
    }

    func visibility(_ frame: WelcomeFrame) -> CGFloat {
        let a = amount(frame.start)
        let b = amount(frame.end)
        if a == b { return a }
        if a > b { return a * max(0, 1 - frame.t / phase.leave) }
        let start = frame.start.step == .decide ? (self == .primary ? 0 : 0.48) : phase.enter
        return b * min(1, max(0, (frame.t - start) / (phase.finish - start)))
    }
}

extension View {
    func controlAppearance(_ amount: CGFloat, offset: CGFloat) -> some View {
        self.opacity(Double(amount))
            .scaleEffect(0.97 + 0.03 * amount)
            .offset(y: (1 - amount) * offset)
    }

    func controlMotion(_ amount: CGFloat, offset: CGFloat, active: Bool = true) -> some View {
        let available = active && amount > 0.5
        return controlAppearance(amount, offset: offset)
            .allowsHitTesting(available)
            .accessibilityHidden(!available)
    }
}

/// The old phrase clears as a unit. The new lines enter in reading order.
enum WelcomeLine: CaseIterable {
    case lead, focus, body

    var enter: CGFloat {
        switch self {
        case .lead: 0.46
        case .focus: 0.52
        case .body: 0.60
        }
    }

    var finish: CGFloat {
        switch self {
        case .lead: 0.84
        case .focus: 0.94
        case .body: 1
        }
    }

    var travel: CGFloat {
        switch self {
        case .lead: 8
        case .focus: 10
        case .body: 12
        }
    }
}

struct WelcomeTypography {
    let from: WelcomeStep
    let to: WelcomeStep
    let progress: CGFloat
    let emphasis: CGFloat
    let reveal: CGFloat

    init(_ frame: WelcomeFrame) {
        from = frame.start.step.opening ? .ready : frame.start.step
        to = frame.end.step.opening ? .ready : frame.end.step
        progress = frame.t
        emphasis = mix(frame.start.word, frame.end.word, frame.t)
        reveal = frame.start.step == .meet ? frame.start.beat(1) : 1
    }

    var direction: CGFloat { from.rawValue > to.rawValue ? -1 : 1 }

    func visibility(_ line: WelcomeLine, old: Bool) -> CGFloat {
        guard from != to else { return reveal }
        if old { return max(0, 1 - progress / WelcomeLine.lead.enter) }
        return min(1, max(0, (progress - line.enter) / (line.finish - line.enter)))
    }
}

extension WelcomePose {
    fileprivate var word: CGFloat { CGFloat(min(step.rawValue, WelcomeStep.decide.rawValue)) }
}

extension View {
    fileprivate func lineMotion(
        _ type: WelcomeTypography,
        _ line: WelcomeLine,
        old: Bool
    ) -> some View {
        let opacity = type.visibility(line, old: old)
        let travel = old ? -line.travel : line.travel
        return self.opacity(Double(opacity)).offset(y: type.direction * (1 - opacity) * travel)
    }
}

/// Measure both copies at the same width and keep their first baselines in place.
private struct WelcomeTextLayout: Layout {
    let progress: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let first = subviews.first else { return .zero }
        let width = ProposedViewSize(width: proposal.width, height: nil)
        let a = first.sizeThatFits(width)
        guard subviews.count > 1, let last = subviews.last else { return a }
        let b = last.sizeThatFits(width)
        return CGSize(width: max(a.width, b.width), height: mix(a.height, b.height, progress))
    }

    func placeSubviews(
        in bounds: CGRect,
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) {
        let width = ProposedViewSize(width: bounds.width, height: nil)
        for block in subviews {
            block.place(at: bounds.origin, anchor: .topLeading, proposal: width)
        }
    }
}

private var pairingPractice: LocalizedStringResource {
    vaultText(
        "In this test version, you can set up a vault, pair with a contact and send requests. The exercises use sample data. They never link phones or send requests."
    )
}

struct WelcomeText: View {
    let type: WelcomeTypography
    @ScaledMetric(relativeTo: .body) private var textHeight: CGFloat = 117
    @AccessibilityFocusState private var focused: WelcomeStep?
    @Environment(\.pairingAvailable) private var pairingAvailable

    var body: some View {
        WelcomeTextLayout(progress: type.progress) {
            if type.from != type.to {
                copy(type.from, old: true).accessibilityHidden(true)
            }
            copy(type.to, old: false)
        }
        .onChange(of: type.to) {
            if type.to.scene != nil { focused = type.to }
        }
    }

    @ViewBuilder private func copy(_ page: WelcomeStep, old: Bool) -> some View {
        if let scene = page.scene {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 0) {
                    Text(scene.lead).foregroundStyle(.primary.opacity(0.62))
                        .lineMotion(type, .lead, old: old)
                    Text(scene.focus).lineMotion(type, .focus, old: old)
                }
                .font(.largeTitle.bold())
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($focused, equals: page)
                Text(page == .practice && pairingAvailable ? pairingPractice : scene.body)
                    .font(.body).lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(minHeight: textHeight, alignment: .topLeading)
                    .lineMotion(type, .body, old: old)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            WelcomeHeadline(type: type, old: old)
        }
    }
}

private struct WelcomeHeadline: View {
    let type: WelcomeTypography
    let old: Bool
    @Environment(\.accessibilityDifferentiateWithoutColor) private var differentiate
    private let words = [vaultText("Meet."), vaultText("Compare."), vaultText("Decide.")]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(word(0) + AttributedString(wordSpace) + word(1)).lineMotion(type, .lead, old: old)
            Text(word(2)).lineMotion(type, .focus, old: old)
        }
        .font(.largeTitle.bold())
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(vaultText("How Pact works")))
        .accessibilityValue(
            Text(verbatim: words.map { String(localized: $0) }.joined(separator: wordSpace))
        )
        .accessibilityAddTraits(.isHeader)
    }

    /// Chinese and Japanese end a word here with a full-width stop, which takes no space.
    private var wordSpace: String {
        String(localized: words[0]).hasSuffix("。") ? "" : " "
    }

    private func word(_ item: Int) -> AttributedString {
        let distance = min(1, abs(Double(type.emphasis) - Double(item)))
        var result = AttributedString(String(localized: words[item]))
        result.foregroundColor = Color.primary.opacity(1 - 0.44 * distance)
        if differentiate && distance < 0.5 { result.underlineStyle = .single }
        return result
    }
}
