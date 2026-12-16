// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

/**
 * The theme of Pact (docs/PLATFORM-STACK.md §3.4, docs/DESIGN.md §9.3).
 *
 * A fixed neutral color scheme sets the base colors. Pact does not use dynamic color, so the
 * wallpaper does not change the scheme. The status colors are fixed too.
 *
 * The motion scheme is [MotionScheme.standard], not the expressive scheme: its springs do not
 * bounce, so screen content moves calmly (docs/DESIGN.md §2.5). Each animation of Pact takes its
 * spec from `MaterialTheme.motionScheme`. The iOS tokens in `PactMotion.swift` have the same
 * stiffness and damping ratio.
 */
@Composable
public fun PactTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colorScheme = if (darkTheme) PactDarkColorScheme else PactLightColorScheme
    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors
    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.standard(),
            content = content,
        )
    }
}

/** Access to the theme values that Material 3 does not have. */
public object PactTheme {
    public val motionEnabled: Boolean
        @Composable get() = systemDiscEnvironment().motion

    public val statusColors: StatusColors
        @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}
