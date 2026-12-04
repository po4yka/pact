// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PactColorSchemeTest {
    private val schemes = listOf("light" to PactLightColorScheme, "dark" to PactDarkColorScheme)

    @Test
    fun eachTextRoleHasAaContrastOnItsBackgrounds() {
        for ((name, scheme) in schemes) {
            for ((label, text, background) in scheme.textPairs()) {
                val ratio = contrastRatio(text, background)
                assertTrue(
                    "$name: contrast $ratio of $label is under 4.5:1",
                    ratio >= MINIMUM_TEXT_CONTRAST,
                )
            }
        }
    }

    @Test
    fun theOutlineHasNonTextContrastOnTheSurfaces() {
        for ((name, scheme) in schemes) {
            for ((label, surface) in scheme.surfaces()) {
                val ratio = contrastRatio(scheme.outline, surface)
                assertTrue(
                    "$name: contrast $ratio of outline on $label is under 3:1",
                    ratio >= MINIMUM_NON_TEXT_CONTRAST,
                )
            }
        }
    }

    @Test
    fun eachRoleExceptTheErrorRolesIsAnOpaqueGray() {
        for ((name, scheme) in schemes) {
            for ((label, color) in scheme.neutralRoles()) {
                assertEquals("$name: $label is not opaque", 1f, color.alpha)
                assertTrue(
                    "$name: $label $color has a hue",
                    color.red == color.green && color.green == color.blue,
                )
            }
        }
    }

    @Test
    fun theSchemeHasNoAccentColor() {
        for ((name, scheme) in schemes) {
            assertEquals("$name: secondary", scheme.primary, scheme.secondary)
            assertEquals("$name: tertiary", scheme.primary, scheme.tertiary)
            assertEquals(
                "$name: secondaryContainer",
                scheme.primaryContainer,
                scheme.secondaryContainer,
            )
            assertEquals(
                "$name: tertiaryContainer",
                scheme.primaryContainer,
                scheme.tertiaryContainer,
            )
        }
    }

    @Test
    fun theErrorRolesAreTheMaterialBaseline() {
        val baselines = listOf(lightColorScheme(), darkColorScheme())
        for ((scheme, baseline) in schemes.zip(baselines)) {
            val (name, colors) = scheme
            assertEquals("$name: error roles", baseline.errorRoles(), colors.errorRoles())
        }
    }

    @Test
    fun noRoleIsAStatusColor() {
        val statusColors =
            listOf(LightStatusColors, DarkStatusColors)
                .flatMap { it.all }
                .flatMap { listOf(it.container, it.content) }
                .toSet()
        for ((name, scheme) in schemes) {
            for ((label, color) in scheme.neutralRoles() + scheme.errorRoles()) {
                assertFalse("$name: $label is a status color", color in statusColors)
            }
        }
    }

    /**
     * docs/DESIGN.md §2.1: the neutral status container is gray like the scheme, so it needs a
     * visible lightness distance from each role, or a status view disappears on a surface.
     */
    @Test
    fun theNeutralStatusContainerIsVisiblyDifferentFromEachRole() {
        for ((name, scheme) in schemes) {
            for (status in listOf(LightStatusColors, DarkStatusColors)) {
                val container = lightness(status.neutral.container)
                for ((label, color) in scheme.neutralRoles()) {
                    val distance = abs(container - lightness(color))
                    assertTrue(
                        "$name: $label has the lightness distance $distance",
                        distance >= MINIMUM_LIGHTNESS_DISTANCE,
                    )
                }
            }
        }
    }

    private data class TextPair(val label: String, val text: Color, val background: Color)

    private fun ColorScheme.surfaces(): List<Pair<String, Color>> =
        listOf(
            "background" to background,
            "surface" to surface,
            "surfaceBright" to surfaceBright,
            "surfaceDim" to surfaceDim,
            "surfaceContainerLowest" to surfaceContainerLowest,
            "surfaceContainerLow" to surfaceContainerLow,
            "surfaceContainer" to surfaceContainer,
            "surfaceContainerHigh" to surfaceContainerHigh,
            "surfaceContainerHighest" to surfaceContainerHighest,
        )

    /** The text roles and the backgrounds that the contrast test checks. */
    private fun ColorScheme.textPairs(): List<TextPair> {
        val onSurfaces =
            listOf(
                "onSurface" to onSurface,
                "onSurfaceVariant" to onSurfaceVariant,
                "primary" to primary,
                "error" to error,
            )
        val backgrounds = surfaces() + ("surfaceVariant" to surfaceVariant)
        val onBackgrounds = onSurfaces.flatMap { (textLabel, text) ->
            backgrounds.map { (backgroundLabel, background) ->
                TextPair("$textLabel on $backgroundLabel", text, background)
            }
        }
        return onBackgrounds +
            listOf(
                TextPair("onBackground on background", onBackground, background),
                TextPair("onPrimary on primary", onPrimary, primary),
                TextPair(
                    "onPrimaryContainer on primaryContainer",
                    onPrimaryContainer,
                    primaryContainer,
                ),
                TextPair("onSecondary on secondary", onSecondary, secondary),
                TextPair(
                    "onSecondaryContainer on secondaryContainer",
                    onSecondaryContainer,
                    secondaryContainer,
                ),
                TextPair("onTertiary on tertiary", onTertiary, tertiary),
                TextPair(
                    "onTertiaryContainer on tertiaryContainer",
                    onTertiaryContainer,
                    tertiaryContainer,
                ),
                TextPair("onError on error", onError, error),
                TextPair("onErrorContainer on errorContainer", onErrorContainer, errorContainer),
                TextPair("inverseOnSurface on inverseSurface", inverseOnSurface, inverseSurface),
                TextPair("inversePrimary on inverseSurface", inversePrimary, inverseSurface),
            ) +
            fixedPairs()
    }

    /** Each of the two text roles of a Fixed family on each of its two backgrounds. */
    private fun ColorScheme.fixedPairs(): List<TextPair> =
        listOf(
                FixedFamily(
                    "Primary",
                    primaryFixed,
                    primaryFixedDim,
                    onPrimaryFixed,
                    onPrimaryFixedVariant,
                ),
                FixedFamily(
                    "Secondary",
                    secondaryFixed,
                    secondaryFixedDim,
                    onSecondaryFixed,
                    onSecondaryFixedVariant,
                ),
                FixedFamily(
                    "Tertiary",
                    tertiaryFixed,
                    tertiaryFixedDim,
                    onTertiaryFixed,
                    onTertiaryFixedVariant,
                ),
            )
            .flatMap { it.pairs() }

    private class FixedFamily(
        val name: String,
        val fixed: Color,
        val fixedDim: Color,
        val onFixed: Color,
        val onFixedVariant: Color,
    ) {
        fun pairs(): List<TextPair> {
            val texts =
                listOf("on${name}Fixed" to onFixed, "on${name}FixedVariant" to onFixedVariant)
            val backgrounds = listOf("${name}Fixed" to fixed, "${name}FixedDim" to fixedDim)
            return texts.flatMap { (textLabel, text) ->
                backgrounds.map { (backgroundLabel, background) ->
                    TextPair("$textLabel on $backgroundLabel", text, background)
                }
            }
        }
    }

    /** The 44 roles that are gray: each role of [ColorScheme] except the four error roles. */
    private fun ColorScheme.neutralRoles(): List<Pair<String, Color>> =
        surfaces() +
            listOf(
                "primary" to primary,
                "onPrimary" to onPrimary,
                "primaryContainer" to primaryContainer,
                "onPrimaryContainer" to onPrimaryContainer,
                "inversePrimary" to inversePrimary,
                "secondary" to secondary,
                "onSecondary" to onSecondary,
                "secondaryContainer" to secondaryContainer,
                "onSecondaryContainer" to onSecondaryContainer,
                "tertiary" to tertiary,
                "onTertiary" to onTertiary,
                "tertiaryContainer" to tertiaryContainer,
                "onTertiaryContainer" to onTertiaryContainer,
                "onBackground" to onBackground,
                "onSurface" to onSurface,
                "surfaceVariant" to surfaceVariant,
                "onSurfaceVariant" to onSurfaceVariant,
                "surfaceTint" to surfaceTint,
                "inverseSurface" to inverseSurface,
                "inverseOnSurface" to inverseOnSurface,
                "outline" to outline,
                "outlineVariant" to outlineVariant,
                "scrim" to scrim,
                "primaryFixed" to primaryFixed,
                "primaryFixedDim" to primaryFixedDim,
                "onPrimaryFixed" to onPrimaryFixed,
                "onPrimaryFixedVariant" to onPrimaryFixedVariant,
                "secondaryFixed" to secondaryFixed,
                "secondaryFixedDim" to secondaryFixedDim,
                "onSecondaryFixed" to onSecondaryFixed,
                "onSecondaryFixedVariant" to onSecondaryFixedVariant,
                "tertiaryFixed" to tertiaryFixed,
                "tertiaryFixedDim" to tertiaryFixedDim,
                "onTertiaryFixed" to onTertiaryFixed,
                "onTertiaryFixedVariant" to onTertiaryFixedVariant,
            )

    private fun ColorScheme.errorRoles(): List<Pair<String, Color>> =
        listOf(
            "error" to error,
            "onError" to onError,
            "errorContainer" to errorContainer,
            "onErrorContainer" to onErrorContainer,
        )
}
