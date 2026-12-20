// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact

private const val ALIAS_BYTES = 64

internal val SavedContact.effectiveAccess: ContactAccess
    get() = when {
        access == ContactAccess.Paused -> ContactAccess.Paused
        remote != null -> ContactAccess.Checks
        else -> access
    }

internal class DirectoryFilter {
    var query by mutableStateOf("")
    var access by mutableStateOf<ContactAccess?>(null)
    var open by mutableStateOf(false)

    fun matching(devices: List<SavedContact>): List<SavedContact> {
        val search = query.trim()
        return devices.filter {
            (access == null || it.effectiveAccess == access) &&
                (it.deviceId.contains(search, true) || it.name.contains(search, true) ||
                    it.localAlias?.contains(search, true) == true)
        }
    }

    fun reset() {
        access = null
        query = ""
        open = false
    }
}

private fun ContactAccess.filterLabel(): Int = when (this) {
    ContactAccess.Ordinary -> R.string.directory_ordinary
    ContactAccess.Checks -> R.string.directory_checks
    ContactAccess.Paused -> R.string.directory_paused
}

@Composable
internal fun SearchDevices(filter: DirectoryFilter, empty: Boolean) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        if (filter.open) {
            Field(R.string.directory_query, filter.query, true) { filter.query = it }
            ContactAccess.entries.forEach { access ->
                val label = stringResource(access.filterLabel())
                TextButton({ filter.access = if (filter.access == access) null else access }) {
                    Text(if (filter.access == access) stringResource(R.string.directory_applied, label) else label)
                }
            }
            if (empty) Text(stringResource(R.string.directory_empty))
            TextButton(filter::reset) { Text(stringResource(R.string.directory_reset)) }
        } else {
            TextButton({ filter.open = true }) { Text(stringResource(R.string.directory_search)) }
        }
    }
}

@Composable
internal fun ContactDetails(model: InboxModel, book: ContactBook, contact: SavedContact) {
    var showing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.directory_details)
    TextButton(
        { showing = true },
        Modifier.sensitiveData().semantics { contentDescription = "$title · ${contact.label}" },
    ) { Text(title) }
    if (!showing) return
    var value by remember { mutableStateOf(contact.localAlias.orEmpty()) }
    var rejected by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val alias = value.trim().ifEmpty { null }
    val invalid = rejected || (alias?.toByteArray()?.size ?: 0) > ALIAS_BYTES
    fun close() { if (!saving) showing = false }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.device_reported))
                Text(contact.name, Modifier.sensitiveData())
                Text(stringResource(R.string.device_fingerprint))
                Text(contact.deviceId, Modifier.sensitiveData(), style = tabular())
                Text(stringResource(contact.effectiveAccess.filterLabel()))
                TextButton(onClick = {
                    model.withSelection(book) { model.journal(contact) }
                }, enabled = !saving) { Text(stringResource(R.string.directory_history)) }
                Field(R.string.alias_name, value, !saving, hint = R.string.alias_hint,
                    error = R.string.alias_invalid.takeIf { invalid }) {
                    value = it
                    rejected = false
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton(onClick = {
                model.saveAlias(book, contact, alias, { saving = it }) { rejected = true }
            }, enabled = !saving && !invalid && alias != contact.localAlias) {
                Text(stringResource(if (alias == null && contact.localAlias != null) R.string.alias_clear else R.string.alias_save))
            }
        },
        dismissButton = { TextButton(::close, enabled = !saving) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}

internal fun InboxModel.saveAlias(
    displayed: ContactBook,
    contact: SavedContact,
    alias: String?,
    busy: (Boolean) -> Unit,
    rejected: () -> Unit,
) {
    val session = persistent ?: return
    withSelection(displayed) {
        if (contact !in displayed.devices) return@withSelection
        launchExclusive {
            busy(true)
            try {
                session.setAlias(contact, alias)
                refreshAfterTask(displayed)
            } catch (failure: RequestException) {
                if (failure.failure != RequestFailure.Rejected) throw failure
                resumeDirectory(displayed.selected)
                rejected()
            } finally {
                busy(false)
            }
        }
    }
}
