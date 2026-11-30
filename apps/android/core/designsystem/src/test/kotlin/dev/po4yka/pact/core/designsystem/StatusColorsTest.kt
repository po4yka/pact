// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusColorsTest {
    @Test
    fun eachStatusTextHasEnhancedContrastOnItsContainer() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            for (status in colors.all) {
                val ratio = contrastRatio(status.content, status.container)
                assertTrue("contrast $ratio of $status is under 7:1", ratio >= ENHANCED_CONTRAST)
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

    @Test
    fun theRolesOfOneSchemeHaveDifferentContainers() {
        for (colors in listOf(LightStatusColors, DarkStatusColors)) {
            assertEquals(colors.all.size, colors.all.map { it.container }.toSet().size)
        }
    }

    private fun contrastRatio(first: Color, second: Color): Float {
        val lighter = maxOf(first.luminance(), second.luminance())
        val darker = minOf(first.luminance(), second.luminance())
        return (lighter + CONTRAST_OFFSET) / (darker + CONTRAST_OFFSET)
    }

    private companion object {
        /** The WCAG 2.2 contrast ratio for enhanced text contrast (level AAA). */
        const val ENHANCED_CONTRAST = 7f
        const val CONTRAST_OFFSET = 0.05f
    }
}
