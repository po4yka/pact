// SPDX-License-Identifier: MPL-2.0

import CoreFoundation

/// The same outline can be a head, a phone, a sheet or a clock.
struct WelcomeOutline: Equatable {
    let x: CGFloat
    let y: CGFloat
    let width: CGFloat
    let height: CGFloat
    let radius: CGFloat
    var scale: CGFloat
    let turn: CGFloat
    let pen: CGFloat

    init(
        _ x: CGFloat,
        _ y: CGFloat,
        _ width: CGFloat,
        _ height: CGFloat,
        _ radius: CGFloat,
        scale: CGFloat = 1,
        turn: CGFloat = 0,
        pen: CGFloat = 3
    ) {
        self.x = x
        self.y = y
        self.width = width
        self.height = height
        self.radius = radius
        self.scale = scale
        self.turn = turn
        self.pen = pen
    }

    func toward(_ other: Self, _ t: CGFloat) -> Self {
        Self(
            mix(x, other.x, t),
            mix(y, other.y, t),
            mix(width, other.width, t),
            mix(height, other.height, t),
            mix(radius, other.radius, t),
            scale: mix(scale, other.scale, t),
            turn: mix(turn, other.turn, t),
            pen: mix(pen, other.pen, t)
        )
    }
}

nonisolated func mix(_ a: CGFloat, _ b: CGFloat, _ t: CGFloat) -> CGFloat { a + (b - a) * t }

struct WelcomePose: Equatable {
    let step: WelcomeStep
    let cue: CGFloat

    init(_ step: WelcomeStep) {
        self.init(step, step == .ready ? CGFloat(step.cues.count) : 0)
    }

    init(_ step: WelcomeStep, _ cue: CGFloat) {
        self.step = step
        self.cue = cue
    }

    func beat(_ index: Int) -> CGFloat { min(1, max(0, cue - CGFloat(index - 1))) }
    var ring: CGFloat { beat(1) - beat(2) + beat(3) - beat(4) }

    func device(_ right: Bool) -> WelcomeOutline {
        let side: CGFloat = right ? 1 : -1
        switch step {
        case .meet:
            return WelcomeOutline(58 + side * (36 - 14 * beat(1)), 34, 20, 20, 10)
        case .compare:
            return phone(
                56 + side * (38 - 4 * beat(1)),
                turn: side * 15 * (1 - beat(1)),
                scale: 0.75
            )
        case .decide, .ready:
            if right { return WelcomeOutline(49, 60, 32, 32, 16) }
            return WelcomeOutline(30, 42, 46, 60, 7, turn: 12 * (beat(1) - 1))
        case .call:
            if right { return WelcomeOutline(95, 23, 37, 32, 10, scale: beat(6)) }
            return phone(45, turn: 6 * ring - 3 * (beat(2) - beat(3)))
        case .pair:
            return phone(90 + side * (67 - 9 * beat(1)), turn: side * 9 * (1 - beat(1)))
        case .request, .reply:
            return phone(90 + side * 58)
        case .expiry:
            if right { return WelcomeOutline(70, 52, 44, 44, 22) }
            return WelcomeOutline(26, 40, 46, 60, 7)
        case .practice:
            if right { return WelcomeOutline(90, 42, 43, 43, 21.5) }
            return WelcomeOutline(32, 42, 45, 34, 7)
        }
    }

    private func phone(_ x: CGFloat, turn: CGFloat = 0, scale: CGFloat = 1) -> WelcomeOutline {
        WelcomeOutline(x, 42, 44, 68, 9, scale: scale, turn: turn)
    }

    func hasPhone(_ right: Bool) -> Bool {
        switch step {
        case .compare, .pair, .request, .reply: true
        case .call: !right
        default: false
        }
    }

    var sheet: Bool { step == .decide || step == .ready }

    var fold: CGFloat {
        switch step {
        case .pair: -1
        case .reply: 1
        default: 0
        }
    }

    /// The match seal travels into the first phone. Its check becomes the flap.
    func packet() -> WelcomeOutline? {
        if step == .pair { return WelcomeOutline(90, 42, 32, 32, 16, scale: beat(5)) }
        guard step == .request || step == .reply else { return nil }
        let direction: CGFloat = step == .reply ? -1 : 1
        let flight = beat(3) - beat(4)
        let scale = 1 + 0.44 * flight
        let x = 90 + direction * 58 * (beat(3) + beat(4) - 1)
        let y = 42 - 6 * flight
        if step == .request {
            return WelcomeOutline(
                x - 2 * scale,
                y - 5 * beat(1) * scale,
                28,
                20,
                4,
                scale: scale,
                pen: 2.5
            )
        }
        return WelcomeOutline(x, y, 25, 31, 4, scale: scale, pen: 2.4)
    }
}

struct WelcomeFrame: Equatable {
    let start: WelcomePose
    let end: WelcomePose
    let t: CGFloat

    init(_ start: WelcomePose, _ end: WelcomePose? = nil, _ t: CGFloat = 0) {
        self.start = start
        self.end = end ?? start
        self.t = t
    }

    func device(_ right: Bool) -> WelcomeOutline {
        let a = start.device(right)
        return start == end ? a : a.toward(end.device(right), t)
    }

    private var paperWeight: CGFloat {
        (start.sheet ? 1 - t : 0) + (end.sheet ? t : 0)
    }

    var sceneOpacity: CGFloat { max(0, 1 - 2 * paperWeight) }
    var paperOpacity: CGFloat { paperWeight * paperWeight }

    var paperTravel: CGFloat {
        let a = start.step == .decide ? 1 - start.beat(2) : 0
        let b = end.step == .decide ? 1 - end.beat(2) : 0
        return 0.72 * (a + (b - a) * t)
    }

    var outgoing: CGFloat { start.sheet && end.sheet ? 1 : max(0, 1 - 2 * t) }
    var incoming: CGFloat { start.sheet && end.sheet ? 0 : max(0, 2 * t - 1) }

    var mark: CGFloat {
        mix(start.step == .practice ? 1 : 0, end.step == .practice ? 1 : 0, t)
    }

    static func between(_ a: WelcomePose, _ b: WelcomePose, _ t: CGFloat) -> Self {
        if t <= 0 { return Self(a) }
        if t >= 1 { return Self(b) }
        if a.step == b.step {
            return Self(WelcomePose(a.step, mix(a.cue, b.cue, t)))
        }
        return Self(a, b, t)
    }
}
