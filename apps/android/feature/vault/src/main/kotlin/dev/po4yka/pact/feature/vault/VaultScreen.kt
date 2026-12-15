// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import dev.po4yka.pact.core.designsystem.SplitDisc
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultStatus
import dev.po4yka.pact.core.platform.AuthenticationSupport

@Composable
fun VaultScreen(model: VaultViewModel, modifier: Modifier = Modifier) {
    val state by model.uiState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val hapticsEnabled by model.hapticsEnabled.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    LaunchedEffect(model, lifecycle, view) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.feedbackEvents.collect { event ->
                view.performHapticFeedback(
                    when (event) {
                        VaultFeedback.CONFIRM -> HapticFeedbackConstants.CONFIRM
                        VaultFeedback.REJECT -> HapticFeedbackConstants.REJECT
                    },
                )
            }
        }
    }
    if (state.status == null && !state.busy && state.error == null && state.entry == null) {
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.checkEntry()
            }
        }
    }
    var attempt by remember { mutableIntStateOf(0) }
    val support = if (state.status == null) deviceSupport(attempt) else null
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
        modifier = modifier,
    ) { status ->
        key(model.sessionKey) {
            VaultSettings(
                status,
                state.operation,
                state.completed,
                model::save,
                model::rotate,
                model::verifySeed,
                { model.rotateRecipient(status) },
                reconciled = state.reconciled,
                hapticsEnabled = hapticsEnabled,
                onHapticsChange = model::setHapticsEnabled,
            )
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
    settings: @Composable (VaultStatus) -> Unit,
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        Scaffold(modifier = modifier, contentWindowInsets = WindowInsets.safeDrawing) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                val status = state.status
                if (status == null) {
                    VaultAccess(state, support, onAccess, onLock)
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
    state: VaultUiState,
    support: SupportCheck?,
    onAccess: (VaultEntry?) -> Unit,
    onLock: () -> Unit,
) {
    val report = support?.report
    val needsLock = report?.authentication == AuthenticationSupport.SET_LOCK
    val action =
        when {
            state.operation == VaultOperation.CREATE -> VaultEntry.CREATE
            state.operation == VaultOperation.RESUME -> VaultEntry.RESUME
            state.operation == VaultOperation.UNLOCK -> VaultEntry.UNLOCK
            needsLock -> null
            state.needsReconciliation && state.entry != VaultEntry.UNLOCK -> null
            else -> state.entry
        }
    val checking =
        state.checking ||
            support == null ||
            (action == null && state.error == null && !state.needsReconciliation && !needsLock)
    val title =
        when {
            state.needsReconciliation -> R.string.vault_uncertain_title
            state.error == PactErrorCategory.CANCELLED ->
                if (state.cancelledWhileOpen) R.string.vault_action_cancelled
                else R.string.vault_sign_in_cancelled
            state.error != null -> R.string.vault_failure_title
            needsLock -> R.string.vault_set_lock_title
            checking -> R.string.vault_title
            action == VaultEntry.CREATE -> R.string.vault_new_title
            action == VaultEntry.RESUME -> R.string.vault_resume_title
            else -> R.string.vault_locked_title
        }
    Column(
        Modifier.widthIn(max = 480.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (action == VaultEntry.CREATE || action == VaultEntry.UNLOCK) {
            val opening = state.operation == VaultOperation.UNLOCK
            val scale by
                animateFloatAsState(
                    targetValue =
                        if (opening && ValueAnimator.areAnimatorsEnabled()) 0.965f else 1f,
                    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "Opening vault",
                )
            SplitDisc(
                stage = 0,
                modifier =
                    Modifier.size(100.dp).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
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
            stringResource(title),
            Modifier.semantics { heading() }.sensitiveData(),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        VaultMessages(state)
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
        val showGuidance =
            action == VaultEntry.UNLOCK ||
                (report?.authentication != AuthenticationSupport.STRONG_BIOMETRIC &&
                    report?.authentication != AuthenticationSupport.DEVICE_CREDENTIAL)
        if (report != null && showGuidance) {
            AuthenticationGuidance(report)
        }
        val label =
            when {
                checking -> R.string.vault_checking
                state.operation == VaultOperation.CREATE -> R.string.vault_creating
                state.operation == VaultOperation.RESUME -> R.string.vault_resuming
                state.operation == VaultOperation.UNLOCK -> R.string.vault_unlocking
                action == VaultEntry.CREATE -> R.string.vault_create
                action == VaultEntry.RESUME -> R.string.vault_resume
                action == VaultEntry.UNLOCK -> R.string.vault_unlock
                state.error == PactErrorCategory.CANCELLED && !state.needsReconciliation ->
                    R.string.vault_try_again
                else -> R.string.vault_retry
            }
        Button(
            onClick = { onAccess(action) },
            enabled = !checking && !state.busy,
            colors =
                ButtonDefaults.buttonColors(
                    disabledContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            modifier =
                Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                },
        ) {
            if (checking || state.busy) ProgressIcon()
            Text(
                stringResource(label),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
        if (state.busy) {
            Box(Modifier.heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                LockButton(onLock)
            }
        } else if (support != null) {
            DeviceSupportPanel(state.error, report, showGuidance)
        }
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

@Composable
private fun VaultMessages(state: VaultUiState) {
    if (state.error == null && !state.needsReconciliation) return
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }.sensitiveData(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.needsReconciliation && state.error != PactErrorCategory.OUTCOME_UNKNOWN) {
            Text(stringResource(R.string.vault_outcome_unknown), Modifier.sensitiveData())
        }
        state.error?.let {
            Text(
                stringResource(it.message()),
                Modifier.sensitiveData(),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

private fun PactErrorCategory.message(): Int =
    when (this) {
        PactErrorCategory.UNSUPPORTED_CAPABILITY -> R.string.vault_unsupported
        PactErrorCategory.LOCKED -> R.string.vault_locked
        PactErrorCategory.CANCELLED -> R.string.vault_cancelled
        PactErrorCategory.INVALID_EVIDENCE -> R.string.vault_invalid
        PactErrorCategory.STALE_STATE -> R.string.vault_stale
        PactErrorCategory.STORAGE_FAILURE -> R.string.vault_storage
        PactErrorCategory.MALFORMED_INPUT -> R.string.vault_malformed
        PactErrorCategory.INTERNAL_FAILURE -> R.string.vault_internal
        PactErrorCategory.OUTCOME_UNKNOWN -> R.string.vault_outcome_unknown
    }
