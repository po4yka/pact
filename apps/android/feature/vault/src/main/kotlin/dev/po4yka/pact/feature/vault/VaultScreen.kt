// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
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
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PactWindow
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.SinglePane
import dev.po4yka.pact.core.designsystem.inside
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultStatus
import kotlinx.coroutines.flow.SharedFlow

/**
 * The vault screen. [onManualLock] runs after the user chooses the lock action of the top bar. It
 * does not run for a lock that the app does, for example at the background entry.
 */
@Composable
fun VaultScreen(
    model: VaultViewModel,
    welcomeActions: WelcomeActions,
    modifier: Modifier = Modifier,
    onManualLock: () -> Unit = {},
) {
    val state by model.uiState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    VaultLifecycle(model.feedbackEvents, state, model::checkEntry)
    WelcomeOrVault(model.welcome, state, welcomeActions, modifier) { vaultModifier ->
        var attempt by remember { mutableIntStateOf(0) }
        val compression = rememberVaultCompression(state.operation)
        VaultContent(
            state,
            support = if (state.status == null) deviceSupport(attempt) else null,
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
            onLock = {
                model.lock()
                onManualLock()
            },
            entrance = model.discEntrance,
            onHelp = model.welcome::openHelp,
            mode = welcomeActions.mode,
            compression = compression,
            modifier = vaultModifier,
        ) { status ->
            key(model.sessionKey) {
                VaultSettings(
                    status,
                    state.operation,
                    state.completed,
                    model.actionsFor(status),
                    reconciled = state.reconciled,
                    compression = compression,
                )
            }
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
    onHelp: (() -> Unit)? = null,
    mode: String? = null,
    settings: @Composable (VaultStatus) -> Unit,
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        val status = state.status
        val fold = PactTheme.contentFold
        SinglePane(fold = fold?.takeUnless { status != null && it.vertical }) {
            Scaffold(
                modifier = modifier,
                topBar = {
                    VaultTopBar(
                        showLock = status != null || state.busy,
                        onLock = onLock,
                        onHelp = onHelp?.takeIf { state.offersHelp },
                    )
                },
                contentWindowInsets = WindowInsets.safeDrawing,
            ) { insets ->
                BoxWithConstraints(
                    Modifier.fillMaxSize().padding(insets),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    if (status == null) {
                        VaultAccess(
                            VaultAccessState(state, support),
                            onAccess,
                            entrance,
                            compression,
                            mode,
                        )
                    } else {
                        val local =
                            if (fold?.vertical == true) fold.inside(insets, maxWidth, maxHeight)
                            else fold
                        PactWindow(contentFold = local) {
                            OverviewEntrance { settings(status) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shows the overview with one fade-in when the vault opens. The overview has no exit transition:
 * when the vault locks, this function leaves the composition in the same frame (docs/DESIGN.md
 * §2.5). Without motion, the overview appears at once.
 */
@Composable
private fun OverviewEntrance(content: @Composable () -> Unit) {
    val body: @Composable () -> Unit = {
        Column(
            Modifier.widthIn(max = if (PactTheme.contentFold == null) 1100.dp else Dp.Infinity)
                .fillMaxWidth(),
        ) {
            content()
        }
    }
    if (PactTheme.motionEnabled) {
        val visible = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = ExitTransition.None,
        ) {
            body()
        }
    } else {
        body()
    }
}

/**
 * The top app bar of each vault state. It has the screen title, as on iOS. The lock action is in
 * the bar while the vault is open or while an operation runs (DESIGN.md §5.1).
 */
@Composable
private fun VaultTopBar(showLock: Boolean, onLock: () -> Unit, onHelp: (() -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact =
            LocalDensity.current.fontScale > 1.2f &&
                maxWidth.value / LocalDensity.current.fontScale < 340f
        TopAppBar(
            title = {
                Text(stringResource(R.string.vault_title), Modifier.semantics { heading() })
            },
            actions = {
                if (showLock && compact) {
                    IconButton(onClick = onLock) {
                        Icon(
                            painterResource(R.drawable.vault_lock),
                            contentDescription = stringResource(R.string.vault_lock),
                        )
                    }
                } else if (showLock) LockButton(onLock)
                else if (onHelp != null) {
                    IconButton(onClick = onHelp) {
                        Icon(
                            painterResource(DesignR.drawable.symbol_help),
                            stringResource(R.string.welcome_help),
                        )
                    }
                }
            },
            windowInsets =
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        )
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
    entrance: DiscEntrance,
    compression: State<Float>?,
    mode: String?,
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
        if (mode != null && !access.state.busy && access.state.error == null) {
            Text(mode, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        }
        AccessButton(access, onAccess)
        if (!access.state.busy && access.support != null) {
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

/**
 * The button is disabled only during progress. Then it has no filled container, so a filled primary
 * container always shows an available action, also in the dark scheme.
 */
@Composable
private fun AccessButton(access: VaultAccessState, onAccess: (VaultEntry?) -> Unit) {
    val context = LocalContext.current
    Button(
        onClick = {
            if (!access.opensSettings || !openSecuritySettings(context)) onAccess(access.action)
        },
        enabled = !access.showProgress,
        colors =
            ButtonDefaults.buttonColors(
                disabledContainerColor = Color.Transparent,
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
