// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing

@testable import PactDesign

@Suite struct PactMotionTests {
    /// The values of `MotionScheme.standard()` in Material 3 1.5.0.
    @Test func theTokensMatchTheStandardMotionSchemeOfAndroid() {
        let expected: [PactMotion: (stiffness: Double, dampingRatio: Double)] = [
            .fastSpatial: (1400, 0.9),
            .spatial: (700, 0.9),
            .slowSpatial: (300, 0.9),
            .fastEffects: (3800, 1),
            .effects: (1600, 1),
            .slowEffects: (800, 1),
        ]
        #expect(expected.count == PactMotion.allCases.count)
        for token in PactMotion.allCases {
            #expect(token.stiffness == expected[token]?.stiffness)
            #expect(token.dampingRatio == expected[token]?.dampingRatio)
        }
    }

    @Test(arguments: PactMotion.allCases)
    func noTokenOvershootsVisibly(token: PactMotion) {
        let ratio = token.dampingRatio
        let overshoot = ratio >= 1 ? 0 : exp(-ratio * .pi / (1 - ratio * ratio).squareRoot())
        #expect(overshoot < 0.002)
        #expect(token.spring.settlingDuration < 0.7)
    }

    @Test(arguments: PactMotion.allCases)
    func reduceMotionRemovesTheAnimation(token: PactMotion) {
        #expect(token.animation(reduceMotion: true) == nil)
        #expect(token.animation(reduceMotion: false) != nil)
    }
}
