// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics

/** Zero at setup. One or two indicates the comparison step, never a trust or approval state. */
@Composable
public fun SplitDisc(stage: Int, modifier: Modifier = Modifier) {
    val face = MaterialTheme.colorScheme.onSurface
    val ink = MaterialTheme.colorScheme.surface
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val motion = MaterialTheme.motionScheme
    val gap by
        animateFloatAsState(
            if (appeared) 0f else 5f,
            motion.defaultSpatialSpec(),
            label = "Disc gap",
        )
    val left by
        animateFloatAsState(
            if (stage == 2) 0.36f else 1f,
            motion.fastEffectsSpec(),
            label = "First comparison",
        )
    val right by
        animateFloatAsState(
            if (stage == 1) 0.36f else 1f,
            motion.fastEffectsSpec(),
            label = "Second comparison",
        )
    Canvas(modifier.aspectRatio(1f)) {
        scale(size.minDimension / 100f, pivot = Offset.Zero) {
            for (half in 1..2) {
                val first = half == 1
                val edge = if (first) 0f else 100f
                val cut = if (first) -3f else 3f
                val path =
                    Path().apply {
                        moveTo(54f + cut, 0f)
                        lineTo(48f + cut, 48f)
                        lineTo(55f + cut, 52f)
                        lineTo(49f + cut, 100f)
                        lineTo(edge, 100f)
                        lineTo(edge, 0f)
                        close()
                    }
                val opacity = if (first) left else right
                val origin = Offset(50f, 50f)
                translate(left = if (first) -gap else gap) {
                    clipPath(path) {
                        drawCircle(
                            face,
                            radius = 45f,
                            center = origin,
                            alpha = opacity * if (first) 0.94f else 0.79f,
                        )
                        repeat(16) { index ->
                            rotate(index * 11.25f, pivot = origin) {
                                drawOval(
                                    ink,
                                    Offset(11f, 33f),
                                    Size(78f, 34f),
                                    alpha = opacity * 0.72f,
                                    style = Stroke(0.7f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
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
