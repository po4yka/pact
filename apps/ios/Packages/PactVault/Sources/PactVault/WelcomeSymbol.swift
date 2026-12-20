// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

extension WelcomeStep {
    /// Time to read each pose in milliseconds. Only the shared springs move the paths.
    var cues: [Int] {
        switch self {
        case .meet, .compare: [60, 330]
        case .decide, .ready: [50, 260]
        case .call: [120, 260, 270, 260, 350, 320]
        case .pair: [200, 430, 330, 330, 480]
        case .request: [240, 490, 490, 470, 370]
        case .reply: [210, 430, 490, 420, 400]
        case .expiry: [180, 410, 440, 440, 440]
        case .practice: [180, 340]
        }
    }
}

/// Keep the last poses so a new tap can redirect a spring that is still moving.
struct WelcomeTrack {
    private var poses: [WelcomePose]
    private(set) var cursor = 0
    private var stride = 1
    private var retracing = false

    init(_ pose: WelcomePose) { poses = [pose] }

    var current: WelcomePose { poses[poses.count - 1] }

    /// A return follows the same curve back before it completes an unfinished pose.
    mutating func advance(_ pose: WelcomePose) {
        if poses.count > 1, pose.step != current.step, poses[poses.count - 2].step == pose.step {
            let previous = poses[poses.count - 2]
            retracing = !(retracing && poses.count == 2)
            poses = previous == pose ? [current, previous] : [current, previous, pose]
            stride = -stride
            cursor += stride * (poses.count - 1)
            return
        }
        poses.append(pose)
        if poses.count > WelcomeStep.allCases.count {
            poses.removeFirst()
            retracing = false
        }
        cursor += stride
    }

    func frame(at position: CGFloat) -> WelcomeFrame {
        let last = poses.count - 1
        let distance = CGFloat(stride) * (position - CGFloat(cursor))
        let index = min(CGFloat(last), max(0, CGFloat(last) + distance))
        let left = Int(index)
        if retracing && left == 0 {
            return WelcomeFrame.between(poses[1], poses[0], 1 - index)
        }
        return WelcomeFrame.between(poses[left], poses[min(last, left + 1)], index - CGFloat(left))
    }
}

struct WelcomeComposition<Content: View>: View {
    let content: (WelcomeFrame) -> Content
    let step: WelcomeStep
    let active: Bool
    let manual: Bool
    let progress: WelcomePlayback
    private var paused: Bool { progress.paused && step.sceneIndex != nil }
    @State private var track: WelcomeTrack

    init(
        step: WelcomeStep,
        active: Bool,
        manual: Bool,
        progress: WelcomePlayback,
        @ViewBuilder content: @escaping (WelcomeFrame) -> Content
    ) {
        self.content = content
        self.step = step
        self.active = active
        self.manual = manual
        self.progress = progress
        let end = WelcomePose(step, CGFloat(step.cues.count))
        let saved = progress.cue.map { WelcomePose(step, $0) }
        let pose = manual ? end : saved ?? (progress.paused ? end : WelcomePose(step))
        _track = State(initialValue: WelcomeTrack(pose))
    }

    private struct Playback: Equatable {
        let step: WelcomeStep
        let active: Bool
        let manual: Bool
        let paused: Bool
    }

    var body: some View {
        let playback = Playback(step: step, active: active, manual: manual, paused: paused)
        let end = WelcomePose(step, CGFloat(step.cues.count))
        let visible = manual ? WelcomeTrack(end) : track
        WelcomeContent(track: visible, position: CGFloat(visible.cursor), content: content)
            .task(id: playback) {
                if manual {
                    progress.cue = end.cue
                    track = WelcomeTrack(end)
                    return
                }
                if track.current.step != step {
                    let settle =
                        paused || step.rawValue < track.current.step.rawValue
                    advance(settle ? end : WelcomePose(step))
                }
                progress.cue = track.current.cue
                guard active && !paused else { return }
                let waits = step.cues
                do {
                    while track.current.cue < end.cue {
                        let interval = waits[Int(track.current.cue)]
                        let duration = progress.remaining(interval)
                        try await Task.sleep(for: .milliseconds(duration))
                        try Task.checkCancellation()
                        guard progress.didWait(duration, interval: interval) else { continue }
                        advance(WelcomePose(step, track.current.cue + 1))
                        progress.cue = track.current.cue
                    }
                } catch { return }
            }
    }

    private func advance(_ pose: WelcomePose) {
        withAnimation(PactMotion.spatial.animation) { track.advance(pose) }
    }
}

