// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.po4yka.pact.core.designsystem.PactMark
import kotlin.math.abs
import kotlinx.coroutines.delay

private const val PLAYBACK_FADE = 0.36f
private const val PLAYBACK_SHRINK = 0.035f
private const val BACK_ROTATION = 180f
private const val SCENE_DURATION_MS = 8_000L
private const val TICK_MS = 50L
private const val SCENE_TICKS = SCENE_DURATION_MS / TICK_MS

/** Keep the native button's colors while retiring both its action and its accessibility node. */
@Composable
private fun ControlLayer(
    amount: Float,
    offset: Float,
    current: Boolean,
    onClick: () -> Unit,
    button: @Composable (() -> Unit) -> Unit,
) {
    Box(Modifier.controlMotion(amount, offset, current)) {
        button { if (current && amount > CONTROL_THRESHOLD) onClick() }
    }
}

internal class WelcomePress {
    val codes = MutableInteractionSource()
    val replies = MutableInteractionSource()
    val vault = MutableInteractionSource()

    @Composable
    fun emphasis(): WelcomeEmphasis {
        val left by codes.collectIsPressedAsState()
        val right by replies.collectIsPressedAsState()
        val center by vault.collectIsPressedAsState()
        val active = left || right || center
        val spec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val code by animateFloatAsState(if (!active || left) 1f else DIM, spec, label = "Codes")
        val reply by animateFloatAsState(if (!active || right) 1f else DIM, spec, label = "Replies")
        return WelcomeEmphasis(code, reply)
    }

    private companion object {
        const val DIM = 0.48f
    }
}

internal data class WelcomeEmphasis(
    val code: Float = 1f,
    val reply: Float = 1f,
)

