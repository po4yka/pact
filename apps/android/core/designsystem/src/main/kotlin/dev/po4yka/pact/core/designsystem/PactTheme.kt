// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalLayoutDirection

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
    val layoutDirection = LocalLayoutDirection.current
    val typography = remember(layoutDirection) { pactTypography(layoutDirection) }
    CompositionLocalProvider(
        LocalPactTheme provides LocalPactTheme.current.copy(statusColors = statusColors),
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.standard(),
            typography = typography,
            content = content,
        )
    }
}

/** Access to the theme values that Material 3 does not have. */
public object PactTheme {
    public val motionEnabled: Boolean
        @Composable get() = systemDiscEnvironment().motion

    public val statusColors: StatusColors
        @Composable @ReadOnlyComposable get() = LocalPactTheme.current.statusColors

    public val windowFold: WindowFold?
        @Composable @ReadOnlyComposable get() = LocalPactTheme.current.windowFold

    /** The content excludes the navigation rail. A dialog uses the full window instead. */
    public val contentFold: WindowFold?
        @Composable @ReadOnlyComposable get() = LocalPactTheme.current.contentFold
}

@Immutable
private data class ThemeValues(
    val statusColors: StatusColors = LightStatusColors,
    val windowFold: WindowFold? = null,
    val contentFold: WindowFold? = null,
)

private val LocalPactTheme = compositionLocalOf { ThemeValues() }

/** Scope the layout of a window or a nested pane without changing its colors. */
@Composable
public fun PactWindow(
    windowFold: WindowFold? = PactTheme.windowFold,
    contentFold: WindowFold? = windowFold,
    content: @Composable () -> Unit,
) {
    val values = LocalPactTheme.current.copy(windowFold = windowFold, contentFold = contentFold)
    CompositionLocalProvider(LocalPactTheme provides values, content = content)
}

@Composable
public fun rememberEmphasis(active: Boolean): State<Float> =
    rememberEmphasis(active, PactTheme.motionEnabled)

@Composable
internal fun rememberEmphasis(active: Boolean, motionEnabled: Boolean): State<Float> {
    val target = if (active) 1f else 0f
    if (!motionEnabled) return rememberUpdatedState(target)
    val alpha = remember { Animatable(target) }
    val spec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    LaunchedEffect(active) {
        if (active) alpha.animateTo(target, spec) else alpha.snapTo(target)
    }
    return alpha.asState()
}
