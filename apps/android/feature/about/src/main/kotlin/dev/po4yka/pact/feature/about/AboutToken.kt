// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.TokenDisc
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun AboutToken(motion: Boolean = PactTheme.motionEnabled) {
    key(motion) { TokenInteraction(motion) }
}

@Composable
private fun TokenInteraction(motion: Boolean) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.motionScheme
    val token = remember(motion, scope, scheme) { TokenMotion(scope, motion, scheme) }
    val open = token.isOpen
    val description = stringResource(R.string.about_token_label)
    val action = stringResource(if (open) R.string.about_token_close else R.string.about_token_open)
    val position =
        stringResource(if (open) R.string.about_token_apart else R.string.about_token_aligned)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(144.dp)) {
            TokenDisc(separation = { token.separation }, modifier = Modifier.matchParentSize())
            Box(
                Modifier.matchParentSize()
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = description
                        if (!motion) stateDescription = position
                    }
                    .tokenGestures(token, motion, action),
            )
        }
        Text(
            stringResource(R.string.about_token_story),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(if (motion) R.string.about_token_hint else R.string.about_token_tap),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A tap shows a ripple in the surface color, which is visible on the seal. A horizontal drag moves
 * the halves when motion is on.
 */
@Composable
private fun Modifier.tokenGestures(token: TokenMotion, motion: Boolean, action: String): Modifier {
    val travel = with(LocalDensity.current) { 44.dp.toPx() }
    val gesture = rememberDraggableState { delta -> token.drag(delta / travel) }
    val open = token.isOpen
    return clickable(
            interactionSource = null,
            indication = ripple(color = MaterialTheme.colorScheme.surface),
            role = Role.Button,
            onClickLabel = action,
        ) {
            token.tap(open)
        }
        .draggable(
            state = gesture,
            orientation = Orientation.Horizontal,
            enabled = motion,
            onDragStarted = { token.startDrag() },
            onDragStopped = { velocity -> token.finishDrag(velocity / travel) },
        )
}

/** The largest release speed, in separations for each second. */
private const val MAX_RELEASE_SPEED = 30f

/**
 * The halves follow the finger. A release continues the speed of the finger with a spring of the
 * motion scheme (docs/DESIGN.md §2.5).
 */
private class TokenMotion(
    private val scope: CoroutineScope,
    private val motion: Boolean,
    scheme: MotionScheme,
) {
    private val open: FiniteAnimationSpec<Float> = scheme.fastSpatialSpec()
    private val settle: FiniteAnimationSpec<Float> = scheme.defaultSpatialSpec()
    private val animation = Animatable(0f)
    private var play: Job? = null
    private var dragging by mutableStateOf(false)
    private var distance by mutableFloatStateOf(0f)

    val isOpen: Boolean
        get() = !motion && animation.value > 0f

    val separation: Float
        get() = if (dragging) abs(distance) else animation.value

    fun tap(wasOpen: Boolean) {
        play?.cancel()
        play = scope.launch {
            if (motion) {
                animation.animateTo(1f, open)
                animation.animateTo(0f, settle)
            } else animation.snapTo(if (wasOpen) 0f else 1f)
        }
    }

    fun startDrag() {
        play?.cancel()
        distance = animation.value
        dragging = true
    }

    fun drag(delta: Float) {
        distance += delta
    }

    /** [speed] is the horizontal speed of the finger, in travels for each second. */
    suspend fun finishDrag(speed: Float) {
        val start = abs(distance).coerceIn(0f, 1f)
        animation.snapTo(start)
        dragging = false
        if (motion) {
            animation.animateTo(0f, settle, initialVelocity = releaseSpeed(distance, speed))
        }
    }
}

/**
 * The speed of the separation at the release, in separations for each second. A positive value
 * opens the halves. Beyond the full travel, an outward movement does not open them more.
 */
internal fun releaseSpeed(distance: Float, speed: Float): Float {
    val outward = if (distance < 0f) -speed else speed
    return when {
        abs(distance) < MIN_SEPARATION -> 0f
        abs(distance) >= 1f && outward > 0f -> 0f
        else -> outward.coerceIn(-MAX_RELEASE_SPEED, MAX_RELEASE_SPEED)
    }
}

private const val MIN_SEPARATION = 0.01f
