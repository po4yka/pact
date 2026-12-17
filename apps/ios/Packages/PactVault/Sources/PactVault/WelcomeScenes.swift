// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

extension WelcomeInk {
    func draw(_ frame: WelcomeFrame) {
        for right in [false, true] {
            let shape = frame.device(right)
            guard shape.scale > 0 else { continue }
            let glyph = at(shape.x, shape.y, scale: shape.scale, turn: shape.turn)
            let outline = right ? 1 - frame.mark : 1
            if outline > 0 {
                glyph.tint(outline).box(
                    shape.width,
                    shape.height,
                    radius: shape.radius,
                    pen: shape.pen
                )
            }
            let bars: CGFloat
            if frame.start.hasPhone(right) && frame.end.hasPhone(right) {
                bars = 1
            } else if frame.start.hasPhone(right) {
                bars = frame.outgoing
            } else {
                bars = frame.end.hasPhone(right) ? frame.incoming : 0
            }
            if bars > 0 {
                let y = shape.height / 2 - 7
                glyph.tint(bars).line(-5, -y, 5, -y, width: 2.5)
                glyph.tint(bars).line(-6, y, 6, y, width: 2.5)
            }
            if frame.outgoing > 0 { glyph.tint(frame.outgoing).details(frame.start, right) }
            if frame.incoming > 0 { glyph.tint(frame.incoming).details(frame.end, right) }
        }
        if frame.outgoing > 0 { tint(frame.outgoing).accents(frame.start) }
        if frame.incoming > 0 { tint(frame.incoming).accents(frame.end) }
        packet(frame)
    }

    private func details(_ pose: WelcomePose, _ right: Bool) {
        switch pose.step {
        case .meet: at(0, 30).arc(17, from: 180, to: 360)
        case .compare, .request, .reply: break
        case .decide, .ready:
            if right {
                if pose.beat(2) > 0 { at(0, 0, scale: pose.beat(2)).check() }
            } else {
                paper()
            }
        case .call:
            if right { question() } else { voice(pose) }
        case .pair:
            code()
            let half = 3 * pose.beat(2) + 10 * pose.beat(5)
            let x = 10 * (pose.beat(3) + pose.beat(4) - 1) * (1 - pose.beat(5))
            if half > 0 { line(x - half, 12, x + half, 12, width: 2) }
        case .expiry:
            if right {
                if pose.beat(2) > 0 { at(0, 0, scale: pose.beat(2)).hands(pose) }
            } else {
                paper()
                if pose.beat(1) > 0 { at(-5, 10, scale: pose.beat(1)).check() }
            }
        case .practice:
            if !right && pose.beat(1) > 0 { at(0, 0, scale: pose.beat(1)).code() }
        }
    }

    private func check() { line(-7, 0, -2, 5, 8, -6) }

    private func paper() {
        line(-13, -17, 12, -17)
        line(-13, -7, 3, -7)
    }

    private func hands(_ pose: WelcomePose) {
        line(0, 0, -7, -4)
        let angle = 90 * (pose.beat(3) + pose.beat(4) + pose.beat(5) - 3)
        at(0, 0, turn: angle).line(0, 0, 0, -14)
        dot(0, 0, radius: 2.4)
    }

    private func voice(_ pose: WelcomePose) {
        for i in -2...2 {
            let height: CGFloat = [5, 10, 16, 8, 4][i + 2]
            let extent = (height + pose.ring * (i.isMultiple(of: 2) ? -3 : 5)) * (1 - pose.beat(5))
            let x = CGFloat(i) * 6
            line(x, -extent, x, max(0.1, extent))
        }
    }

    private func question() {
        line(-7, 16, -14, 21, -14, 15)
        at(0, -4).arc(5, from: 190, to: 435, pen: 2.6)
        line(1.3, 0.8, 0, 3, width: 2.6)
        dot(0, 9, radius: 1.6)
    }

    private func code() {
        line(-13, -5, -7, -5, -7, 0, -13, 0, -13, 5, -7, 5, width: 2)
        line(-3, -5, -3, 0, 3, 0, width: 2)
        line(3, -5, 3, 5, width: 2)
        line(7, -5, 13, -5, 9, 5, width: 2)
    }

