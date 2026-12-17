// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.backPreview
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.core.ffi.VaultEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class WelcomePractice {
    Codes,
    Replies,
}

class WelcomeActions(val practice: (WelcomePractice) -> Unit, val visible: (Boolean) -> Unit)

internal enum class WelcomeStep(val beat: Long? = null) {
    Meet(1080),
    Compare(940),
    Decide(760),
    Ready,
    Call,
    Pair,
    Request,
    Reply,
    Expiry,
    Practice;

    val previous
        get() = if (ordinal > Ready.ordinal) entries[ordinal - 1] else null

    val next
        get() = entries.getOrNull(ordinal + 1)

    val isScene
        get() = this in Call..Expiry

    val index
        get() = ordinal - Call.ordinal

    companion object {
        val sceneCount = Expiry.index + 1
    }
}

/** Only the current lesson owns this progress. No vault data or view references. */
internal class WelcomePlayback(paused: Boolean = false) {
    var paused by mutableStateOf(paused)
    var ticks by mutableIntStateOf(0)
    var cue: Float? = null
    var elapsed = 0L
        private set

    fun remaining(interval: Long) = minOf(20L, interval - elapsed)

    fun didWait(duration: Long, interval: Long): Boolean {
        elapsed += duration
        if (elapsed < interval) return false
        elapsed = 0
        return true
    }
}

internal data class WelcomeLesson(
    val step: WelcomeStep,
    val fromHelp: Boolean = false,
    val playback: WelcomePlayback = WelcomePlayback(),
) {
    fun visibleIn(state: VaultUiState) = if (fromHelp) step else state.welcome(step)

    fun move(next: WelcomeStep) =
        copy(step = next, playback = WelcomePlayback(playback.paused && next.isScene))
}

internal fun VaultUiState.welcome(step: WelcomeStep?): WelcomeStep? = step?.takeIf {
    entry == VaultEntry.CREATE &&
        error == null &&
        !needsReconciliation &&
        operation == null &&
        status == null
}

@Composable
private fun touchExploration(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var exploring by remember(manager) { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return exploring
}

@Composable
internal fun Welcome(
    step: WelcomeStep,
    playback: WelcomePlayback,
    select: (WelcomeStep?) -> Unit,
    practice: (WelcomePractice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val manual = !PactTheme.motionEnabled || touchExploration()
    val page = if (manual && step.beat != null) WelcomeStep.Ready else step
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(step, manual, lifecycle) {
        val beat = step.beat ?: return@LaunchedEffect
        if (lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
        if (manual) select(WelcomeStep.Ready)
        else {
            delay(beat)
            select(step.next)
        }
    }
    val scope = rememberCoroutineScope()
    val exit = remember { Animatable(1f) }
    var leaving by remember { mutableStateOf(false) }
    val motion = MaterialTheme.motionScheme
    fun go(next: WelcomeStep?, exercise: WelcomePractice? = null) {
        if (leaving) return
        if (next != null) {
            select(next)
            return
        }
        leaving = true
        scope.launch {
            if (!manual) exit.animateTo(0f, motion.fastSpatialSpec())
            select(null)
            if (exercise != null) practice(exercise)
        }
    }
    val progress = rememberBackProgress()
    PaneBackHandler(true, progress) { go(page.previous) }
    val frame =
        rememberWelcomeFrame(
            page,
            lifecycle == Lifecycle.State.RESUMED && !leaving,
            manual,
            playback,
        )
    val type by remember(frame) { derivedStateOf { WelcomeTypography(frame.value) } }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .backPreview(progress),
        contentAlignment = Alignment.TopCenter,
    ) {
        val scroll = key(page) { rememberScrollState() }
        Column(
            Modifier.widthIn(max = 500.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = exit.value.coerceIn(0f, 1f)
                    scaleX = 0.985f + 0.015f * alpha
                    scaleY = scaleX
                }
                .verticalScroll(scroll)
                .heightIn(min = maxHeight)
                .padding(horizontal = 26.dp)
                .padding(top = 8.dp, bottom = 22.dp),
        ) {
            WelcomeControls(page, frame.value) { go(it) }
            Spacer(Modifier.weight(1f).heightIn(min = 28.dp))
            WelcomeDrawing(page) { frame.value }
            WelcomeText(type)
            Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 122.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                WelcomeFooter(page, frame.value, manual, ::go, playback, !leaving)
            }
        }
    }
}
