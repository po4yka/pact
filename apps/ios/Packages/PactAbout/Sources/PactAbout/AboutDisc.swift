// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// A button gives VoiceOver and keyboard users the same demonstration as a drag.
struct AboutDisc: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @GestureState private var dragging = false
    @State private var separation: CGFloat = 0
    @State private var released = false
    @State private var moved = false
    @State private var expanded = false

    var size: CGFloat = 144

    var body: some View {
        VStack(spacing: 12) {
            Button(action: activate) {
                SplitDisc(stage: 0, separation: reduceMotion ? (expanded ? 1 : 0) : separation)
                    .frame(width: size, height: size)
                    .contentShape(.circle)
            }
            .buttonStyle(DiscPressStyle())
            .simultaneousGesture(horizontalDrag, isEnabled: !reduceMotion)
            .accessibilityLabel(Text("Split Pact seal", bundle: .module))
            .accessibilityHint(hint)
            .accessibilityValue(
                expanded
                    ? Text("Halves apart", bundle: .module)
                    : Text("Halves aligned", bundle: .module)
            )
            Text(
                "The cut and the seal show how the two halves of an agreement fit together. In Pact, you and your contact compare codes.",
                bundle: .module
            )
            .fixedSize(horizontal: false, vertical: true)
            instruction
                .font(.callout.weight(.medium))
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityHidden(true)
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .onChange(of: dragging) { _, active in
            guard !active else { return }
            if !released { settle(initialVelocity: 0) }
            released = false
            Task { moved = false }
        }
        .onChange(of: reduceMotion) { reset() }
        .onDisappear { reset() }
    }

    private var instruction: Text {
        if !reduceMotion { return Text("Tap the seal or drag it sideways.", bundle: .module) }
        return expanded
            ? Text("Tap to bring the halves back.", bundle: .module)
            : Text("Tap to move the halves apart.", bundle: .module)
    }

    private var hint: Text {
        if !reduceMotion { return Text("Moves the halves apart and back.", bundle: .module) }
        return expanded
            ? Text("Bring the halves back", bundle: .module)
            : Text("Move the halves apart", bundle: .module)
    }

    /// The finger moves the halves directly. The release continues its speed.
    /// A drag that ends on the seal does not also count as a tap: `moved`
    /// stays set until the button has handled the same touch. Each new drag
    /// clears `released`, whatever order the two end callbacks have.
    private var horizontalDrag: some Gesture {
        DragGesture(minimumDistance: 10)
            .updating($dragging) { _, state, _ in state = true }
            .onChanged { value in
                moved = true
                released = false
                guard let next = Self.separation(for: value.translation) else { return }
                var direct = Transaction()
                direct.disablesAnimations = true
                withTransaction(direct) { separation = next }
            }
            .onEnded { value in
                released = true
                settle(
                    initialVelocity: Self.releaseVelocity(
                        translation: value.translation,
                        velocity: value.velocity,
                        separation: separation
                    )
                )
            }
    }

    /// The horizontal distance that separates the halves completely.
    static let travel: CGFloat = 56

    /// The largest release speed, in separations for each second, as on Android.
    static let maxReleaseSpeed: CGFloat = 30

    static func separation(for translation: CGSize) -> CGFloat? {
        guard abs(translation.width) > abs(translation.height) else { return nil }
        return min(abs(translation.width) / travel, 1)
    }

    /// The speed of the separation at the release, as a fraction of the
    /// distance to rest for each second. A positive value moves to rest.
    static func releaseVelocity(
        translation: CGSize,
        velocity: CGSize,
        separation: CGFloat
    ) -> Double {
        guard separation > 0.01, abs(translation.width) > abs(translation.height) else { return 0 }
        let outward: CGFloat = translation.width < 0 ? -velocity.width : velocity.width
        var rate = min(max(outward / travel, -maxReleaseSpeed), maxReleaseSpeed)
        if abs(translation.width) >= travel, rate > 0 { rate = 0 }
        return Double(-rate / separation)
    }

    private func settle(initialVelocity: Double) {
        guard !reduceMotion else { return }
        withAnimation(PactMotion.spatial.release(initialVelocity: initialVelocity)) {
            separation = 0
        }
    }

    private func reset() {
        expanded = false
        separation = 0
    }

    private func activate() {
        if reduceMotion {
            expanded.toggle()
            return
        }
        guard !dragging, !moved else { return }
        withAnimation(PactMotion.fastSpatial.animation) {
            separation = 1
        } completion: {
            guard !dragging else { return }
            withAnimation(PactMotion.spatial.animation) { separation = 0 }
        }
    }
}

/// The seal sinks slightly while the finger is on it, as a system button
/// highlights. With Reduce Motion on, the seal dims instead.
private struct DiscPressStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        let pressed = configuration.isPressed
        configuration.label
            .animation(PactMotion.fastSpatial.animation(reduceMotion: reduceMotion)) { label in
                label
                    .scaleEffect(pressed && !reduceMotion ? 0.94 : 1)
                    .opacity(pressed && reduceMotion ? 0.6 : 1)
            }
    }
}
