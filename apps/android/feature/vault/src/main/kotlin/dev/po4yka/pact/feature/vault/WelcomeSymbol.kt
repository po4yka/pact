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
import dev.po4yka.pact.core.designsystem.TokenDisc
import kotlinx.coroutines.delay

private const val VIEWPORT_WIDTH = 208
private const val VIEWPORT_HEIGHT = 84
private const val MARK_SIZE = 52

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

    /** A return follows the same curve back before it completes an unfinished pose. */
    fun advance(pose: WelcomePose): WelcomeTrack {
        val previous = poses.getOrNull(poses.lastIndex - 1)
        if (previous != null && pose.page == previous.page && pose.page != current.page) {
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

    fun enter(end: WelcomePose, manual: Boolean, paused: Boolean): WelcomeTrack =
        when {
            manual -> WelcomeTrack(end)
            current.page == end.page -> this
            paused || end.page < current.page -> advance(end)
            else -> advance(WelcomePose(end.page))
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

private fun WelcomePlayback.initialTrack(
    end: WelcomePose,
    manual: Boolean,
    paused: Boolean,
): WelcomeTrack {
    val saved = cue
    val start =
        when {
            manual -> end
            saved != null -> WelcomePose(end.page, saved)
            paused -> end
            else -> WelcomePose(end.page)
        }
    return WelcomeTrack(start)
}

@Composable
internal fun rememberWelcomeFrame(
    page: WelcomeStep,
    active: Boolean,
    manual: Boolean,
    playback: WelcomePlayback,
): State<WelcomeFrame> {
    val paused = playback.paused && page.isScene
    val waits = page.cues
    val end = WelcomePose(page, waits.size.toFloat())
    var track by remember { mutableStateOf(playback.initialTrack(end, manual, paused)) }
    LaunchedEffect(page, active, manual, paused) {
        track = track.enter(end, manual, paused)
        playback.cue = track.current.cue
        if (manual || paused || !active) return@LaunchedEffect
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
internal fun WelcomeDrawing(
    page: WelcomeStep,
    press: WelcomePress? = null,
    frame: () -> WelcomeFrame,
) {
    val emphasis =
        if (page == WelcomeStep.Practice && press != null) press.emphasis() else WelcomeEmphasis()
    val ink = MaterialTheme.colorScheme.onBackground
    val paper = MaterialTheme.colorScheme.background
    val description =
        if (page == WelcomeStep.Pair) {
            val code = stringResource(R.string.welcome_pair_code)
            Modifier.semantics { contentDescription = code }
        } else Modifier
    Box(Modifier.size(VIEWPORT_WIDTH.dp, VIEWPORT_HEIGHT.dp).then(description)) {
        TokenDisc(
            separation = { frame().paperTravel },
            modifier =
                Modifier.size(VIEWPORT_HEIGHT.dp).graphicsLayer { alpha = frame().paperOpacity },
        )
        Canvas(Modifier.matchParentSize().graphicsLayer { alpha = frame().sceneOpacity }) {
            scale(size.width / VIEWPORT_WIDTH, size.height / VIEWPORT_HEIGHT, pivot = Offset.Zero) {
                WelcomeInk(this, ink, paper).draw(frame(), emphasis)
            }
        }
        PactMark(
            Modifier.offset(x = (STAGE_X - MARK_SIZE / 2).dp, y = (STAGE_Y - MARK_SIZE / 2).dp)
                .size(MARK_SIZE.dp)
                .graphicsLayer {
                    val pose = frame()
                    alpha = pose.mark * emphasis.mark
                    if (alpha > 0f) {
                        val circle = pose.device(true)
                        translationX = (circle.x - STAGE_X).dp.toPx()
                        translationY = (circle.y - STAGE_Y).dp.toPx()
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

    fun line(path: Path, width: Float = 3f) {
        canvas.drawPath(path, ink, style = pen(width))
    }

    fun lines(paths: List<Path>, width: Float = 3f) {
        for (path in paths) line(path, width)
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
        val radius = 8f
        val top = -2 * radius - lift
        canvas.drawRoundRect(
            background,
            Offset(-radius, top),
            Size(2 * radius, 1 - top),
            CornerRadius(radius),
        )
    }
}
