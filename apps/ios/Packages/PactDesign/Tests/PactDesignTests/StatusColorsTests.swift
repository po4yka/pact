// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing

@testable import PactDesign

@Suite struct StatusColorsTests {
    /// The WCAG 2.2 contrast ratio for enhanced text contrast (level AAA).
    private let enhancedContrast = 7.0

    @Test(arguments: StatusRole.allCases, [ColorScheme.light, ColorScheme.dark])
    func eachStatusTextHasEnhancedContrastOnItsContainer(role: StatusRole, scheme: ColorScheme) {
        let tone = role.tone(for: scheme)
        #expect(tone.content.contrastRatio(with: tone.container) >= enhancedContrast)
    }

    @Test(arguments: [ColorScheme.light, ColorScheme.dark])
    func theRolesOfOneAppearanceHaveDifferentContainers(scheme: ColorScheme) {
        let containers = StatusRole.allCases.map { $0.tone(for: scheme).container }
        for (index, container) in containers.enumerated() {
            #expect(!containers[(index + 1)...].contains(container))
        }
    }

    /// docs/DESIGN.md §2.1: the neutral role has no green or red tone, so it
    /// cannot look like a verified or a rejected status.
    @Test(arguments: [ColorScheme.light, ColorScheme.dark])
    func theNeutralRoleIsGray(scheme: ColorScheme) {
        let tone = StatusRole.neutral.tone(for: scheme)
        for color in [tone.container, tone.content] {
            #expect(color.red == color.green && color.green == color.blue)
        }
    }

    @Test func theHexValueGivesTheThreeComponents() {
        let color = RGBColor(0x0B4F1E)
        #expect(color.red == 0x0B)
        #expect(color.green == 0x4F)
        #expect(color.blue == 0x1E)
    }

    @Test func theContrastOfBlackOnWhiteIsTwentyOne() {
        let ratio = RGBColor(0x000000).contrastRatio(with: RGBColor(0xFFFFFF))
        #expect(abs(ratio - 21) < 0.001)
    }
}
