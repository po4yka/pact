// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactBackHandler
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.SplitDisc
import dev.po4yka.pact.core.designsystem.backPreview
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.VaultStatus
import kotlinx.coroutines.launch

internal enum class VaultSection(val title: Int) {
    NAME(R.string.vault_label),
    DATA(R.string.vault_data),
    INCOMING(R.string.vault_incoming),
    JOURNAL(R.string.journal_title),
}

private const val OVERVIEW_WIDTH_FRACTION = 0.46f
private const val SLIDE_DISTANCE_DIVISOR = 12

internal class VaultOverview(
    val status: VaultStatus,
    val reconciled: Boolean,
    val hasDraft: Boolean,
    val hapticsEnabled: Boolean,
    val onHapticsChange: (Boolean) -> Unit,
    val compression: State<Float>?,
)

/** Keep selection and scroll position in this unlocked composition only. */
@Composable
internal fun VaultLayout(
    state: VaultOverview,
    modifier: Modifier = Modifier,
    detail: @Composable (VaultSection) -> Unit,
) {
    var selection by remember { mutableStateOf<VaultSection?>(null) }
    val scroll = rememberScrollState()
    val close = { selection = null }
    val overview: @Composable (VaultSection?) -> Unit = { active ->
        Overview(state, active, scroll) { selection = it }
    }
    VaultPanes(selection, close, overview, detail, modifier)
}

@Composable
private fun VaultPanes(
    selection: VaultSection?,
    close: () -> Unit,
    overview: @Composable (VaultSection?) -> Unit,
    detail: @Composable (VaultSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            val overviewWidth = (maxWidth * OVERVIEW_WIDTH_FRACTION).coerceAtMost(440.dp)
            WidePanes(selection, close, overviewWidth, overview, detail)
        } else {
            CompactPanes(selection, close, overview, detail)
        }
    }
}

/**
 * The wide layout. The back gesture shrinks the detail pane, and a completed gesture closes the
 * selection.
 */
@Composable
private fun WidePanes(
    selection: VaultSection?,
    close: () -> Unit,
    overviewWidth: Dp,
    overview: @Composable (VaultSection?) -> Unit,
    detail: @Composable (VaultSection) -> Unit,
) {
    val backProgress = rememberBackProgress()
    PaneBackHandler(enabled = selection != null, progress = backProgress, onBack = close)
    val selected = selection ?: VaultSection.NAME
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(overviewWidth)) { overview(selected) }
        VerticalDivider()
        val pane = Modifier.weight(1f).backPreview(backProgress)
        if (!PactTheme.motionEnabled) {
            Box(pane) { DetailPane(selected, null, detail) }
        } else
            Crossfade(
                targetState = selected,
                modifier = pane,
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "Vault detail",
            ) { section ->
                DetailPane(section, null, detail)
            }
    }
}

/**
 * The compact layout. The back gesture seeks the transition from a detail section to the overview.
 * It calls `seekTo` only here, where the transition is in the composition.
 */
@Composable
private fun CompactPanes(
    selection: VaultSection?,
    close: () -> Unit,
    overview: @Composable (VaultSection?) -> Unit,
    detail: @Composable (VaultSection) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val motionEnabled = PactTheme.motionEnabled
    val transitionState = remember { SeekableTransitionState(selection) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(selection, motionEnabled) {
        if (motionEnabled) transitionState.animateTo(selection)
        else transitionState.snapTo(selection)
    }
    PactBackHandler(
        enabled = selection != null,
        onProgress = { transitionState.seekTo(it, targetState = null) },
        onCancel = { scope.launch { transitionState.animateTo(transitionState.currentState) } },
        onBack = close,
    )
    rememberTransition(transitionState, label = "Vault section").AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
        transitionSpec = {
            val direction = if (targetState == null) -1 else 1
            if (motionEnabled) {
                (fadeIn(motion.defaultEffectsSpec()) +
                        slideInHorizontally(motion.defaultSpatialSpec()) {
                            direction * it / SLIDE_DISTANCE_DIVISOR
                        })
                    .togetherWith(fadeOut(motion.fastEffectsSpec()))
            } else {
                EnterTransition.None togetherWith ExitTransition.None
            }
        },
    ) { section ->
        if (section == null) overview(null) else DetailPane(section, close, detail)
    }
}

