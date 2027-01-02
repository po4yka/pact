// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactDesign
import SwiftUI

/// Keep only lesson progress across automatic entry checks.
@Observable final class WelcomePlayback {
    var paused: Bool
    var ticks = 0
    @ObservationIgnored var cue: CGFloat?
    @ObservationIgnored private(set) var elapsed = 0

    func remaining(_ interval: Int) -> Int { min(20, interval - elapsed) }

    func didWait(_ duration: Int, interval: Int) -> Bool {
        elapsed += duration
        if elapsed < interval { return false }
        elapsed = 0
        return true
    }

    init(paused: Bool = false) { self.paused = paused }
}

enum WelcomeDestination { case codes, vault, replies }

struct Welcome: View {
    let step: WelcomeStep
    let progress: WelcomePlayback
    let select: (WelcomeStep?) -> Void
    let practice: (WelcomePractice) -> Void
    var mode: String?
    var replay = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.scenePhase) private var phase
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var scroll = ScrollPosition(edge: .top)
    private var paused: Bool { progress.paused }
    @State private var leaving = false
    @GestureState private var pressed: WelcomeDestination?

    private var manual: Bool { reduceMotion || voiceOver }
    private var active: Bool { phase == .active && !leaving }
    private var page: WelcomeStep { manual && step.opening ? .ready : step }

    var body: some View {
        GeometryReader { bounds in
            ScrollView {
                WelcomeComposition(
                    step: page,
                    active: active,
                    manual: manual,
                    progress: progress
                ) { frame in
                    VStack(alignment: .leading, spacing: 0) {
                        controls(frame).frame(minHeight: 52)
                        Spacer(minLength: 28)
                        WelcomeStory(frame: frame, step: page, pressed: manual ? nil : pressed)
                        if page.opening || page == .ready, let mode {
                            Text(verbatim: mode)
                                .font(.callout)
                                .fixedSize(horizontal: false, vertical: true)
                                .padding(.top, 12)
                                .opacity(page == .ready ? 1 : 0)
                                .accessibilityHidden(page != .ready)
                        }
                        Spacer(minLength: 32)
                        footer(frame).frame(minHeight: 122, alignment: .bottom)
                    }
                }
                .allowsHitTesting(!leaving)
                .padding(.horizontal, 26)
                .padding(.top, 8)
                .padding(.bottom, 22)
                .frame(maxWidth: 500, minHeight: bounds.size.height)
                .frame(maxWidth: .infinity)
            }
            .simultaneousGesture(
                TapGesture().onEnded { go(.ready) },
                isEnabled: page.opening
            )
            .scrollPosition($scroll)
            .onChange(of: page) { scroll.scrollTo(edge: .top) }
        }
        .readingPane()
        .toolbar(.hidden, for: .tabBar)
        .background(Color(uiColor: .systemBackground))
        .task(id: active && !manual ? step : nil) {
            guard active, let beat = step.beat else { return }
            if manual { select(.ready); return }
            do {
                try await Task.sleep(for: beat)
                try Task.checkCancellation()
                select(step.next)
            } catch { return }
        }
        .accessibilityAction(.escape) { go(page.previous) }
    }

    private func go(_ next: WelcomeStep?, exercise: WelcomePractice? = nil) {
        guard active else { return }
        if let next {
            select(next)
            return
        }
        leaving = true
        select(nil)
        if let exercise { practice(exercise) }
    }

    private func press(_ destination: WelcomeDestination) -> some Gesture {
        DragGesture(minimumDistance: 0).updating($pressed) { _, target, _ in
            target = destination
        }
    }

    private func controls(_ frame: WelcomeFrame) -> some View {
        let back = WelcomeControl.back.visibility(frame)
        let brand = WelcomeControl.brand.visibility(frame)
        let skip = WelcomeControl.skip.visibility(frame)
        return HStack(spacing: 12) {
            ZStack(alignment: .leading) {
                if brand > 0 {
                    Group {
                        if textSize.isAccessibilitySize && skip > 0 {
                            PactMark().frame(width: 28, height: 28)
                        } else {
                            Text(vaultText("Pact")).font(.title2.bold())
                        }
                    }
                    .controlAppearance(brand, offset: -6)
                }
                if back > 0 {
                    sceneButton("chevron.backward", label: vaultText("Back")) { go(.expiry) }
                        .controlMotion(back, offset: -6, active: page == .practice)
                }
            }
            Spacer(minLength: 4)
            if skip > 0 {
                Button {
                    go(nil)
                } label: {
                    HStack(spacing: 6) {
                        if frame.mark > 0 {
                            PactMark().frame(width: 28, height: 28)
                                .opacity(Double(frame.mark))
                        }
                        Text(replay ? vaultText("Close") : vaultText("Go to vault")).font(.headline)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .frame(minHeight: 44)
                }
                .buttonStyle(.plain)
                .simultaneousGesture(press(.vault), isEnabled: page == .practice && !manual)
                .controlMotion(skip, offset: -8, active: page.previous != nil)
            }
        }
    }

    private func footer(_ frame: WelcomeFrame) -> some View {
        ZStack(alignment: .bottom) {
            if let index = page.sceneIndex ?? frame.start.step.sceneIndex
                ?? frame.end.step.sceneIndex
            {
                navigation(index, frame: frame)
            }
            if page.opening || frame.start.step == .ready || frame.end.step == .ready {
                actions(.ready, frame: frame)
            } else if frame.start.step == .practice || frame.end.step == .practice {
                actions(.practice, frame: frame)
            }
        }
    }

    private func navigation(_ index: Int, frame: WelcomeFrame) -> some View {
        let current = page.sceneIndex != nil
        let arrows = WelcomeControl.arrows.visibility(frame)
        let playback = WelcomeControl.playback.visibility(frame)
        return VStack(spacing: 16) {
            WelcomeMeter(
                index: index,
                progress: progress,
                playing: current && active && !manual && !paused,
                manual: manual
            ) {
                go(page.next)
            }
            .controlAppearance(WelcomeControl.meter.visibility(frame), offset: 8)
            HStack(spacing: 8) {
                sceneButton("chevron.backward", label: vaultText("Back")) { go(page.previous) }
                    .controlMotion(arrows, offset: 14, active: current)
                Spacer(minLength: 0)
                if manual {
                    Text(vaultText("Example · \(index + 1) of \(WelcomeStep.scenes.count)"))
                        .font(.subheadline)
                } else {
                    playbackButton
                        .controlMotion(playback, offset: 10, active: current)
                }
                Spacer(minLength: 0)
                sceneButton("chevron.forward", label: vaultText("Next scene")) { go(page.next) }
                    .controlMotion(arrows, offset: 14, active: current)
            }
        }
    }

    private var playbackButton: some View {
        let title = Text(paused ? vaultText("Play") : vaultText("Pause"))
        let icon = Image(systemName: paused ? "play.fill" : "pause.fill")
        return Button {
            progress.paused.toggle()
        } label: {
            ZStack {
                Group {
                    if textSize.isAccessibilitySize {
                        icon
                    } else {
                        Label {
                            title
                        } icon: {
                            icon
                        }
                    }
                }
                .font(.headline)
                .frame(minWidth: 90, minHeight: 44)
                .id(paused)
                .transition(OpacityTransition())
            }
            .animation(PactMotion.effects.animation, value: paused)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
    }

    private func sceneButton(
        _ symbol: String,
        label: LocalizedStringResource,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.headline)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        .controlSize(.large)
        .accessibilityLabel(Text(label))
    }

    private func actions(_ step: WelcomeStep, frame: WelcomeFrame) -> some View {
        let last = step == .practice
        return VStack(spacing: 10) {
            Button {
                if last {
                    go(nil, exercise: .codes)
                } else {
                    go(.call)
                }
            } label: {
                actionLabel(last ? vaultText("Try sample codes") : vaultText("See an example"))
            }
            .simultaneousGesture(press(.codes), isEnabled: last && !manual)
            .buttonStyle(.borderedProminent)
            .tint(Color(uiColor: .label))
            .foregroundStyle(Color(uiColor: .systemBackground))
            .controlMotion(
                WelcomeControl.primary.visibility(frame),
                offset: 14,
                active: page == step
            )
            Button {
                go(nil, exercise: last ? .replies : nil)
            } label: {
                actionLabel(last ? vaultText("Read a sample reply") : vaultText("Go to vault"))
            }
            .simultaneousGesture(press(.replies), isEnabled: last && !manual)
            .buttonStyle(.bordered)
            .tint(.primary)
            .controlMotion(
                WelcomeControl.secondary.visibility(frame),
                offset: 18,
                active: page == step
            )
        }
        .controlSize(.large)
    }

    private func actionLabel(_ title: LocalizedStringResource) -> some View {
        Text(title).font(.headline).fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, minHeight: 28)
    }

}

