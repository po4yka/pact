// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.backPreview
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.core.ffi.VaultEntry
import kotlinx.coroutines.delay

private const val SHOW_PROGRESS_MS = 350L
private const val WAIT_SLICE_MS = 20L

enum class WelcomePractice {
    Codes,
    Replies,
}

class WelcomeActions(
    val practice: (WelcomePractice) -> Unit,
    val visible: (Boolean) -> Unit,
    val mode: String? = null,
)

private val greetingCues = listOf(60L, 290L)
private val comparisonCues = listOf(50L, 370L, 180L, 170L, 140L)
private val decisionCues = listOf(50L, 260L)
private val callCues = listOf(120L, 260L, 270L, 260L, 350L, 320L)
private val pairCues = listOf(200L, 430L, 330L, 330L, 480L)
private val requestCues = listOf(240L, 490L, 490L, 470L, 370L)
private val replyCues = listOf(210L, 430L, 490L, 420L, 400L)
private val expiryCues = listOf(180L, 410L, 440L, 440L, 440L)
private val practiceCues = listOf(180L, 340L)

/** Each cue gives the time in milliseconds to read a pose before the spring moves. */
internal enum class WelcomeStep(val cues: List<Long>, val beat: Long? = null) {
    Meet(greetingCues, beat = 650),
    Compare(comparisonCues, beat = 1_100),
    Decide(decisionCues, beat = 650),
    Ready(decisionCues),
    Call(callCues),
    Pair(pairCues),
    Request(requestCues),
    Reply(replyCues),
    Expiry(expiryCues),
    Practice(practiceCues);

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

    fun remaining(interval: Long) = minOf(WAIT_SLICE_MS, interval - elapsed)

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
internal fun WelcomeOrVault(
    guide: WelcomeGuide,
    state: VaultUiState,
    actions: WelcomeActions,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val lesson = guide.current.collectAsStateWithLifecycle().value
    val page = lesson?.visibleIn(state)
    val resolved = state.entry != null || state.error != null
    val pending = !resolved && !guide.checked && lesson?.step == WelcomeStep.Meet
    val fullScreen = (pending || page != null) && state.status == null && !state.busy
    SideEffect { if (resolved && !fullScreen) guide.checked = true }
    DisposableEffect(fullScreen) {
        actions.visible(fullScreen)
        onDispose { actions.visible(false) }
    }
    when {
        !fullScreen -> content(modifier)
        page == null -> InitialVaultCheck(modifier)
        else ->
            Welcome(page, lesson.playback, guide::select, actions.practice, modifier, actions.mode)
    }
}

@Composable
private fun InitialVaultCheck(modifier: Modifier = Modifier) {
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SHOW_PROGRESS_MS)
        waiting = true
    }
    Box(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        if (waiting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProgressIcon()
                Text(stringResource(R.string.vault_checking))
            }
        }
    }
}

@Composable
internal fun Welcome(
    step: WelcomeStep,
    playback: WelcomePlayback,
    select: (WelcomeStep?) -> Unit,
    practice: (WelcomePractice) -> Unit,
    modifier: Modifier = Modifier,
    mode: String? = null,
    replay: Boolean = false,
) {
    val manual = !PactTheme.motionEnabled || touchExploration()
    val page = if (manual && step.beat != null) WelcomeStep.Ready else step
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    OpeningEffect(step, manual, lifecycle, select)
    val press = remember { WelcomePress() }
    var leaving by remember { mutableStateOf(false) }
    fun go(next: WelcomeStep?, exercise: WelcomePractice? = null) {
        if (leaving || lifecycle != Lifecycle.State.RESUMED) return
        if (next != null) {
            select(next)
            return
        }
        leaving = true
        select(null)
        if (exercise != null) practice(exercise)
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
    WelcomeColumn(
        page,
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .backPreview(progress)
            .then(
                if (page.beat == null) Modifier
                else Modifier.pointerInput(Unit) { detectTapGestures { go(WelcomeStep.Ready) } },
            ),
    ) {
        WelcomeControls(page, { frame.value }, press, replay) { go(it) }
        Spacer(Modifier.weight(1f).heightIn(min = 28.dp))
        WelcomeDrawing(page, if (manual) null else press) { frame.value }
        MovingText { frame.value }
        WelcomeIntroduction(page, mode)
        Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
        Box(
            Modifier.fillMaxWidth().heightIn(min = 122.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            WelcomeFooter(
                WelcomeNavigation(page, manual, !leaving, playback, press),
                { frame.value },
                ::go,
            )
        }
    }
}

/** The text layout follows the frame, so only this function composes for each frame. */
@Composable
private fun MovingText(frame: () -> WelcomeFrame) {
    val type by remember(frame) { derivedStateOf { WelcomeTypography(frame()) } }
    WelcomeText(type)
}

@Composable
private fun WelcomeIntroduction(page: WelcomeStep, mode: String?) {
    if (page > WelcomeStep.Ready) return
    val ready = page == WelcomeStep.Ready
    Text(
        stringResource(R.string.welcome_example),
        modifier =
            Modifier.padding(top = 16.dp)
                .then(if (ready) Modifier else Modifier.clearAndSetSemantics {}),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (ready) 1f else 0f),
    )
    if (mode != null) {
        Text(
            mode,
            Modifier.padding(top = 12.dp)
                .then(if (ready) Modifier else Modifier.clearAndSetSemantics {}),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (ready) 1f else 0f),
        )
    }
}

@Composable
private fun OpeningEffect(
    step: WelcomeStep,
    manual: Boolean,
    lifecycle: Lifecycle.State,
    select: (WelcomeStep?) -> Unit,
) {
    LaunchedEffect(step, manual, lifecycle) {
        val beat = step.beat ?: return@LaunchedEffect
        if (lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
        if (manual) select(WelcomeStep.Ready)
        else {
            delay(beat)
            select(step.next)
        }
    }
}

@Composable
private fun WelcomeColumn(
    page: WelcomeStep,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        val scroll = key(page) { rememberScrollState() }
        Column(
            Modifier.widthIn(max = 500.dp)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .heightIn(min = maxHeight)
                .padding(horizontal = 26.dp)
                .padding(top = 8.dp, bottom = 22.dp),
            content = content,
        )
    }
}