@Composable
private fun DetailPane(
    section: VaultSection,
    onBack: (() -> Unit)?,
    detail: @Composable (VaultSection) -> Unit,
) {
    val title = stringResource(section.title)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp)
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.vault_back),
                            stringResource(R.string.vault_back),
                        )
                    }
                }
                Text(
                    title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                detail(section)
            }
        }
    }
}

@Composable
private fun Overview(
    state: VaultOverview,
    active: VaultSection?,
    scroll: ScrollState,
    open: (VaultSection) -> Unit,
) {
    Column(
        Modifier.widthIn(max = 560.dp)
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.reconciled) {
            Text(
                stringResource(R.string.vault_reconciled),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }.sensitiveData(),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OverviewLink(active, VaultSection.NAME, open) { ProfileSummary(state) }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            KeyLink(active, VaultSection.DATA, state.status.keyGeneration, open)
            KeyLink(active, VaultSection.INCOMING, state.status.recipientGeneration, open)
        }
        HapticPreferences(state.hapticsEnabled, state.onHapticsChange)
        OverviewLink(active, VaultSection.JOURNAL, open) {
            Text(
                stringResource(R.string.journal_title),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun RowScope.ProfileSummary(state: VaultOverview) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    if (!largeText)
        SplitDisc(stage = 0, modifier = Modifier.size(68.dp).vaultCompression(state.compression))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (largeText)
            SplitDisc(
                stage = 0,
                modifier = Modifier.size(54.dp).vaultCompression(state.compression),
            )
        Text(
            stringResource(R.string.vault_label),
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            displayName(state.status.label),
            Modifier.sensitiveData(),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            stringResource(R.string.vault_open),
            Modifier.sensitiveData(),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (state.hasDraft) {
            Text(
                stringResource(R.string.vault_draft),
                Modifier.sensitiveData(),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun HapticPreferences(hapticsEnabled: Boolean, onHapticsChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.vault_preferences),
            Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
        )
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(
                        value = hapticsEnabled,
                        role = Role.Switch,
                        onValueChange = onHapticsChange,
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.vault_haptics),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.vault_haptics_help),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = hapticsEnabled, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun KeyLink(
    active: VaultSection?,
    section: VaultSection,
    generation: ULong,
    open: (VaultSection) -> Unit,
) {
    OverviewLink(active, section, open) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(section.title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.vault_key_summary, generation.toString()),
                Modifier.sensitiveData(),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun OverviewLink(
    active: VaultSection?,
    section: VaultSection,
    open: (VaultSection) -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    Surface(
        onClick = { open(section) },
        shape =
            when (section) {
                VaultSection.NAME, VaultSection.JOURNAL -> shape
                VaultSection.DATA ->
                    shape.copy(bottomStart = CornerSize(6.dp), bottomEnd = CornerSize(6.dp))
                VaultSection.INCOMING ->
                    shape.copy(topStart = CornerSize(6.dp), topEnd = CornerSize(6.dp))
            },
        color = if (section == active) colors.secondaryContainer else colors.surfaceContainer,
        modifier =
            Modifier.fillMaxWidth()
                .semantics {
                    if (active != null) selected = section == active
                }
                .sensitiveData(),
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
            Icon(painterResource(R.drawable.vault_arrow), contentDescription = null)
        }
    }
}

@Composable
@ReadOnlyComposable
private fun displayName(label: String): String =
    when (label) {
        "" -> stringResource(R.string.vault_default_name)
        "Personal" -> stringResource(R.string.vault_personal)
        "Work" -> stringResource(R.string.vault_work)
        "Family" -> stringResource(R.string.vault_family)
        else -> label
    }
