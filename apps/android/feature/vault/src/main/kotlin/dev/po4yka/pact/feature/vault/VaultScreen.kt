// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultStatus
import kotlinx.coroutines.flow.SharedFlow

@Composable
fun VaultScreen(model: VaultViewModel, modifier: Modifier = Modifier) {
    val state by model.uiState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val hapticsEnabled by model.hapticsEnabled.collectAsStateWithLifecycle()
    VaultLifecycle(model.feedbackEvents, state, model::checkEntry)
    var attempt by remember { mutableIntStateOf(0) }
    val support = if (state.status == null) deviceSupport(attempt) else null
    val compression = rememberVaultCompression(state.operation)
    VaultContent(
        state,
        support,
        onAccess = { action ->
            when (action) {
                VaultEntry.CREATE,
                VaultEntry.RESUME -> model.create()
                VaultEntry.UNLOCK -> model.unlock()
                null -> {
                    attempt++
                    model.checkEntry()
                }
            }
        },
        onLock = model::lock,
        entrance = model.discEntrance,
        compression = compression,
        modifier = modifier,
    ) { status ->
        key(model.sessionKey) {
            VaultSettings(
                status,
                state.operation,
                state.completed,
                VaultActions(
                    save = model::save,
                    rotate = model::rotate,
                    verify = model::verifySeed,
                    rotateRecipient = { model.rotateRecipient(status) },
                ),
                reconciled = state.reconciled,
                compression = compression,
                hapticsEnabled = hapticsEnabled,
                onHapticsChange = model::setHapticsEnabled,
            )
        }
    }
}

@Composable
private fun VaultLifecycle(
    events: SharedFlow<VaultFeedback>,
    state: VaultUiState,
    checkEntry: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    LaunchedEffect(events, lifecycle, view) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            events.collect { event ->
                view.performHapticFeedback(
                    when (event) {
                        VaultFeedback.CONFIRM -> HapticFeedbackConstants.CONFIRM
                        VaultFeedback.REJECT -> HapticFeedbackConstants.REJECT
                    },
                )
            }
        }
    }
    val awaitingEntry = state.entry == null && state.error == null
    if (state.status == null && !state.busy && awaitingEntry) {
        LaunchedEffect(checkEntry, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                checkEntry()
            }
        }
    }
}

@Composable
internal fun VaultContent(
    state: VaultUiState,
    support: SupportCheck?,
    onAccess: (VaultEntry?) -> Unit,
    onLock: () -> Unit,
    modifier: Modifier = Modifier,
    entrance: DiscEntrance = remember { DiscEntrance() },
    compression: State<Float>? = null,
    settings: @Composable (VaultStatus) -> Unit,
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        Scaffold(modifier = modifier, contentWindowInsets = WindowInsets.safeDrawing) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                val status = state.status
                if (status == null) {
                    VaultAccess(
                        VaultAccessState(state, support),
                        onAccess,
                        onLock,
                        entrance,
                        compression,
                    )
                } else {
                    Column(Modifier.widthIn(max = 1100.dp).fillMaxWidth()) {
                        VaultHeader(onLock)
                        settings(status)
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultHeader(onLock: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact =
            LocalDensity.current.fontScale > 1.2f &&
                maxWidth.value / LocalDensity.current.fontScale < 340f
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.vault_title),
                Modifier.weight(1f).semantics { heading() },
                style =
                    if (compact) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.headlineMedium,
            )
            if (compact) {
                IconButton(onClick = onLock) {
                    Icon(
                        painterResource(R.drawable.vault_lock),
                        contentDescription = stringResource(R.string.vault_lock),
                    )
                }
            } else LockButton(onLock)
        }
    }
}

@Composable
private fun LockButton(onLock: () -> Unit) {
    TextButton(onClick = onLock) {
        Icon(
            painterResource(R.drawable.vault_lock),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Text(stringResource(R.string.vault_lock), Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun VaultAccess(
    access: VaultAccessState,
    onAccess: (VaultEntry?) -> Unit,
    onLock: () -> Unit,
    entrance: DiscEntrance,
    compression: State<Float>?,
) {
    Column(
        Modifier.widthIn(max = 480.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        AccessHeader(access, entrance, compression)
        VaultMessages(access.state)
        AccessGuidance(access)
        AccessButton(access, onAccess)
        if (access.state.busy) {
            Box(Modifier.heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                LockButton(onLock)
            }
        } else if (access.support != null) {
            DeviceSupportPanel(access.state.error, access.report, access.showGuidance)
        }
    }
}

@Composable
private fun AccessHeader(
    access: VaultAccessState,
    entrance: DiscEntrance,
    compression: State<Float>?,
) {
    if (access.showDisc) {
        VaultAccessDisc(entrance, compression)
    } else {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Icon(
                painterResource(R.drawable.vault_lock),
                contentDescription = null,
                modifier = Modifier.padding(20.dp).size(36.dp),
            )
        }
    }
    Text(
        stringResource(access.title),
        Modifier.semantics { heading() }.sensitiveData(),
        style = MaterialTheme.typography.headlineMedium,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun AccessGuidance(access: VaultAccessState) {
    val action = access.action
    if (action == VaultEntry.CREATE || action == VaultEntry.RESUME) {
        Text(
            stringResource(
                if (action == VaultEntry.CREATE) R.string.vault_intro
                else R.string.vault_resume_help,
            ),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    if (access.report != null && access.showGuidance) {
        AuthenticationGuidance(access.report)
    }
}

@Composable
private fun AccessButton(access: VaultAccessState, onAccess: (VaultEntry?) -> Unit) {
    Button(
        onClick = { onAccess(access.action) },
        enabled = !access.showProgress,
        colors =
            ButtonDefaults.buttonColors(
                disabledContentColor = MaterialTheme.colorScheme.onSurface,
            ),
        modifier =
            Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics {
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        if (access.showProgress) ProgressIcon()
        Text(
            stringResource(access.label),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ProgressIcon() {
    CircularProgressIndicator(
        modifier = Modifier.padding(end = 10.dp).size(18.dp),
        strokeWidth = 2.dp,
        color = MaterialTheme.colorScheme.onSurface,
    )
}
