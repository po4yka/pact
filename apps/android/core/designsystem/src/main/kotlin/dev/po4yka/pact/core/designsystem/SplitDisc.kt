// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

private const val MAX_HORIZONTAL_TRAVEL_FRACTION = 0.038f
private const val MAX_VERTICAL_TRAVEL_FRACTION = 0.075f
private const val MAX_ROTATION_DEGREES = 1.15f
private const val INACTIVE_HALF_ALPHA = 0.52f
private const val COLOR_OFFSET_COLUMN = 4
private const val HIGH_CONTRAST_SCALE = 1.2f
private const val HIGH_CONTRAST_OFFSET = -25.5f

/** The split agreement at rest. */
@Composable
@NonRestartableComposable
public fun PactMark(modifier: Modifier = Modifier) {
    DiscFace(stage = 0, modifier = modifier)
}

/** Stage 0 is neutral. Only the comparison step changes tone. The cut stays open. */
@Composable
@NonRestartableComposable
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
    val motion = MaterialTheme.motionScheme
    val gap = rememberSettlement(settle, enabled, motion.slowSpatialSpec())
    DiscFace(
        stage = 0,
        modifier = modifier,
        environment = environment,
        spread = { if (enabled) gap.value.coerceIn(0f, 1f) * 0.34f else 0f },
    )
}

@Composable
private fun rememberSettlement(
    settle: Boolean,
    enabled: Boolean,
    spec: FiniteAnimationSpec<Float>,
): Animatable<Float, AnimationVector1D> {
    val animation = remember { Animatable(if (settle && enabled) 1f else 0f) }
    LaunchedEffect(enabled) {
        if (enabled && animation.value > 0f) animation.animateTo(0f, spec) else animation.snapTo(0f)
    }
    return animation
}

/** Direct manipulation in About. The caller supplies a fraction of the available travel. */
@Composable
@NonRestartableComposable
public fun TokenDisc(separation: () -> Float, modifier: Modifier = Modifier) {
    DiscFace(
        stage = 0,
        modifier = modifier,
        spread = separation,
    )
}

@Composable
internal fun DiscFace(
    stage: Int,
    modifier: Modifier = Modifier,
    environment: DiscEnvironment = systemDiscEnvironment(),
    spread: () -> Float = { 0f },
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val motion = MaterialTheme.motionScheme
    val emphasis =
        when (stage) {
            1 -> -1f
            2 -> 1f
            else -> 0f
        }
    val tone by animateFloatAsState(emphasis, motion.fastEffectsSpec(), label = "Comparison half")
    val contrast = remember(environment.highContrast) { sealContrast(environment.highContrast) }
    Box(modifier.aspectRatio(1f)) {
        for (upper in listOf(true, false)) {
            Image(
                painter = painterResource(sealResource(upper, dark)),
                contentDescription = null,
                colorFilter = contrast,
                modifier =
                    Modifier.matchParentSize().graphicsLayer {
                        val direction = if (upper) -1f else 1f
                        val amount = spread().coerceIn(0f, 1f)
                        val shift = amount * amount * (2f - amount)
                        translationX =
                            size.width * direction * shift * MAX_HORIZONTAL_TRAVEL_FRACTION
                        translationY =
                            size.height * direction * amount * MAX_VERTICAL_TRAVEL_FRACTION
                        rotationZ = direction * shift * MAX_ROTATION_DEGREES
                        val active = if (environment.motion) tone else emphasis
                        val muted = (-direction * active).coerceIn(0f, 1f)
                        alpha = 1f - muted * (1f - INACTIVE_HALF_ALPHA)
                    },
            )
        }
    }
}

private fun sealResource(upper: Boolean, dark: Boolean): Int =
    when {
        upper && dark -> R.drawable.pact_north_dark
        upper -> R.drawable.pact_north
        dark -> R.drawable.pact_south_dark
        else -> R.drawable.pact_south
    }

private fun sealContrast(highContrast: Boolean): ColorFilter? {
    if (!highContrast) return null
    val matrix = ColorMatrix()
    for (channel in 0..2) {
        matrix[channel, channel] = HIGH_CONTRAST_SCALE
        matrix[channel, COLOR_OFFSET_COLUMN] = HIGH_CONTRAST_OFFSET
    }
    return ColorFilter.colorMatrix(matrix)
}

/** Only the current code's accepted, zero-based part indices can advance the indicator. */
public class ScanParts(accepted: Set<Int>, total: Int?) {
    public val total: Int = (total ?: 0).coerceAtLeast(0)
    public val count: Int = accepted.count { it in 0 until this.total }
}

/** The number of parts read is independent of the trust decision. */
@Composable
public fun ScanProgress(parts: ScanParts, modifier: Modifier = Modifier) {
    Column(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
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
