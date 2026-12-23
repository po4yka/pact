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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactMark
import kotlin.math.abs

private const val PLAYBACK_FADE = 0.36f
private const val PLAYBACK_SHRINK = 0.035f
private const val BACK_ROTATION = 180f

/** Keep the native button's colors while retiring both its action and its accessibility node. */
@Composable
private fun ControlLayer(
    control: WelcomeControl,
    frame: () -> WelcomeFrame,
    offset: Float,
    current: Boolean,
    onClick: () -> Unit,
    button: @Composable (Boolean, () -> Unit) -> Unit,
) {
    val ready = frameValue(frame) { control.visibility(it) > CONTROL_THRESHOLD } && current
    Box(Modifier.controlMotion(ready, offset) { control.visibility(frame()) }) {
        button(ready) { if (ready) onClick() }
    }
}

/** The caller composes again only when [value] changes, and not for each frame of the motion. */
@Composable
private fun <T> frameValue(frame: () -> WelcomeFrame, value: (WelcomeFrame) -> T): T =
    remember(frame) { derivedStateOf { value(frame()) } }.value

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
    frame: () -> WelcomeFrame,
    press: WelcomePress,
    replay: Boolean,
    select: (WelcomeStep?) -> Unit,
) {
    val brand = frameValue(frame) { WelcomeControl.Brand.visibility(it) > 0f }
    val back = frameValue(frame) { WelcomeControl.Back.visibility(it) > 0f }
    val skip = frameValue(frame) { WelcomeControl.Skip.visibility(it) > 0f }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (back) {
            val current = page == WelcomeStep.Practice
            ControlLayer(
                WelcomeControl.Back,
                frame,
                offset = -6f,
                current,
                { select(page.previous) },
            ) { _, click ->
                IconButton(onClick = click) {
                    Icon(
                        painterResource(R.drawable.vault_back),
                        stringResource(R.string.welcome_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        } else if (brand) {
            val ready =
                frameValue(frame) { WelcomeControl.Brand.visibility(it) > CONTROL_THRESHOLD }
            Text(
                stringResource(R.string.welcome_brand),
                modifier =
                    Modifier.controlMotion(ready, offset = -6f) {
                        WelcomeControl.Brand.visibility(frame())
                    },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Spacer(Modifier.weight(1f))
        if (skip) {
            val current = page.previous != null
            ControlLayer(
                WelcomeControl.Skip,
                frame,
                offset = -8f,
                current,
                { select(null) },
            ) { _, click ->
                TextButton(onClick = click, interactionSource = press.vault) {
                    if (frameValue(frame) { it.mark > 0f }) {
                        PactMark(Modifier.size(28.dp).graphicsLayer { alpha = frame().mark })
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
    frame: () -> WelcomeFrame,
    go: (WelcomeStep?, WelcomePractice?) -> Unit,
) {
    val page = navigation.page
    val (start, end) = frameValue(frame) { it.start.page to it.end.page }
    val scene =
        when {
            page.isScene -> page
            start.isScene -> start
            end.isScene -> end
            else -> null
        }
    if (scene != null) SceneNavigation(navigation, frame, scene) { go(it, null) }
    val last = start == WelcomeStep.Practice || end == WelcomeStep.Practice
    val target = if (last) WelcomeStep.Practice else WelcomeStep.Ready
    if (page > WelcomeStep.Ready && start != target && end != target) return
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
    frame: () -> WelcomeFrame,
    scene: WelcomeStep,
    select: (WelcomeStep?) -> Unit,
) {
    val (page, manual, active, playback) = navigation
    val paused = playback.paused
    val current = page.isScene && active
    val arrows = WelcomeControl.Arrows
    val play = WelcomeControl.Playback
    val meter = WelcomeControl.Meter
    val metered = frameValue(frame) { meter.visibility(it) > CONTROL_THRESHOLD } && current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.controlMotion(metered, offset = 8f) { meter.visibility(frame()) }) {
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
            ControlLayer(arrows, frame, offset = 14f, current, { select(page.previous) }) { _, click
                ->
                SceneArrow(true, click)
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
                ControlLayer(play, frame, offset = 10f, current, { playback.paused = !paused }) {
                    _,
                    click ->
                    PlaybackButton(paused, click)
                }
            }
            ControlLayer(arrows, frame, offset = 14f, current, { select(page.next) }) { _, click ->
                SceneArrow(false, click)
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
    frame: () -> WelcomeFrame,
    current: Boolean,
    press: WelcomePress,
    choose: (Boolean) -> Unit,
) {
    val action = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ControlLayer(
            WelcomeControl.Primary,
            frame,
            offset = 14f,
            current,
            { choose(true) },
        ) { ready, click ->
            Button(
                onClick = click,
                modifier = action,
                enabled = ready,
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
        ControlLayer(
            WelcomeControl.Secondary,
            frame,
            offset = 18f,
            current,
            { choose(false) },
        ) { ready, click ->
            FilledTonalButton(
                onClick = click,
                modifier = action,
                enabled = ready,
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
