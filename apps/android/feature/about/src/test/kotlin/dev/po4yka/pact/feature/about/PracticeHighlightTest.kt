// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The fill of the code row that differs, in the light and the dark scheme. */
@RunWith(AndroidJUnit4::class)
class PracticeHighlightTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun theFillIsOpaqueAndTheTextIsReadableAtEachFrame() {
        val schemes = mutableMapOf<Boolean, ColorScheme>()
        composeRule.setContent {
            PactTheme(darkTheme = false) { schemes[false] = MaterialTheme.colorScheme }
            PactTheme(darkTheme = true) { schemes[true] = MaterialTheme.colorScheme }
        }
        composeRule.waitForIdle()
        for ((dark, scheme) in schemes) {
            for (step in 0..FRAMES) {
                val fraction = step.toFloat() / FRAMES
                val fill =
                    practiceHighlight(
                        scheme.surfaceContainer,
                        scheme.secondaryContainer,
                        fraction,
                    )
                assertEquals("dark=$dark at $fraction", 1f, fill.alpha)
                for (text in listOf(scheme.onSurface, scheme.onSurfaceVariant)) {
                    val ratio = contrast(text, fill)
                    assertTrue("dark=$dark at $fraction: $ratio", ratio >= MINIMUM_TEXT_CONTRAST)
                }
            }
            assertEquals(
                scheme.surfaceContainer,
                practiceHighlight(scheme.surfaceContainer, scheme.secondaryContainer, 0f),
            )
            assertEquals(
                scheme.secondaryContainer,
                practiceHighlight(scheme.surfaceContainer, scheme.secondaryContainer, 1f),
            )
        }
        assertEquals(2, schemes.size)
    }

    private fun contrast(first: Color, second: Color): Float {
        val lighter = maxOf(first.luminance(), second.luminance())
        val darker = minOf(first.luminance(), second.luminance())
        return (lighter + CONTRAST_OFFSET) / (darker + CONTRAST_OFFSET)
    }

    private companion object {
        const val FRAMES = 20
        const val CONTRAST_OFFSET = 0.05f
        const val MINIMUM_TEXT_CONTRAST = 4.5f
    }
}
