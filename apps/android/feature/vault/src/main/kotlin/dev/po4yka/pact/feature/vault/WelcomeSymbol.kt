// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactMark
import kotlinx.coroutines.delay

/** Time to read each pose in milliseconds. Only the shared springs move the paths. */
internal fun WelcomeStep.cues(): LongArray =
    when (this) {
        WelcomeStep.Meet,
        WelcomeStep.Compare -> longArrayOf(60, 330)
        WelcomeStep.Decide,
        WelcomeStep.Ready -> longArrayOf(50, 260)
        WelcomeStep.Call -> longArrayOf(120, 260, 270, 260, 350, 320)
        WelcomeStep.Pair -> longArrayOf(200, 430, 330, 330, 480)
        WelcomeStep.Request -> longArrayOf(240, 490, 490, 470, 370)
        WelcomeStep.Reply -> longArrayOf(210, 430, 490, 420, 400)
        WelcomeStep.Expiry -> longArrayOf(180, 410, 440, 440, 440)
        WelcomeStep.Practice -> longArrayOf(180, 340)
    }

/** Keep the last poses so a new tap can redirect a spring that is still moving. */
internal data class WelcomeTrack(
    val poses: List<WelcomePose>,
    val cursor: Int = 0,
    private val stride: Int = 1,
    private val retracing: Boolean = false,
) {
    constructor(pose: WelcomePose) : this(listOf(pose))

    val current
        get() = poses.last()

    fun advance(pose: WelcomePose): WelcomeTrack {
        val previous = poses.getOrNull(poses.lastIndex - 1)
        if (previous != null && pose.page == previous.page && pose.page != current.page) {
            // Retrace the same edge, including its easing, before settling a partial pose.
            val path =
                if (previous == pose) listOf(current, previous) else listOf(current, previous, pose)
            val reverseEdge = !(retracing && poses.size == 2)
            return WelcomeTrack(path, cursor - stride * path.lastIndex, -stride, reverseEdge)
        }
        val limit = WelcomeStep.entries.size
        return WelcomeTrack(
            (poses + pose).takeLast(limit),
            cursor + stride,
            stride,
            retracing && poses.size < limit,
        )
    }

    fun frame(position: Float): WelcomeFrame {
        val index =
            (poses.lastIndex + stride * (position - cursor)).coerceIn(0f, poses.lastIndex.toFloat())
        val left = index.toInt()
        val right = (left + 1).coerceAtMost(poses.lastIndex)
        if (retracing && left == 0) return WelcomeFrame.between(poses[1], poses[0], 1f - index)
        return WelcomeFrame.between(poses[left], poses[right], index - left)
    }
}

@Composable
internal fun rememberWelcomeFrame(
    page: WelcomeStep,
    active: Boolean,
    manual: Boolean,
    playback: WelcomePlayback,
): State<WelcomeFrame> {
    val paused = playback.paused && page.isScene
    val waits = remember(page) { page.cues() }
    val end = WelcomePose(page, waits.size.toFloat())
    var track by remember {
        mutableStateOf(
            WelcomeTrack(
                when {
                    manual -> end
                    playback.cue != null -> WelcomePose(page, checkNotNull(playback.cue))
                    paused -> end
                    else -> WelcomePose(page)
                },
            ),
        )
    }
    LaunchedEffect(page, active, manual, paused) {
        if (manual) {
            playback.cue = end.cue
            track = WelcomeTrack(end)
            return@LaunchedEffect
        }
        if (track.current.page != page) {
            val settle = paused || page < track.current.page
            track = track.advance(if (settle) end else WelcomePose(page))
        }
        playback.cue = track.current.cue
        if (paused || !active) return@LaunchedEffect
        while (track.current.cue < waits.size) {
            val interval = waits[track.current.cue.toInt()]
            val duration = playback.remaining(interval)
            delay(duration)
            if (!playback.didWait(duration, interval)) continue
            track = track.advance(WelcomePose(page, track.current.cue + 1))
            playback.cue = track.current.cue
        }
    }
    val position by
        animateFloatAsState(
            track.cursor.toFloat(),
            MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "Welcome scene",
        )
    return remember(manual, end) {
        derivedStateOf { if (manual) WelcomeFrame(end) else track.frame(position) }
    }
}

@Composable
internal fun WelcomeDrawing(page: WelcomeStep, frame: () -> WelcomeFrame) {
    val ink = MaterialTheme.colorScheme.onBackground
    val paper = MaterialTheme.colorScheme.background
    val description =
        if (page == WelcomeStep.Pair) {
            val code = stringResource(R.string.welcome_pair_code)
            Modifier.semantics { contentDescription = code }
        } else Modifier
    Box(Modifier.size(208.dp, 84.dp).then(description)) {
        Canvas(Modifier.matchParentSize()) {
            scale(size.width / 208f, size.height / 84f, pivot = Offset.Zero) {
                WelcomeInk(this, ink, paper).draw(frame())
            }
        }
        PactMark(
            Modifier.offset(x = 64.dp, y = 16.dp).size(52.dp).graphicsLayer {
                val pose = frame()
                alpha = pose.mark
                if (alpha > 0f) {
                    val circle = pose.device(true)
                    translationX = (circle.x - 90).dp.toPx()
                    translationY = (circle.y - 42).dp.toPx()
                }
            },
        )
    }
}

/** Each glyph uses a local origin. The two phones keep their positions across scenes. */
internal class WelcomeInk(
    private val canvas: DrawScope,
    private val ink: Color,
    private val background: Color,
) {
    fun tint(amount: Float) =
        WelcomeInk(canvas, ink.copy(alpha = amount), background.copy(alpha = amount))

    fun at(x: Float, y: Float, scale: Float = 1f, turn: Float = 0f, draw: WelcomeInk.() -> Unit) {
        if (scale <= 0f) return
        canvas.withTransform({
            translate(x, y)
            scale(scale, scale, pivot = Offset.Zero)
            rotate(turn, pivot = Offset.Zero)
        }) {
            draw()
        }
    }

    private fun pen(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun line(vararg coordinates: Float, width: Float = 3f) {
        val path = Path()
        path.moveTo(coordinates[0], coordinates[1])
        for (i in 2 until coordinates.size step 2) path.lineTo(coordinates[i], coordinates[i + 1])
        canvas.drawPath(path, ink, style = pen(width))
    }

    fun box(width: Float, height: Float, radius: Float, pen: Float = 3f) {
        val origin = Offset(-width / 2, -height / 2)
        val size = Size(width, height)
        val corners = CornerRadius(radius)
        canvas.drawRoundRect(background, origin, size, corners)
        canvas.drawRoundRect(ink, origin, size, corners, style = pen(pen))
    }

    fun arc(radius: Float, from: Float, to: Float, pen: Float = 3f) {
        canvas.drawArc(
            ink,
            from,
            to - from,
            false,
            Offset(-radius, -radius),
            Size(radius * 2, radius * 2),
            style = pen(pen),
        )
    }

    fun dot(x: Float, y: Float, radius: Float = 2f) {
        canvas.drawCircle(ink, radius, Offset(x, y))
    }

    fun clearShackle(lift: Float) {
        canvas.drawRoundRect(
            background,
            Offset(-8f, -16 - lift),
            Size(16f, 17 + lift),
            CornerRadius(8f),
        )
    }
}
