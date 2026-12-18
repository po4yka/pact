// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** The scale of a pane at the end of the predictive back gesture. */
private const val BACK_PREVIEW_END_SCALE = 0.9f

/**
 * A back handler with the progress of the predictive back gesture (docs/DESIGN.md §9.3).
 *
 * [onProgress] gets the progress from 0 to 1 while the user swipes. [onCancel] runs when the user
 * cancels the gesture. [onCancel] does not suspend: the gesture coroutine is already cancelled when
 * it runs, so a caller starts its return animation in its own scope. [onBack] runs when the gesture
 * completes, or at once for a back press without a gesture. When [PactTheme.motionEnabled] is
 * false, the handler does not report the progress, so no preview moves.
 */
@Composable
public fun PactBackHandler(
    enabled: Boolean,
    onProgress: suspend (Float) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    val motionEnabled by rememberUpdatedState(PactTheme.motionEnabled)
    val progress by rememberUpdatedState(onProgress)
    val cancel by rememberUpdatedState(onCancel)
    val back by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event -> if (motionEnabled) progress(event.progress) }
            back()
        } catch (cancellation: CancellationException) {
            cancel()
            throw cancellation
        }
    }
}

/** The progress of the predictive back gesture for a pane that the gesture closes. */
@Stable
public class BackProgress internal constructor() {
    internal val value: Animatable<Float, *> = Animatable(0f)
}

/** Remembers the [BackProgress] of one pane. */
@Composable
public fun rememberBackProgress(): BackProgress =
    remember(PactTheme.motionEnabled) { BackProgress() }

/**
 * A back handler for a pane that the gesture closes.
 *
 * While the user swipes, [progress] follows the gesture. When the user cancels, [progress] returns
 * to 0 with the fast spatial spec of the motion scheme. After [onBack], [progress] also returns to
 * 0 with that spec, so the pane does not jump, and the next pane starts at full size.
 */
@Composable
public fun PaneBackHandler(enabled: Boolean, progress: BackProgress, onBack: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    val scope = rememberCoroutineScope()
    val reset = { scope.launch { progress.value.animateTo(0f, motion.fastSpatialSpec()) } }
    PactBackHandler(
        enabled = enabled,
        onProgress = { progress.value.snapTo(it) },
        onCancel = { reset() },
        onBack = {
            onBack()
            reset()
        },
    )
}

/** Scales a pane from full size to 90 % while [progress] goes from 0 to 1. */
public fun Modifier.backPreview(progress: BackProgress): Modifier = graphicsLayer {
    val scale = 1f - (1f - BACK_PREVIEW_END_SCALE) * progress.value.value
    scaleX = scale
    scaleY = scale
}
