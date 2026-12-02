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

private const val CONTRAST_OFFSET = 0.05f
