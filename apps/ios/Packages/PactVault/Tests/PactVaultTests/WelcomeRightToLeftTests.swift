// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing

@testable import PactVault

@MainActor @Suite struct WelcomeRightToLeftTests {
    @Test func theSealStaysOnItsScene() throws {
        try expectSameDrawing(.decide, pressed: nil)
    }

    @Test func aPressDimsTheOtherChoice() throws {
        try expectSameDrawing(.practice, pressed: .codes)
        #expect(
            try pixels(.practice, .codes, .rightToLeft)
                != pixels(.practice, .replies, .rightToLeft)
        )
    }

    private func expectSameDrawing(_ step: WelcomeStep, pressed: WelcomeDestination?) throws {
        #expect(
            try pixels(step, pressed, .rightToLeft) == pixels(step, pressed, .leftToRight)
        )
    }

    private func pixels(
        _ step: WelcomeStep,
        _ pressed: WelcomeDestination?,
        _ direction: LayoutDirection
    ) throws -> Data {
        let frame = WelcomeFrame(WelcomePose(step, CGFloat(step.cues.count)))
        let view = WelcomeDrawing(frame: frame, step: step, pressed: pressed)
            .environment(\.layoutDirection, direction)
        return try #require(ImageRenderer(content: view).uiImage?.pngData())
    }
}
