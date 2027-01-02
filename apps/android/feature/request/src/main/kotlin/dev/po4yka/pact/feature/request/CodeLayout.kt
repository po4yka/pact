// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.WindowFold
import dev.po4yka.pact.core.designsystem.foldPane

/** Keep the camera and its permission launcher alive while the code moves between panes. */
@Composable
internal fun CodeLayout(
    fold: WindowFold?,
    media: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
    limit: Dp = QR_SIDE,
    controls: @Composable ColumnScope.(@Composable () -> Unit) -> Unit,
) {
    val current = rememberUpdatedState(media)
    val image = remember {
        movableContentOf { side: Dp -> current.value?.invoke(Modifier.size(side)) }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val extent = if (fold?.vertical == true) maxWidth else maxHeight
        val split =
            fold != null && media != null && fold.before >= 160.dp && extent - fold.after >= 160.dp
        if (split) {
            BoxWithConstraints(
                Modifier.fillMaxSize().foldPane(fold, extent, true).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                image(minOf(maxWidth, maxHeight, limit))
            }
        }
        val first = !split && (fold == null || fold.before >= extent - fold.after)
        BoxWithConstraints(
            Modifier.fillMaxSize().foldPane(fold, extent, first),
            contentAlignment = Alignment.TopCenter,
        ) {
            val side = minOf(limit, (minOf(maxWidth, maxHeight) - 32.dp).coerceAtLeast(0.dp))
            Column(
                Modifier.widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement =
                    androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
            ) {
                controls {
                    if (!split && media != null) {
                        Box(Modifier.align(Alignment.CenterHorizontally)) { image(side) }
                    }
                }
            }
        }
    }
}
