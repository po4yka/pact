// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactWindow
import dev.po4yka.pact.core.designsystem.SinglePane
import dev.po4yka.pact.core.designsystem.WindowFold
import dev.po4yka.pact.core.designsystem.paneWidths

@Composable
@ReadOnlyComposable
internal fun WindowAdaptiveInfo.windowFold(): WindowFold? {
    val hinge =
        windowPosture.hingeList.firstOrNull { it.isSeparating || it.isOccluding || !it.isFlat }
            ?: return null
    val bounds = hinge.bounds
    val size = LocalWindowInfo.current.containerSize
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return with(LocalDensity.current) {
        when {
            !hinge.isVertical -> WindowFold(false, bounds.top.toDp(), bounds.bottom.toDp())
            rtl ->
                WindowFold(
                    true,
                    (size.width - bounds.right).toDp(),
                    (size.width - bounds.left).toDp(),
                )
            else -> WindowFold(true, bounds.left.toDp(), bounds.right.toDp())
        }
    }
}

@Composable
internal fun DestinationPanes(
    fold: WindowFold?,
    span: Boolean,
    content: @Composable (Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width =
            with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        val local =
            if (fold?.vertical == true) fold.within(width - maxWidth, maxWidth)
            else fold?.within(0.dp, maxHeight)
        val split = paneWidths(maxWidth, local) != null
        PactWindow(fold, if (span) local else null) {
            SinglePane(fold = if (span) null else local) { content(split) }
        }
    }
}
