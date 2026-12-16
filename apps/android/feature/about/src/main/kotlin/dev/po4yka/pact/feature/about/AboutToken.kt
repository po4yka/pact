// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
    val token = remember(motion, scope) { TokenMotion(scope, motion) }
    val travel = with(LocalDensity.current) { 44.dp.toPx() }
    val gesture = rememberDraggableState { delta -> token.drag(delta / travel) }
    val open = token.open
    val description = stringResource(R.string.about_token_label)
    val action = stringResource(if (open) R.string.about_token_close else R.string.about_token_open)
    val position =
        stringResource(if (open) R.string.about_token_apart else R.string.about_token_aligned)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TokenDisc(
            separation = { token.separation },
            modifier =
                Modifier.size(144.dp)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = description
                        if (!motion) stateDescription = position
                    }
                    .clickable(role = Role.Button, onClickLabel = action) { token.tap(open) }
                    .draggable(
                        state = gesture,
                        orientation = Orientation.Horizontal,
                        enabled = motion,
                        onDragStarted = { token.startDrag() },
                        onDragStopped = { token.finishDrag() },
                    ),
        )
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

private const val OPEN_DURATION_MILLIS = 180
private const val RETURN_DURATION_MILLIS = 260

private class TokenMotion(private val scope: CoroutineScope, private val motion: Boolean) {
    private val animation = Animatable(0f)
    private var play: Job? = null
    private var dragging by mutableStateOf(false)
    private var distance by mutableFloatStateOf(0f)

    val open: Boolean
        get() = !motion && animation.value > 0f

    val separation: Float
        get() = if (dragging) abs(distance) else animation.value

    fun tap(wasOpen: Boolean) {
        play?.cancel()
        play = scope.launch {
            if (motion) {
                animation.animateTo(1f, tween(OPEN_DURATION_MILLIS))
                animation.animateTo(0f, tween(RETURN_DURATION_MILLIS))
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

    suspend fun finishDrag() {
        animation.snapTo(abs(distance).coerceIn(0f, 1f))
        dragging = false
        if (motion) animation.animateTo(0f, tween(RETURN_DURATION_MILLIS))
    }
}
