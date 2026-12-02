// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/*
 * The fixed neutral color scheme of Pact (docs/DESIGN.md §2.1, §9.3).
 *
 * Each role except the error roles is a gray without chroma. Wallpaper colors cannot change the
 * scheme, so it never gets a green or a red tone that looks like a trust status. Pact has no accent
 * color: the primary, secondary, and tertiary roles are the same gray. Each role uses the Material 3
 * tone of that role. Without chroma, the tone is the CIE L* value of the gray.
 *
 * The error roles are the Material 3 baseline red of the Compose library. They are not status colors.
 *
 * The project owner approved the values (docs/DESIGN.md §10.3). Each role is set explicitly, because a role that is not set gets the
 * purple baseline color of Material 3.
 */

private val Neutral0 = Color(0xFF000000)
private val Neutral4 = Color(0xFF0E0E0E)
private val Neutral6 = Color(0xFF131313)
private val Neutral10 = Color(0xFF1B1B1B)
private val Neutral12 = Color(0xFF1F1F1F)
private val Neutral17 = Color(0xFF2A2A2A)
private val Neutral20 = Color(0xFF303030)
private val Neutral22 = Color(0xFF353535)
private val Neutral24 = Color(0xFF393939)
private val Neutral30 = Color(0xFF474747)
private val Neutral40 = Color(0xFF5E5E5E)
private val Neutral50 = Color(0xFF777777)
private val Neutral60 = Color(0xFF919191)
private val Neutral80 = Color(0xFFC6C6C6)
private val Neutral87 = Color(0xFFDADADA)
private val Neutral90 = Color(0xFFE2E2E2)
private val Neutral92 = Color(0xFFE8E8E8)
private val Neutral94 = Color(0xFFEEEEEE)
private val Neutral95 = Color(0xFFF1F1F1)
private val Neutral96 = Color(0xFFF3F3F3)
private val Neutral98 = Color(0xFFF9F9F9)
private val Neutral100 = Color(0xFFFFFFFF)

private val Error10 = Color(0xFF410E0B)
private val Error20 = Color(0xFF601410)
private val Error30 = Color(0xFF8C1D18)
private val Error40 = Color(0xFFB3261E)
private val Error80 = Color(0xFFF2B8B5)
private val Error90 = Color(0xFFF9DEDC)
private val Error100 = Color(0xFFFFFFFF)

internal val PactLightColorScheme: ColorScheme =
    lightColorScheme(
        primary = Neutral40,
        onPrimary = Neutral100,
        primaryContainer = Neutral90,
        onPrimaryContainer = Neutral10,
        inversePrimary = Neutral80,
        secondary = Neutral40,
        onSecondary = Neutral100,
        secondaryContainer = Neutral90,
        onSecondaryContainer = Neutral10,
        tertiary = Neutral40,
        onTertiary = Neutral100,
        tertiaryContainer = Neutral90,
        onTertiaryContainer = Neutral10,
        background = Neutral98,
        onBackground = Neutral10,
        surface = Neutral98,
        onSurface = Neutral10,
        surfaceVariant = Neutral90,
        onSurfaceVariant = Neutral30,
        surfaceTint = Neutral40,
        inverseSurface = Neutral20,
        inverseOnSurface = Neutral95,
        error = Error40,
        onError = Error100,
        errorContainer = Error90,
        onErrorContainer = Error10,
        outline = Neutral50,
        outlineVariant = Neutral80,
        scrim = Neutral0,
        surfaceBright = Neutral98,
        surfaceContainer = Neutral94,
        surfaceContainerHigh = Neutral92,
        surfaceContainerHighest = Neutral90,
        surfaceContainerLow = Neutral96,
        surfaceContainerLowest = Neutral100,
        surfaceDim = Neutral87,
        primaryFixed = Neutral90,
        primaryFixedDim = Neutral80,
        onPrimaryFixed = Neutral10,
        onPrimaryFixedVariant = Neutral30,
        secondaryFixed = Neutral90,
        secondaryFixedDim = Neutral80,
        onSecondaryFixed = Neutral10,
        onSecondaryFixedVariant = Neutral30,
        tertiaryFixed = Neutral90,
        tertiaryFixedDim = Neutral80,
        onTertiaryFixed = Neutral10,
        onTertiaryFixedVariant = Neutral30,
    )

internal val PactDarkColorScheme: ColorScheme =
    darkColorScheme(
        primary = Neutral80,
        onPrimary = Neutral20,
        primaryContainer = Neutral30,
        onPrimaryContainer = Neutral90,
        inversePrimary = Neutral40,
        secondary = Neutral80,
        onSecondary = Neutral20,
        secondaryContainer = Neutral30,
        onSecondaryContainer = Neutral90,
        tertiary = Neutral80,
        onTertiary = Neutral20,
        tertiaryContainer = Neutral30,
        onTertiaryContainer = Neutral90,
        background = Neutral6,
        onBackground = Neutral90,
        surface = Neutral6,
        onSurface = Neutral90,
        surfaceVariant = Neutral30,
        onSurfaceVariant = Neutral80,
        surfaceTint = Neutral80,
        inverseSurface = Neutral90,
        inverseOnSurface = Neutral20,
        error = Error80,
        onError = Error20,
        errorContainer = Error30,
        onErrorContainer = Error90,
        outline = Neutral60,
        outlineVariant = Neutral30,
        scrim = Neutral0,
        surfaceBright = Neutral24,
        surfaceContainer = Neutral12,
        surfaceContainerHigh = Neutral17,
        surfaceContainerHighest = Neutral22,
        surfaceContainerLow = Neutral10,
        surfaceContainerLowest = Neutral4,
        surfaceDim = Neutral6,
        primaryFixed = Neutral90,
        primaryFixedDim = Neutral80,
        onPrimaryFixed = Neutral10,
        onPrimaryFixedVariant = Neutral30,
        secondaryFixed = Neutral90,
        secondaryFixedDim = Neutral80,
        onSecondaryFixed = Neutral10,
        onSecondaryFixedVariant = Neutral30,
        tertiaryFixed = Neutral90,
        tertiaryFixedDim = Neutral80,
        onTertiaryFixed = Neutral10,
        onTertiaryFixedVariant = Neutral30,
    )