    private func accents(_ pose: WelcomePose) {
        switch pose.step {
        case .meet where pose.beat(2) > 0:
            let greeting = at(58, 17, scale: pose.beat(2))
            greeting.line(0, 0, 0, -8)
            greeting.line(-7, 3, -12, -2)
            greeting.line(7, 3, 12, -2)
        case .compare where pose.beat(2) > 0:
            let equal = at(56, 42, scale: pose.beat(2))
            equal.line(-8, -4, 8, -4)
            equal.line(-8, 4, 8, 4)
        case .call where pose.ring > 0:
            for side: CGFloat in [-1, 1] {
                let waves = at(45, 42, turn: side > 0 ? 0 : 180)
                let extent = 22 * Double(pose.ring)
                for radius: CGFloat in [32, 40] { waves.arc(radius, from: -extent, to: extent) }
            }
        case .request, .reply:
            guard pose.beat(4) > 0 else { return }
            let route = at(90, 42, turn: pose.step == .reply ? 180 : 0)
            for x: CGFloat in [-25, -14, -3] { route.dot(x, 0, radius: 2 * pose.beat(4)) }
            if pose.beat(5) > 0 {
                let arrow = route.at(16, 0, scale: pose.beat(5))
                arrow.line(-8, 0, 9, 0)
                arrow.line(2, -7, 9, 0, 2, 7)
            }
        case .practice where pose.beat(2) > 0:
            let answer = at(131 + 17 * pose.beat(2), 42, scale: pose.beat(2))
            answer.line(-6, 15, -15, 22, -15, 10)
            answer.box(44, 34, radius: 9)
            answer.check()
        default: break
        }
    }

    /// Match the three points of the check, envelope flap and header of the reply.
    private func packet(_ frame: WelcomeFrame) {
        let t = frame.t
        var shape: WelcomeOutline
        let fold: CGFloat
        switch (frame.start.packet(), frame.end.packet()) {
        case (.some(let a), .some(let b)):
            shape = a.toward(b, t)
            fold = mix(frame.start.fold, frame.end.fold, t)
        case (.some(let a), .none):
            shape = a
            shape.scale *= 1 - t
            fold = frame.start.fold
        case (.none, .some(let b)):
            shape = b
            shape.scale *= t
            fold = frame.end.fold
        case (.none, .none): return
        }
        guard shape.scale > 0 else { return }
        let item = at(shape.x, shape.y, scale: shape.scale)
        item.box(shape.width, shape.height, radius: shape.radius, pen: shape.pen)
        let match = max(0, -fold)
        let reply = max(0, fold)
        item.line(
            -12 + 5 * match + 5 * reply,
            -7 + 7 * match - 2 * reply,
            -2 * match,
            1 + 4 * match - 10 * reply,
            12 - 4 * match - 6 * reply,
            -7 + match - 2 * reply,
            width: 2.3 + 0.7 * match - 0.3 * reply
        )
        if frame.outgoing > 0 { item.tint(frame.outgoing).stamp(frame.start) }
        if frame.incoming > 0 { item.tint(frame.incoming).stamp(frame.end) }
    }

    private func stamp(_ pose: WelcomePose) {
        if pose.step == .request && pose.beat(1) > 0 {
            let lock = at(9, 11 + 5 * pose.beat(1), scale: pose.beat(1))
            let lift = 5 * (1 - pose.beat(2))
            lock.context.fill(
                Path(
                    roundedRect: CGRect(x: -8, y: -16 - lift, width: 16, height: 17 + lift),
                    cornerRadius: 8
                ),
                with: .color(Color(uiColor: .systemBackground))
            )
            lock.at(0, -8 - lift).arc(4.5, from: 180, to: 360, pen: 2.4)
            lock.line(-4.5, -8 - lift, -4.5, -4, width: 2.4)
            lock.line(4.5, -8 - lift, 4.5, -5 - lift, width: 2.4)
            lock.box(16, 12, radius: 3, pen: 2.4)
            lock.dot(0, 0, radius: 1.5)
        }
        guard pose.step == .reply else { return }
        if pose.beat(1) > 0 {
            at(-6, -1, scale: pose.beat(1)).line(-2, 4, 2, -3, 3, 2, 7, -1, width: 2)
        }
        if pose.beat(2) > 0 {
            let seal = at(7, 9, scale: pose.beat(2))
            seal.box(20, 20, radius: 10, pen: 2.5)
            seal.line(-3.5, -3.5, 3.5, 3.5, width: 2.3)
            seal.line(-3.5, 3.5, 3.5, -3.5, width: 2.3)
        }
    }
}
