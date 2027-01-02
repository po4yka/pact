// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.ProtectDialogWindow
import dev.po4yka.pact.core.designsystem.SinglePane
import dev.po4yka.pact.core.designsystem.WindowDialog
import dev.po4yka.pact.core.designsystem.rememberEmphasis
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.VaultStatus

private class NameDraft(val original: String, val selection: String)

private class VaultDetails(
    val status: VaultStatus,
    val operation: VaultOperation?,
    val completed: VaultOperation?,
    val emphasis: State<Float>,
) {
    val busy = operation != null
}

/** A draft belongs to a session. Confirmation belongs to one exact snapshot in that session. */
@Composable
internal fun VaultSettings(
    status: VaultStatus,
    operation: VaultOperation?,
    completed: VaultOperation?,
    actions: VaultActions,
    modifier: Modifier = Modifier,
    reconciled: Boolean = false,
    compression: State<Float>? = null,
) {
    var draft by remember { mutableStateOf<NameDraft?>(null) }
    val current = draft?.takeUnless { it.selection == status.label }
    LaunchedEffect(status.label) {
        if (draft?.selection == status.label) draft = null
    }
    val details = VaultDetails(status, operation, completed, rememberEmphasis(completed != null))
    val overview =
        VaultOverview(
            status,
            reconciled,
            current != null,
            compression,
        )
    val journal = remember(status) { JournalPosition() }
    VaultLayout(overview, modifier) { section ->
        when (section) {
            VaultSection.NAME -> NameSettings(details, current, actions.save) { draft = it }
            VaultSection.DATA -> DataSettings(details, actions.rotate)
            VaultSection.INCOMING -> IncomingSettings(details, actions)
            VaultSection.JOURNAL -> JournalSettings(status, operation, completed, actions, journal)
        }
    }
}

@Composable
private fun SettingsColumn(content: @Composable () -> Unit) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        content()
    }
}

@Composable
private fun NameSettings(
    details: VaultDetails,
    current: NameDraft?,
    save: (String) -> Unit,
    setDraft: (NameDraft?) -> Unit,
) {
    val label = details.status.label
    val changed = current != null
    val conflict = changed && current.original != label
    SettingsColumn {
        VaultNames(label, current?.selection ?: label, details.busy) {
            setDraft(if (it == label) null else NameDraft(label, it))
        }
        when {
            conflict -> Notice(R.string.vault_changed)
            changed -> Notice(R.string.vault_unsaved)
        }
        if (conflict) {
            TextButton(onClick = { setDraft(null) }, enabled = !details.busy) {
                Text(stringResource(R.string.vault_use_saved))
            }
        }
        SaveNameButton(details, current, conflict, save)
        if (details.completed == VaultOperation.SAVE && !changed)
            Notice(R.string.vault_saved, details.emphasis)
    }
}

@Composable
private fun SaveNameButton(
    details: VaultDetails,
    current: NameDraft?,
    conflict: Boolean,
    save: (String) -> Unit,
) {
    Button(
        onClick = { current?.let { save(it.selection) } },
        enabled = !details.busy && current != null && !conflict,
    ) {
        VaultActionLabel(
            details.operation == VaultOperation.SAVE,
            R.string.vault_saving,
            R.string.vault_save,
        )
    }
}

@Composable
private fun DataSettings(details: VaultDetails, rotate: () -> Unit) {
    SettingsColumn {
        Text(
            stringResource(R.string.vault_data_help),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            stringResource(R.string.vault_generation, details.status.keyGeneration.toString()),
            Modifier.sensitiveData(),
        )
        var confirming by remember(details.status, details.operation) { mutableStateOf(false) }
        if (confirming) {
            ConfirmDataKeyChange(
                onConfirm = {
                    confirming = false
                    rotate()
                },
                onCancel = { confirming = false },
            )
        }
        TextButton(onClick = { confirming = true }, enabled = !details.busy) {
            VaultActionLabel(
                details.operation == VaultOperation.ROTATE_DATA,
                R.string.vault_rotating_data,
                R.string.vault_rotate,
            )
        }
        if (details.completed == VaultOperation.ROTATE_DATA)
            Notice(R.string.vault_rotated_data, details.emphasis)
    }
}

@Composable
private fun IncomingSettings(details: VaultDetails, actions: VaultActions) {
    SettingsColumn {
        Text(
            stringResource(R.string.vault_incoming_help),
            style = MaterialTheme.typography.bodyMedium,
        )
        RecipientGenerations(details.status)
        TextButton(onClick = actions.verify, enabled = !details.busy) {
            VaultActionLabel(
                details.operation == VaultOperation.VERIFY,
                R.string.vault_checking_seed,
                R.string.vault_verify_seed,
            )
        }
        if (details.completed == VaultOperation.VERIFY)
            Notice(R.string.vault_seed_checked, details.emphasis)
        RotateRecipient(details.status, details.operation, actions.rotateRecipient)
        if (details.completed == VaultOperation.ROTATE_RECIPIENT)
            Notice(R.string.vault_rotated_recipient, details.emphasis)
    }
}

@Composable
private fun Notice(message: Int, emphasis: State<Float>? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent =
        if (emphasis == null) Modifier
        else
            Modifier.drawBehind {
                    drawRoundRect(
                        ink,
                        cornerRadius = CornerRadius(8.dp.toPx()),
                        alpha = emphasis.value * 0.06f,
                    )
                }
                .padding(horizontal = 10.dp, vertical = 6.dp)
    Text(
        stringResource(message),
        accent.semantics { liveRegion = LiveRegionMode.Polite }.sensitiveData(),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun VaultNames(label: String, draft: String, busy: Boolean, select: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
private fun RotateRecipient(
    status: VaultStatus,
    operation: VaultOperation?,
    onConfirm: () -> Unit,
) {
    var confirming by remember(status, operation) { mutableStateOf(false) }
    val source = remember { FocusRequester() }
    TextButton(
        onClick = { confirming = true },
        enabled = operation == null,
        modifier = Modifier.focusRequester(source),
    ) {
        VaultActionLabel(
            operation == VaultOperation.ROTATE_RECIPIENT,
            R.string.vault_rotating_recipient,
            R.string.vault_rotate_recipient,
        )
    }
    if (confirming) {
        ConfirmRecipientRotation(
            status,
            onConfirm = {
                confirming = false
                onConfirm()
            },
            onCancel = {
                confirming = false
                source.requestFocus()
            },
        )
    }
}

/** Scroll the actions with the warning so that a large font cannot push the warning offscreen. */
@Composable
private fun ConfirmRecipientRotation(
    status: VaultStatus,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val warning: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(R.string.vault_recipient_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(stringResource(R.string.vault_recipient_warning))
                RecipientGenerations(status)
                Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.vault_confirm_recipient))
                }
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        }
    }
    if (PactTheme.windowFold == null) {
        Dialog(
            onDismissRequest = onCancel,
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    usePlatformDefaultWidth = false,
                ),
        ) {
            ProtectDialogWindow()
            warning()
        }
    } else {
        WindowDialog(onCancel) { fold ->
            SinglePane(fold = fold) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { warning() }
            }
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
