// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal const val DISC_HALF_PATH =
    "M 47 5.1 Q 49.4 5 49 7.5 L 43.1 45.25 Q 42.7 47.25 44.5 48.2 L 48.5 51.8 Q 50.3 52.75 49.9 54.75 L 44 92.5 Q 43.6 94.7 41.4 94.17 C 20.66 90.15 5 71.92 5 50 C 5 26.16 23.55 6.65 47 5.1 Z"

private val discCenter = Offset(50f, 50f)

/** One cached engraving path per size. Both halves use the same orientation at rest. */
private fun engraving(count: Int): Path =
    Path().apply {
        repeat(count) { index ->
            val oval =
                Path().apply {
                    addOval(Rect(-38f, -16f, 38f, 16f))
                    transform(Matrix().apply { rotateZ(index * 180f / count) })
                }
            addPath(oval, discCenter)
        }
    }

/** Stage 0 is neutral. Only the comparison step changes tone. The cut stays open. */
@Composable
public fun SplitDisc(stage: Int, modifier: Modifier = Modifier) {
    DiscFace(stage, modifier)
}

/** Only the first ready access screen requests an entrance. */
@Composable
public fun AccessDisc(settle: Boolean, modifier: Modifier = Modifier) {
    SettlingDisc(settle, systemDiscEnvironment(), modifier)
}

@Composable
internal fun SettlingDisc(
    settle: Boolean,
    environment: DiscEnvironment,
    modifier: Modifier = Modifier,
) {
    val enabled = environment.motion
    val initial = if (settle && enabled) 1f else 0f
    val gap = remember { Animatable(initial) }
    val lines = remember { Animatable(initial) }
    LaunchedEffect(enabled) {
        if (enabled && gap.value > 0f) gap.animateTo(0f, tween(260)) else gap.snapTo(0f)
    }
    LaunchedEffect(enabled) {
        if (enabled && lines.value > 0f) lines.animateTo(0f, tween(310)) else lines.snapTo(0f)
    }
    DiscFace(
        stage = 0,
        modifier = modifier,
        environment = environment,
        spread = { if (enabled) gap.value.coerceIn(0f, 1f) * 3.6f else 0f },
        engravingTurn = { if (enabled) lines.value.coerceIn(0f, 1f) * 6f else 0f },
    )
}

/** Direct manipulation in About. The caller supplies a fraction of the available travel. */
@Composable
public fun TokenDisc(separation: () -> Float, modifier: Modifier = Modifier) {
    DiscFace(
        stage = 0,
        modifier = modifier,
        spread = { separation().coerceIn(0f, 1f) * 5.4f },
        engravingTurn = { separation().coerceIn(0f, 1f) * 6f },
        margin = 1f,
    )
}

@Composable
internal fun DiscFace(
    stage: Int,
    modifier: Modifier = Modifier,
    environment: DiscEnvironment = systemDiscEnvironment(),
    spread: () -> Float = { 0f },
    engravingTurn: () -> Float = { 0f },
    margin: Float = 0f,
) {
    val face = MaterialTheme.colorScheme.onSurface
    val ink = MaterialTheme.colorScheme.surface
    val motion = MaterialTheme.motionScheme
    val emphasis =
        when (stage) {
            1 -> -1f
            2 -> 1f
            else -> 0f
        }
    val tone by animateFloatAsState(emphasis, motion.fastEffectsSpec(), label = "Comparison half")
    val half = remember { PathParser().parsePathString(DISC_HALF_PATH).toPath() }
    Box(
        modifier.aspectRatio(1f).drawWithCache {
            val compact = size.minDimension <= 68.dp.toPx() + 0.5f
            val lines = engraving(if (compact) 8 else 12)
            val stroke = Stroke(if (compact) 1.2f else 0.88f)
            val strength = if (environment.highContrast) 0.94f else 0.68f
            val factor = size.minDimension / (100f + margin * 2f)
            onDrawBehind {
                val accent = if (environment.motion) tone else emphasis
                val distance = spread()
                val angle = engravingTurn()
                scale(factor, pivot = Offset.Zero) {
                    translate(left = margin, top = margin) {
                        for (side in 0..1) {
                            val muted = if (side == 0) accent else -accent
                            val opacity = 1f - muted.coerceIn(0f, 1f) * 0.64f
                            rotate(side * 180f, pivot = discCenter) {
                                translate(left = -distance) {
                                    drawPath(half, face, alpha = opacity)
                                    clipPath(half) {
                                        rotate(
                                            if (side == 0) angle else -angle,
                                            pivot = discCenter,
                                        ) {
                                            drawPath(
                                                lines,
                                                ink,
                                                alpha = opacity * strength,
                                                style = stroke,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

/** Only the current code's accepted, zero-based part indices can advance the indicator. */
public class ScanParts(accepted: Set<Int>, total: Int?) {
    public val total: Int = (total ?: 0).coerceAtLeast(0)
    public val count: Int = accepted.count { it in 0 until this.total }
}

/** The number of parts read is independent of the trust decision. */
@Composable
public fun ScanProgress(parts: ScanParts, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        if (parts.total > 0) {
            val total = parts.total
            val count = parts.count
            Text(stringResource(R.string.scan_progress, count, total))
            LinearProgressIndicator(progress = { count.toFloat() / total })
        } else {
            Text(stringResource(R.string.scan_reading))
            LinearProgressIndicator()
        }
    }
}
