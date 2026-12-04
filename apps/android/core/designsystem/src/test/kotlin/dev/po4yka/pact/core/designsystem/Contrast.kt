// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** The WCAG 2.2 contrast ratio of two opaque colors. */
internal fun contrastRatio(first: Color, second: Color): Float {
    val lighter = maxOf(first.luminance(), second.luminance())
    val darker = minOf(first.luminance(), second.luminance())
    return (lighter + CONTRAST_OFFSET) / (darker + CONTRAST_OFFSET)
}

/** The WCAG 2.2 contrast ratio for text (level AA). */
internal const val MINIMUM_TEXT_CONTRAST = 4.5f

/** The WCAG 2.2 contrast ratio for the boundary of a user interface component (level AA). */
internal const val MINIMUM_NON_TEXT_CONTRAST = 3f

/** The WCAG 2.2 contrast ratio for enhanced text contrast (level AAA). */
internal const val ENHANCED_TEXT_CONTRAST = 7f

/**
 * The CIE L* distance that docs/DESIGN.md §2.1 requires between a gray container and a gray role.
 */
internal const val MINIMUM_LIGHTNESS_DISTANCE = 3f

/** The CIE L* lightness (0 to 100) of an opaque color, from its relative luminance. */
internal fun lightness(color: Color): Float {
    val y = color.luminance()
    val f = if (y > LAB_EPSILON) Math.cbrt(y.toDouble()).toFloat() else (LAB_KAPPA * y + 16f) / 116f
    return 116f * f - 16f
}

private const val CONTRAST_OFFSET = 0.05f
private const val LAB_EPSILON = 216f / 24389f
private const val LAB_KAPPA = 24389f / 27f
