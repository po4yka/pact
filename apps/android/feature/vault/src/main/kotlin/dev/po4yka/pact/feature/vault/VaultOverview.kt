// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.activity.OnBackPressedCallback
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.SplitDisc
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.VaultStatus

internal enum class VaultSection(val title: Int) {
    NAME(R.string.vault_label),
    DATA(R.string.vault_data),
    INCOMING(R.string.vault_incoming),
}

/** Keep selection and scroll position in this unlocked composition only. */
@Composable
internal fun VaultLayout(
    status: VaultStatus,
    reconciled: Boolean,
    hasDraft: Boolean,
    hapticsEnabled: Boolean,
    onHapticsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compression: State<Float>? = null,
    detail: @Composable (VaultSection) -> Unit,
) {
    var selection by remember { mutableStateOf<VaultSection?>(null) }
    val scroll = rememberScrollState()
    val motion = MaterialTheme.motionScheme
    val close = { selection = null }
    if (selection != null) {
        val view = LocalView.current
        DisposableEffect(view) {
            val owner = checkNotNull(view.findViewTreeOnBackPressedDispatcherOwner())
            val callback =
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() = close()
                }
            owner.onBackPressedDispatcher.addCallback(owner, callback)
            onDispose { callback.remove() }
        }
    }
    val overview: @Composable (VaultSection?) -> Unit = { active ->
        Overview(
            status,
            active,
            scroll,
            reconciled,
            hasDraft,
            hapticsEnabled,
            onHapticsChange,
            compression,
        ) {
            selection = it
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth >= 720.dp) {
            val selected = selection ?: VaultSection.NAME
            Row(Modifier.fillMaxSize()) {
                Box(
                    Modifier.width((this@BoxWithConstraints.maxWidth * 0.46f).coerceAtMost(440.dp)),
                ) {
                    overview(selected)
                }
                VerticalDivider()
                Crossfade(
                    targetState = selected,
                    modifier = Modifier.weight(1f),
                    animationSpec = motion.fastEffectsSpec(),
                    label = "Vault detail",
                ) { section ->
                    DetailPane(section, null, detail)
                }
            }
        } else {
            AnimatedContent(
                targetState = selection,
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
                transitionSpec = {
                    val direction = if (targetState == null) -1 else 1
                    (fadeIn(motion.defaultEffectsSpec()) +
                            slideInHorizontally(motion.defaultSpatialSpec()) {
                                direction * it / 12
                            })
                        .togetherWith(fadeOut(motion.fastEffectsSpec()))
                },
                label = "Vault section",
            ) { section ->
                if (section == null) overview(null) else DetailPane(section, close, detail)
            }
        }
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
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    detail(section)
                }
            }
        }
    }
}

@Composable
private fun Overview(
    status: VaultStatus,
    active: VaultSection?,
    scroll: ScrollState,
    reconciled: Boolean,
    hasDraft: Boolean,
    hapticsEnabled: Boolean,
    onHapticsChange: (Boolean) -> Unit,
    compression: State<Float>?,
    open: (VaultSection) -> Unit,
) {
    Column(
        Modifier.widthIn(max = 560.dp)
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (reconciled) {
            Text(
                stringResource(R.string.vault_reconciled),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }.sensitiveData(),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OverviewLink(active, VaultSection.NAME, open) {
            val largeText = LocalDensity.current.fontScale > 1.3f
            if (!largeText)
                SplitDisc(stage = 0, modifier = Modifier.size(68.dp).vaultCompression(compression))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (largeText)
                    SplitDisc(
                        stage = 0,
                        modifier = Modifier.size(54.dp).vaultCompression(compression),
                    )
                Text(
                    stringResource(R.string.vault_label),
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    displayName(status.label),
                    Modifier.sensitiveData(),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(R.string.vault_open),
                    Modifier.sensitiveData(),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (hasDraft) {
                    Text(
                        stringResource(R.string.vault_draft),
                        Modifier.sensitiveData(),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            KeyLink(active, VaultSection.DATA, status.keyGeneration, open)
            KeyLink(active, VaultSection.INCOMING, status.recipientGeneration, open)
        }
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
                VaultSection.NAME -> shape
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
private fun displayName(label: String): String =
    when (label) {
        "" -> stringResource(R.string.vault_default_name)
        "Personal" -> stringResource(R.string.vault_personal)
        "Work" -> stringResource(R.string.vault_work)
        "Family" -> stringResource(R.string.vault_family)
        else -> label
    }
