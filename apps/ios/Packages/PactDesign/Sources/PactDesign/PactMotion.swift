// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The motion tokens of Pact (docs/DESIGN.md §2.5, docs/PLATFORM-STACK.md §4.4).
///
/// Each token is a spring with the stiffness and the damping ratio of the
/// standard motion scheme of Material 3. Thus the iOS and the Android
/// applications move with the same speed. No token bounces visibly: a
/// spatial token has the damping ratio 0.9 (an overshoot of less than 0.2 %),
/// and an effects token has the damping ratio 1 (no overshoot).
///
/// Use a spatial token for a change of position, size, or scale. Use an
/// effects token for a change of opacity or color. Use the fast tokens for
/// small elements and press responses, and the slow tokens only for the vault
/// entry. A review, a confirmation, or a result screen uses only the standard
/// tokens or no motion.
public enum PactMotion: CaseIterable, Sendable {
    case fastSpatial
    case spatial
    case slowSpatial
    case fastEffects
    case effects
    case slowEffects

    /// The stiffness of the spring, for a mass of 1.
    public var stiffness: Double {
        switch self {
        case .fastSpatial: 1400
        case .spatial: 700
        case .slowSpatial: 300
        case .fastEffects: 3800
        case .effects: 1600
        case .slowEffects: 800
        }
    }

    /// The damping ratio of the spring. A value of 1 does not overshoot.
    public var dampingRatio: Double {
        switch self {
        case .fastSpatial, .spatial, .slowSpatial: 0.9
        case .fastEffects, .effects, .slowEffects: 1
        }
    }

    /// The spring of the token.
    public var spring: Spring {
        Spring(mass: 1, stiffness: stiffness, damping: damping)
    }

    /// The animation of the token.
    public var animation: Animation {
        .spring(spring)
    }

    /// The animation of the token, or no animation when Reduce Motion is on.
    public func animation(reduceMotion: Bool) -> Animation? {
        reduceMotion ? nil : animation
    }

    /// A spring that continues the velocity of a gesture.
    ///
    /// `initialVelocity` is the speed of the value at the release, as a
    /// fraction of the distance to the target for each second. A positive
    /// value moves toward the target. A release with a high speed can
    /// overshoot the target; the view clamps the value.
    public func release(initialVelocity: Double) -> Animation {
        .interpolatingSpring(
            mass: 1,
            stiffness: stiffness,
            damping: damping,
            initialVelocity: initialVelocity
        )
    }

    private var damping: Double {
        2 * dampingRatio * stiffness.squareRoot()
    }
}

extension View {
    /// Changes the digits of a count with the system numeric transition.
    ///
    /// Use it only for a count, for example "Example 2 of 3" or a key
    /// generation. A code, an amount, an account number, or another critical
    /// value MUST change in one frame, with no transition (docs/DESIGN.md
    /// §2.5). `tools/test_mobile_motion.py` permits `numericText` only here,
    /// and permits a call of this modifier only in the reviewed files.
    public func countTransition<Value: Equatable>(
        _ value: Value,
        reduceMotion: Bool
    ) -> some View {
        contentTransition(reduceMotion ? .identity : .numericText())
            .animation(PactMotion.effects.animation(reduceMotion: reduceMotion), value: value)
    }
}
