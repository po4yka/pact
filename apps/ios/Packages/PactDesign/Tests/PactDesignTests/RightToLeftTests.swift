// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing

@testable import PactDesign

@MainActor @Suite struct RightToLeftTests {
    @Test(arguments: [0, 0.72] as [CGFloat])
    func theHalvesOfTheDiscDoNotMirror(separation: CGFloat) throws {
        let disc = SplitDisc(stage: 0, separation: separation).frame(width: 84, height: 84)
        #expect(try pixels(disc, .rightToLeft) == pixels(disc, .leftToRight))
    }

    private func pixels(_ view: some View, _ direction: LayoutDirection) throws -> Data {
        let renderer = ImageRenderer(content: view.environment(\.layoutDirection, direction))
        return try #require(renderer.uiImage?.pngData())
    }
}