private struct WelcomeContent<Content: View>: View, Animatable {
    let track: WelcomeTrack
    var position: CGFloat
    let content: (WelcomeFrame) -> Content

    nonisolated var animatableData: CGFloat {
        get { position }
        set { position = newValue }
    }

    var body: some View {
        content(track.frame(at: position)).transaction { $0.animation = nil }
    }
}

struct WelcomeStory: View {
    let frame: WelcomeFrame
    let step: WelcomeStep
    let pressed: WelcomeDestination?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            WelcomeDrawing(frame: frame)
                .frame(width: 208, height: 84)
                .mask(alignment: .leading) {
                    if step == .practice {
                        HStack(spacing: 0) {
                            slot(.codes).frame(width: 60)
                            slot(.vault).frame(width: 60)
                            slot(.replies)
                        }
                    } else {
                        Rectangle()
                    }
                }
                .foregroundStyle(.primary)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    Text(vaultText("Both phones show the same sample code. 2, 4, 7."))
                )
                .accessibilityHidden(step != .pair)
            WelcomeText(type: WelcomeTypography(frame))
            if step.rawValue <= WelcomeStep.ready.rawValue {
                Text(
                    vaultText(
                        "How can you check a request for money? This example does not link phones or send requests."
                    )
                )
                .font(.body)
                .fixedSize(horizontal: false, vertical: true)
                .opacity(step == .ready ? 1 : 0)
                .accessibilityHidden(step != .ready)
            }
        }
    }

    private func slot(_ destination: WelcomeDestination) -> some View {
        Rectangle()
            .opacity(pressed == nil || pressed == destination ? 1 : 0.48)
            .animation(PactMotion.fastEffects.animation(reduceMotion: reduceMotion), value: pressed)
    }
}

private struct WelcomeDrawing: View {
    let frame: WelcomeFrame

    var body: some View {
        Canvas { context, size in
            context.scaleBy(x: size.width / 208, y: size.height / 84)
            WelcomeInk(context: context).draw(frame)
        }
        .opacity(Double(frame.sceneOpacity))
        .overlay(alignment: .leading) {
            SplitDisc(stage: 0, separation: frame.paperTravel)
                .frame(width: 84, height: 84)
                .opacity(Double(frame.paperOpacity))
        }
        .overlay(alignment: .leading) {
            let circle = frame.device(true)
            PactMark().frame(width: 52, height: 52)
                .padding(.leading, 64)
                .offset(x: circle.x - 90, y: circle.y - 42)
                .opacity(Double(frame.mark))
        }
    }
}

/// Each glyph uses a local origin. The two phones keep their positions across scenes.
struct WelcomeInk {
    var context: GraphicsContext
    func tint(_ amount: CGFloat) -> Self {
        var local = self
        local.context.opacity = Double(amount)
        return local
    }

    func at(_ x: CGFloat, _ y: CGFloat, scale: CGFloat = 1, turn: CGFloat = 0) -> Self {
        var local = self
        local.context.translateBy(x: x, y: y)
        local.context.scaleBy(x: scale, y: scale)
        local.context.rotate(by: .degrees(Double(turn)))
        return local
    }

    func stroke(_ path: Path, width: CGFloat = 3) {
        context.stroke(
            path,
            with: .foreground,
            style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round)
        )
    }

    func line(_ coordinates: CGFloat..., width: CGFloat = 3) {
        var path = Path()
        path.move(to: CGPoint(x: coordinates[0], y: coordinates[1]))
        for i in stride(from: 2, to: coordinates.count, by: 2) {
            path.addLine(to: CGPoint(x: coordinates[i], y: coordinates[i + 1]))
        }
        stroke(path, width: width)
    }

    func box(_ width: CGFloat, _ height: CGFloat, radius: CGFloat, pen: CGFloat = 3) {
        let rect = CGRect(x: -width / 2, y: -height / 2, width: width, height: height)
        let path = Path(roundedRect: rect, cornerRadius: radius)
        context.fill(path, with: .color(Color(uiColor: .systemBackground)))
        stroke(path, width: pen)
    }

    func arc(_ radius: CGFloat, from: Double, to: Double, pen: CGFloat = 3) {
        var path = Path()
        path.addArc(
            center: .zero,
            radius: radius,
            startAngle: .degrees(from),
            endAngle: .degrees(to),
            clockwise: false
        )
        stroke(path, width: pen)
    }

    func dot(_ x: CGFloat, _ y: CGFloat, radius: CGFloat = 2) {
        let rect = CGRect(x: x - radius, y: y - radius, width: 2 * radius, height: 2 * radius)
        context.fill(Path(ellipseIn: rect), with: .foreground)
    }
}