@Composable
internal fun WelcomeControls(
    page: WelcomeStep,
    frame: WelcomeFrame,
    press: WelcomePress,
    replay: Boolean,
    select: (WelcomeStep?) -> Unit,
) {
    val brand = WelcomeControl.Brand.visibility(frame)
    val back = WelcomeControl.Back.visibility(frame)
    val skip = WelcomeControl.Skip.visibility(frame)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (back > 0f) {
            val current = page == WelcomeStep.Practice
            ControlLayer(back, offset = -6f, current, { select(page.previous) }) { click ->
                IconButton(onClick = click) {
                    Icon(
                        painterResource(R.drawable.vault_back),
                        stringResource(R.string.welcome_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        } else if (brand > 0f) {
            Text(
                stringResource(R.string.welcome_brand),
                modifier = Modifier.controlMotion(brand, offset = -6f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Spacer(Modifier.weight(1f))
        if (skip > 0f) {
            val current = page.previous != null
            ControlLayer(skip, offset = -8f, current, { select(null) }) { click ->
                TextButton(onClick = click, interactionSource = press.vault) {
                    if (frame.mark > 0f) {
                        PactMark(Modifier.size(28.dp).graphicsLayer { alpha = frame.mark })
                        Spacer(Modifier.size(6.dp))
                    }
                    Text(
                        stringResource(
                            if (replay) R.string.welcome_close else R.string.welcome_skip,
                        ),
                    )
                }
            }
        }
    }
}

internal data class WelcomeNavigation(
    val page: WelcomeStep,
    val manual: Boolean,
    val active: Boolean,
    val playback: WelcomePlayback,
    val press: WelcomePress,
)

@Composable
internal fun WelcomeFooter(
    navigation: WelcomeNavigation,
    frame: WelcomeFrame,
    go: (WelcomeStep?, WelcomePractice?) -> Unit,
) {
    val page = navigation.page
    val scene =
        when {
            page.isScene -> page
            frame.start.page.isScene -> frame.start.page
            frame.end.page.isScene -> frame.end.page
            else -> null
        }
    if (scene != null) SceneNavigation(navigation, frame, scene) { go(it, null) }
    val last = frame.start.page == WelcomeStep.Practice || frame.end.page == WelcomeStep.Practice
    val target = if (last) WelcomeStep.Practice else WelcomeStep.Ready
    if (page > WelcomeStep.Ready && frame.start.page != target && frame.end.page != target) return
    val current = navigation.active && page == target
    WelcomeChoices(last, frame, current, navigation.press) { first ->
        navigation.choose(last, first, go)
    }
}

private fun WelcomeNavigation.choose(
    last: Boolean,
    first: Boolean,
    go: (WelcomeStep?, WelcomePractice?) -> Unit,
) {
    if (last) {
        go(null, if (first) WelcomePractice.Codes else WelcomePractice.Replies)
    } else {
        playback.paused = false
        go(if (first) WelcomeStep.Call else null, null)
    }
}

@Composable
private fun SceneNavigation(
    navigation: WelcomeNavigation,
    frame: WelcomeFrame,
    scene: WelcomeStep,
    select: (WelcomeStep?) -> Unit,
) {
    val (page, manual, active, playback) = navigation
    val paused = playback.paused
    val current = page.isScene && active
    val arrows = WelcomeControl.Arrows.visibility(frame)
    val play = WelcomeControl.Playback.visibility(frame)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.controlMotion(WelcomeControl.Meter.visibility(frame), offset = 8f, current)) {
            SceneMeter(
                scene.index,
                playback,
                playing = current && !manual && !paused,
                manual = manual,
            ) {
                select(page.next)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ControlLayer(arrows, offset = 14f, current, { select(page.previous) }) {
                SceneArrow(true, it)
            }
            if (manual) {
                Text(
                    stringResource(
                        R.string.welcome_step,
                        scene.index + 1,
                        WelcomeStep.sceneCount,
                    ),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            } else {
                ControlLayer(play, offset = 10f, current, { playback.paused = !paused }) {
                    PlaybackButton(paused, it)
                }
            }
            ControlLayer(arrows, offset = 14f, current, { select(page.next) }) {
                SceneArrow(false, it)
            }
        }
    }
}

@Composable
private fun PlaybackButton(paused: Boolean, onClick: () -> Unit) {
    val state by
        animateFloatAsState(
            if (paused) 1f else 0f,
            MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "Playback",
        )
    TextButton(onClick = onClick) {
        Text(
            stringResource(if (paused) R.string.welcome_play else R.string.welcome_pause),
            modifier =
                Modifier.graphicsLayer {
                    val press = 1f - abs(2f * state - 1f).coerceAtMost(1f)
                    alpha = 1f - PLAYBACK_FADE * press
                    scaleX = 1f - PLAYBACK_SHRINK * press
                    scaleY = scaleX
                },
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun SceneArrow(back: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
    ) {
        Icon(
            painterResource(R.drawable.vault_arrow),
            stringResource(if (back) R.string.welcome_back else R.string.welcome_forward),
            Modifier.rotate(if (back) BACK_ROTATION else 0f).size(24.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun WelcomeChoices(
    last: Boolean,
    frame: WelcomeFrame,
    current: Boolean,
    press: WelcomePress,
    choose: (Boolean) -> Unit,
) {
    val primary = WelcomeControl.Primary.visibility(frame)
    val secondary = WelcomeControl.Secondary.visibility(frame)
    val action = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ControlLayer(primary, offset = 14f, current, { choose(true) }) { click ->
            Button(
                onClick = click,
                modifier = action,
                enabled = current && primary > CONTROL_THRESHOLD,
                interactionSource = press.codes,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.onBackground,
                        contentColor = colors.background,
                    ),
            ) {
                Text(
                    stringResource(if (last) R.string.welcome_practice else R.string.welcome_start),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ControlLayer(secondary, offset = 18f, current, { choose(false) }) { click ->
            FilledTonalButton(
                onClick = click,
                modifier = action,
                enabled = current && secondary > CONTROL_THRESHOLD,
                interactionSource = press.replies,
            ) {
                Text(
                    stringResource(if (last) R.string.welcome_replies else R.string.welcome_skip),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The fill measures eight seconds of reading time. Pausing retains the current fraction. */
@Composable
private fun SceneMeter(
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
            val fraction =
                when {
                    item < index -> 1f
                    item == index -> (playback.ticks / SCENE_TICKS.toFloat()).coerceAtLeast(0.06f)
                    else -> 0f
                }
            val fill =
                if (manual) fraction
                else
                    animateFloatAsState(
                            fraction,
                            MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "Scene progress",
                        )
                        .value
                        .coerceIn(0f, 1f)
            Box(Modifier.weight(1f).height(4.dp).background(ink.copy(alpha = 0.16f), CircleShape)) {
                Box(Modifier.fillMaxWidth(fill).height(4.dp).background(ink, CircleShape))
            }
        }
    }
}
