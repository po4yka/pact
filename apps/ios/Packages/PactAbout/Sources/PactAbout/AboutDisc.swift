// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// A button gives VoiceOver and keyboard users the same demonstration as a drag.
struct AboutDisc: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @GestureState private var drag: CGFloat?
    @State private var expanded = false

    var size: CGFloat = 144

    var body: some View {
        VStack(spacing: 12) {
            Button(action: activate) {
                SplitDisc(stage: 0, separation: drag ?? (expanded ? 1 : 0))
                    .animation(
                        reduceMotion || drag != nil ? nil : .smooth(duration: 0.26),
                        value: drag
                    )
                    .frame(width: size, height: size)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .simultaneousGesture(horizontalDrag, isEnabled: !reduceMotion)
            .accessibilityLabel(Text("Split disc", bundle: .module))
            .accessibilityHint(hint)
            .accessibilityValue(
                expanded
                    ? Text("Halves apart", bundle: .module)
                    : Text("Halves side by side", bundle: .module)
            )
            Text(
                "The Pact symbol is a split token. Each person keeps one half. The lines match when the halves are side by side.",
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
        .onChange(of: reduceMotion) { expanded = false }
        .onDisappear { expanded = false }
    }

    private var instruction: Text {
        if !reduceMotion { return Text("Tap or drag the disc sideways.", bundle: .module) }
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

    private var horizontalDrag: some Gesture {
        DragGesture(minimumDistance: 10).updating($drag) { value, state, _ in
            state = Self.separation(for: value.translation)
        }
    }

    static func separation(for translation: CGSize) -> CGFloat? {
        guard abs(translation.width) > abs(translation.height) else { return nil }
        return min(abs(translation.width) / 56, 1)
    }

    private func activate() {
        if reduceMotion {
            expanded.toggle()
            return
        }
        guard !expanded, drag == nil else { return }
        withAnimation(.smooth(duration: 0.18)) {
            expanded = true
        } completion: {
            withAnimation(.smooth(duration: 0.26)) { expanded = false }
        }
    }
}
