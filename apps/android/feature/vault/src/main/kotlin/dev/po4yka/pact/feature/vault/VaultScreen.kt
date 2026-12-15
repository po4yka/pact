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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultStatus

@Composable
fun VaultScreen(model: VaultViewModel, onAbout: () -> Unit, modifier: Modifier = Modifier) {
    val state by model.uiState.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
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
                    LockedVaultActions(state.busy, model::unlock, model::create)
                } else {
                    VaultSettings(
                        status,
                        state.busy,
                        model::save,
                        model::rotate,
                        model::verifySeed,
                        { model.rotateRecipient(status) },
                    )
                }
                VaultMessages(state, onLock = model::lock)
                if (status == null && !state.busy) DeviceSupportPanel(state.error)
                TextButton(
                    onClick = {
                        model.lock()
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
private fun LockedVaultActions(busy: Boolean, onUnlock: () -> Unit, onCreate: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onUnlock, enabled = !busy) { Text(stringResource(R.string.vault_unlock)) }
        TextButton(onClick = onCreate, enabled = !busy) {
            Text(stringResource(R.string.vault_create))
        }
    }
}

@Composable
private fun VaultMessages(state: VaultUiState, onLock: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.busy) CircularProgressIndicator()
        if (state.seedVerified) Text(stringResource(R.string.vault_seed_checked))
        if (state.needsReconciliation && state.error != PactErrorCategory.OUTCOME_UNKNOWN) {
            Text(stringResource(R.string.vault_outcome_unknown))
        }
        state.error?.let { Text(stringResource(it.message())) }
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
        Text(
            stringResource(R.string.vault_generation, status.keyGeneration.toString()),
            Modifier.sensitiveData(),
        )
        VaultNames(status.label, draft, busy) { draft = it }
        Button(onClick = { save(draft) }, enabled = !busy && draft != status.label) {
            Text(stringResource(R.string.vault_save))
        }
        TextButton(onClick = rotate, enabled = !busy) {
            Text(stringResource(R.string.vault_rotate))
        }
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
        Text(stringResource(R.string.vault_label))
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
