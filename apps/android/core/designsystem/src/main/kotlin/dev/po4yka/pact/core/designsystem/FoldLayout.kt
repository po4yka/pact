// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Distances from the logical start edge (or the top) of the activity window. */
@Immutable
public data class WindowFold(val vertical: Boolean, val before: Dp, val after: Dp) {
    public fun within(offset: Dp, extent: Dp): WindowFold? {
        if (after <= offset || before >= offset + extent) return null
        return WindowFold(
            vertical,
            (before - offset).coerceAtLeast(0.dp),
            (after - offset).coerceAtMost(extent),
        )
    }
}

@Immutable public data class PaneWidths(val list: Dp, val gap: Dp)

private const val LIST_WIDTH_FRACTION = 0.46f
private val MinPaneWidth = 280.dp

public fun paneWidths(width: Dp, fold: WindowFold?): PaneWidths? =
    when {
        fold == null ->
            if (width < 720.dp) null
            else PaneWidths((width * LIST_WIDTH_FRACTION).coerceAtMost(440.dp), 1.dp)
        !fold.vertical || fold.before < MinPaneWidth || width - fold.after < MinPaneWidth -> null
        else -> PaneWidths(fold.before, (fold.after - fold.before).coerceAtLeast(1.dp))
    }

/** Use one continuous region. A constrained child cannot draw on the other display. */
public fun Modifier.foldPane(fold: WindowFold?, extent: Dp, first: Boolean): Modifier {
    if (fold == null) return this
    val rest = (extent - fold.before).coerceAtLeast(0.dp)
    val excluded =
        when {
            fold.vertical && first -> PaddingValues(end = rest)
            fold.vertical -> PaddingValues(start = fold.after)
            first -> PaddingValues(bottom = rest)
            else -> PaddingValues(top = fold.after)
        }
    return padding(excluded).consumeWindowInsets(excluded).clipToBounds()
}

@Composable
public fun SinglePane(
    modifier: Modifier = Modifier,
    fold: WindowFold? = PactTheme.contentFold,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val extent = if (fold?.vertical == true) maxWidth else maxHeight
        val first = fold == null || fold.before >= extent - fold.after
        Box(
            Modifier.fillMaxSize().foldPane(fold, extent, first),
            contentAlignment = Alignment.TopCenter,
        ) {
            content()
        }
    }
}

/** Use the padding that this scaffold actually applied, including any consumed insets. */
@Composable
@ReadOnlyComposable
public fun WindowFold?.inside(padding: PaddingValues, width: Dp, height: Dp): WindowFold? {
    val fold = this ?: return null
    return if (fold.vertical)
        fold.within(padding.calculateStartPadding(LocalLayoutDirection.current), width)
    else fold.within(padding.calculateTopPadding(), height)
}
