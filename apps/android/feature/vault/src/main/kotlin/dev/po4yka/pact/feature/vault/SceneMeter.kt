// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val SCENE_DURATION_MS = 8_000L
private const val TICK_MS = 50L
private const val SCENE_TICKS = SCENE_DURATION_MS / TICK_MS
private const val MIN_FILL = 0.06f

/** The fill measures eight seconds of reading time. Pausing retains the current fraction. */
@Composable
internal fun SceneMeter(
    index: Int,
    playback: WelcomePlayback,
    playing: Boolean,
    manual: Boolean,
    finish: () -> Unit,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(index, playback, playing, lifecycle) {
        if (!playing || lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
        while (playback.ticks < SCENE_TICKS) {
            delay(TICK_MS)
            playback.ticks++
        }
        finish()
    }
    val label = stringResource(R.string.welcome_step, index + 1, WelcomeStep.sceneCount)
    val ink = MaterialTheme.colorScheme.onBackground
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        repeat(WelcomeStep.sceneCount) { item ->
            MeterPart(ink, manual, Modifier.weight(1f)) {
                when {
                    item < index -> 1f
                    item == index ->
                        (playback.ticks / SCENE_TICKS.toFloat()).coerceAtLeast(MIN_FILL)
                    else -> 0f
                }
            }
        }
    }
}

/** The draw phase reads the moving fill, so the meter does not measure for each frame. */
@Composable
private fun MeterPart(
    ink: Color,
    manual: Boolean,
    modifier: Modifier = Modifier,
    fraction: () -> Float,
) {
    val target = fraction()
    val fill =
        if (manual) rememberUpdatedState(target)
        else
            animateFloatAsState(
                target,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "Scene progress",
            )
    Spacer(
        modifier.height(4.dp).background(ink.copy(alpha = 0.16f), CircleShape).drawBehind {
            val width = (size.width * fill.value.coerceIn(0f, 1f)).roundToInt().toFloat()
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
            drawRoundRect(
                ink,
                Offset(left, 0f),
                Size(width, size.height),
                CornerRadius(minOf(width, size.height) / 2f),
            )
        },
    )
}