/// Each segment measures eight seconds of reading time. A pause keeps the fraction.
private struct WelcomeMeter: View {
    let index: Int
    let progress: WelcomePlayback
    let playing: Bool
    let manual: Bool
    let finish: () -> Void

    private struct Clock: Equatable {
        let index: Int
        let playing: Bool
    }

    var body: some View {
        HStack(spacing: 5) {
            ForEach(WelcomeStep.scenes.indices, id: \.self) { item in
                Capsule().fill(.primary.opacity(0.16))
                    .overlay(alignment: .leading) {
                        GeometryReader { proxy in
                            Capsule().fill(.primary)
                                .frame(width: proxy.size.width * fraction(item))
                                .animation(
                                    PactMotion.fastSpatial.animation(reduceMotion: manual),
                                    value: fraction(item)
                                )
                        }
                    }
                    .frame(height: 4)
            }
        }
        .accessibilityHidden(true)
        .task(id: Clock(index: index, playing: playing)) {
            guard playing else { return }
            do {
                while progress.ticks < 160 {
                    try await Task.sleep(for: .milliseconds(50))
                    try Task.checkCancellation()
                    progress.ticks += 1
                }
                finish()
            } catch { return }
        }
    }

    private func fraction(_ item: Int) -> CGFloat {
        if item == index { return max(0.06, CGFloat(progress.ticks) / 160) }
        return item < index ? 1 : 0
    }
}
