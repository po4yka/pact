// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext

/**
 * The theme of Pact (docs/PLATFORM-STACK.md §3.4).
 *
 * Dynamic color sets the base color scheme. The status colors are fixed.
 */
@Composable
public fun PactTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme =
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors
    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}

/** Access to the theme values that Material 3 does not have. */
public object PactTheme {
    public val statusColors: StatusColors
        @Composable @ReadOnlyComposable get() = LocalStatusColors.current
}
