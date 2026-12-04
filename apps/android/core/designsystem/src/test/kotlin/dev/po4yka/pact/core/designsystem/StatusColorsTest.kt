// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusColorsTest {
    @Test
    fun eachStatusTextHasEnhancedContrastOnItsContainer() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            for (status in colors.all) {
                val ratio = contrastRatio(status.content, status.container)
                assertTrue(
                    "contrast $ratio of $status is under 7:1",
                    ratio >= ENHANCED_TEXT_CONTRAST,
                )
            }
        }
    }

    @Test
    fun eachStatusColorIsOpaque() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            for (status in colors.all) {
                assertEquals(1f, status.container.alpha)
                assertEquals(1f, status.content.alpha)
            }
        }
    }

    /**
     * docs/DESIGN.md §2.1: the neutral role has no green or red tone, so it cannot look like a
     * verified or a rejected status.
     */
    @Test
    fun theNeutralRoleIsGray() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            for (color in listOf(colors.neutral.container, colors.neutral.content)) {
                assertEquals("$color", color.red, color.green)
                assertEquals("$color", color.green, color.blue)
            }
        }
    }

    @Test
    fun theRolesOfOneSchemeHaveDifferentContainers() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            assertEquals(colors.all.size, colors.all.map { it.container }.toSet().size)
        }
    }
}
