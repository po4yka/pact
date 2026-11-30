// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The container color and the content color of one status role. */
@Immutable public data class StatusColor(public val container: Color, public val content: Color)

/**
 * The fixed color roles of a trust status (docs/PLATFORM-STACK.md §3.4).
 *
 * The colors do not come from the dynamic color scheme, so they do not change with the wallpaper.
 * Color is never the only signal: a status view also shows a text label and an icon
 * (docs/ARCHITECTURE.md §16.7).
 *
 * The three roles are candidates. The specification does not list the status values yet.
 */
@Immutable
public data class StatusColors(
    /** A fact that Pact verified. */
    public val verified: StatusColor,
    /** A fact that needs the attention of the user, for example data that is not current. */
    public val attention: StatusColor,
    /** A check that failed, or an object that Pact rejected. */
    public val rejected: StatusColor,
) {
    /** All roles, for checks that apply to each role. */
    public val all: List<StatusColor>
        get() = listOf(verified, attention, rejected)
}

public val LightStatusColors: StatusColors =
    StatusColors(
        verified = StatusColor(container = Color(0xFFD7F0DB), content = Color(0xFF0B4F1E)),
        attention = StatusColor(container = Color(0xFFFFE9B8), content = Color(0xFF5C3D00)),
        rejected = StatusColor(container = Color(0xFFFFDAD6), content = Color(0xFF7A0C0C)),
    )

public val DarkStatusColors: StatusColors =
    StatusColors(
        verified = StatusColor(container = Color(0xFF0F3D1C), content = Color(0xFFB6E8C0)),
        attention = StatusColor(container = Color(0xFF4A3200), content = Color(0xFFFFDE9C)),
        rejected = StatusColor(container = Color(0xFF5F1410), content = Color(0xFFFFB4AB)),
    )

internal val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }
