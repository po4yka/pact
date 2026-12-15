// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultStatus
import dev.po4yka.pact.core.platform.AuthenticationSupport
import dev.po4yka.pact.core.platform.DeviceSupport

@Composable
fun VaultScreen(model: VaultViewModel, onAbout: () -> Unit, modifier: Modifier = Modifier) {
    val state by model.uiState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (state.status == null && !state.busy && state.error == null && state.entry == null) {
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.checkEntry()
            }
        }
    }
    var attempt by remember { mutableIntStateOf(0) }
    val support = if (state.status == null && !state.busy) deviceSupport(attempt) else null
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
        onAbout = onAbout,
        modifier = modifier,
    ) { status ->
        VaultSettings(
            status,
            state.busy,
            model::save,
            model::rotate,
            model::verifySeed,
            { model.rotateRecipient(status) },
        )
    }
}

@Composable
internal fun VaultContent(
    state: VaultUiState,
    support: SupportCheck?,
    onAccess: (VaultEntry?) -> Unit,
    onLock: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    settings: @Composable (VaultStatus) -> Unit,
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        Scaffold(modifier = modifier, contentWindowInsets = WindowInsets.safeDrawing) { insets ->
            Column(
                modifier =
                    Modifier.fillMaxSize()
                        .padding(insets)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.vault_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                val status = state.status
                if (status == null) {
                    Text(
                        stringResource(R.string.vault_intro),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    VaultMessages(state, onLock)
                    if (!state.busy) {
                        if (support == null) {
                            Text(stringResource(R.string.vault_checking))
                        } else {
                            LockedVaultActions(state, support.report, onAccess)
                            DeviceSupportPanel(state.error, support.report)
                        }
                    }
                } else {
                    settings(status)
                }
                if (status != null) VaultMessages(state, onLock)
                TextButton(
                    onClick = {
                        onLock()
                        onAbout()
                    },
                ) {
                    Text(stringResource(R.string.vault_about))
                }
            }
        }
    }
}

@Composable
private fun LockedVaultActions(
    state: VaultUiState,
    support: DeviceSupport?,
    onAccess: (VaultEntry?) -> Unit,
) {
    if (
        state.checking || (state.entry == null && state.error == null && !state.needsReconciliation)
    ) {
        Text(stringResource(R.string.vault_checking))
        return
    }
    val action =
        when {
            support?.authentication == AuthenticationSupport.SET_LOCK -> null
            state.needsReconciliation && state.entry != VaultEntry.UNLOCK -> null
            else -> state.entry
        }
    val label =
        when (action) {
            VaultEntry.CREATE -> R.string.vault_create
            VaultEntry.RESUME -> R.string.vault_resume
            VaultEntry.UNLOCK -> R.string.vault_unlock
            null -> R.string.vault_retry
        }
    Button(
        onClick = { onAccess(action) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(label))
    }
}

@Composable
private fun VaultMessages(state: VaultUiState, onLock: () -> Unit) {
    Column(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.busy) CircularProgressIndicator()
        if (state.seedVerified) Text(stringResource(R.string.vault_seed_checked))
        if (state.needsReconciliation && state.error != PactErrorCategory.OUTCOME_UNKNOWN) {
            Text(stringResource(R.string.vault_outcome_unknown))
        }
        state.error?.let {
            Text(stringResource(it.message()), style = MaterialTheme.typography.titleMedium)
        }
        if (state.status != null || state.busy) {
            TextButton(onClick = onLock) { Text(stringResource(R.string.vault_lock)) }
        }
    }
}

/**
 * The key generation, the label, and the selected name are the data of the vault: only an
 * accessibility tool gets their nodes (docs/ARCHITECTURE.md §14.9).
 */
@Composable
internal fun VaultSettings(
    status: VaultStatus,
    busy: Boolean,
    save: (String) -> Unit,
    rotate: () -> Unit,
    verify: () -> Unit,
    rotateRecipient: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        var draft by remember(status) { mutableStateOf(status.label) }
        var confirming by remember(status) { mutableStateOf(false) }
        if (confirming) {
            ConfirmRecipientRotation(status, busy, rotateRecipient) { confirming = false }
            return@Column
        }
        VaultNames(status.label, draft, busy) { draft = it }
        Button(onClick = { save(draft) }, enabled = !busy && draft != status.label) {
            Text(stringResource(R.string.vault_save))
        }
        if (draft != status.label) Text(stringResource(R.string.vault_unsaved))
        Text(
            stringResource(R.string.vault_data),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(R.string.vault_data_help))
        Text(
            stringResource(R.string.vault_generation, status.keyGeneration.toString()),
            Modifier.sensitiveData(),
        )
        TextButton(onClick = rotate, enabled = !busy) {
            Text(stringResource(R.string.vault_rotate))
        }
        Text(
            stringResource(R.string.vault_incoming),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(R.string.vault_incoming_help))
        RecipientGenerations(status)
        TextButton(onClick = verify, enabled = !busy) {
            Text(stringResource(R.string.vault_verify_seed))
        }
        TextButton(onClick = { confirming = true }, enabled = !busy) {
            Text(stringResource(R.string.vault_rotate_recipient))
        }
    }
}

@Composable
private fun VaultNames(label: String, draft: String, busy: Boolean, select: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.vault_label),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        val names =
            listOf(
                "Personal" to R.string.vault_personal,
                "Work" to R.string.vault_work,
                "Family" to R.string.vault_family,
            )
        if (label.isNotEmpty() && names.none { it.first == label }) {
            Text(label, Modifier.sensitiveData())
        }
        Column(Modifier.selectableGroup()) {
            names.forEach { (name, resource) ->
                val selected = draft == name
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(
                            selected = selected,
                            enabled = !busy,
                            role = Role.RadioButton,
                            onClick = { select(name) },
                        )
                        .heightIn(min = 48.dp)
                        .padding(vertical = 8.dp)
                        .sensitiveData(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null, enabled = !busy)
                    Text(stringResource(resource), Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun ConfirmRecipientRotation(
    status: VaultStatus,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RecipientGenerations(status)
        Text(stringResource(R.string.vault_recipient_warning))
        Button(onClick = onConfirm, enabled = !busy) {
            Text(stringResource(R.string.vault_confirm_recipient))
        }
        TextButton(onClick = onCancel, enabled = !busy) {
            Text(stringResource(android.R.string.cancel))
        }
    }
}

@Composable
private fun RecipientGenerations(status: VaultStatus) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(
                R.string.vault_recipient_generation,
                status.recipientGeneration.toString(),
            ),
            Modifier.sensitiveData(),
        )
        status.retiringGeneration?.let {
            Text(
                stringResource(R.string.vault_retiring_generation, it.toString()),
                Modifier.sensitiveData(),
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
