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
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact

private const val ALIAS_BYTES = 64

internal val SavedContact.effectiveAccess: ContactAccess
    get() =
        when {
            access == ContactAccess.Paused || rotationPending -> ContactAccess.Paused
            remote != null -> ContactAccess.Checks
            else -> access
        }

internal class DirectoryFilter {
    var query by mutableStateOf("")
    var access by mutableStateOf<ContactAccess?>(null)
    var open by mutableStateOf(false)

    fun matching(devices: List<SavedContact>): List<SavedContact> {
        val search = query.filterNot(Char::isWhitespace)
        fun String.matchesQuery() = filterNot(Char::isWhitespace).contains(search, true)
        return devices.filter {
            (access == null || it.effectiveAccess == access) &&
                (it.deviceId.matchesQuery() ||
                    it.name.matchesQuery() ||
                    it.localAlias?.matchesQuery() == true)
        }
    }

    fun reset() {
        access = null
        query = ""
        open = false
    }
}

private fun ContactAccess.filterLabel(): Int =
    when (this) {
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
                AccessFilterButton(filter, access)
            }
            if (empty) Text(stringResource(R.string.directory_empty))
            TextButton(filter::reset) { Text(stringResource(R.string.directory_reset)) }
        } else {
            TextButton({ filter.open = true }) { Text(stringResource(R.string.directory_search)) }
        }
    }
}

@Composable
private fun AccessFilterButton(filter: DirectoryFilter, access: ContactAccess) {
    val selected = filter.access == access
    val label = stringResource(access.filterLabel())
    TextButton({ filter.access = if (selected) null else access }) {
        Text(if (selected) stringResource(R.string.directory_applied, label) else label)
    }
}

@Composable
internal fun ContactDetails(model: InboxModel, book: ContactBook, contact: SavedContact) {
    var showing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.directory_details)
    TextButton(
        { showing = true },
        Modifier.sensitiveData().semantics { contentDescription = "$title · ${contact.label}" },
    ) {
        Text(title)
    }
    if (!showing) return
    val editor = remember(contact) { AliasEditor(contact.localAlias) }
    val alias = editor.alias
    fun close() {
        if (!editor.saving) showing = false
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(title) },
        text = {
            ContactProfile(
                contact,
                editor,
                history = { model.withSelection(book) { model.journal(contact) } },
            ) {
                if (!editor.saving)
                    ConfirmAction(
                        R.string.book_revoke,
                        stringResource(
                            R.string.book_revoke_body,
                            isolated(contact.name),
                            contact.deviceId,
                        ),
                        target = contact.label,
                    ) {
                        model.withSelection(book) { model.revoke(contact) }
                    }
                val saved = book.saved.firstOrNull { it.deviceId == contact.deviceId }
                if (!editor.saving && saved != null) RemoveDevice(model, book, saved)
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton(
                onClick = {
                    model.saveAlias(book, contact, alias, { editor.saving = it }) {
                        editor.rejected = true
                    }
                },
                enabled = !editor.saving && !editor.invalid && alias != contact.localAlias,
            ) {
                val label =
                    if (alias == null && contact.localAlias != null) R.string.alias_clear
                    else R.string.alias_save
                Text(stringResource(label))
            }
        },
        dismissButton = {
            TextButton(::close, enabled = !editor.saving) {
                Text(stringResource(R.string.confirm_cancel))
            }
        },
    )
}

internal class AliasEditor(initial: String?) {
    var value by mutableStateOf(initial.orEmpty())
        private set

    var rejected by mutableStateOf(false)
    var saving by mutableStateOf(false)
    val alias: String?
        get() = value.trim().ifEmpty { null }

    val invalid: Boolean
        get() = rejected || (alias?.toByteArray()?.size ?: 0) > ALIAS_BYTES

    fun edit(text: String) {
        value = text
        rejected = false
    }
}

@Composable
private fun ContactProfile(
    contact: SavedContact,
    editor: AliasEditor,
    history: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.device_reported))
        Text(contact.name, Modifier.sensitiveData())
        Text(stringResource(R.string.device_fingerprint))
        Text(contact.deviceId, Modifier.sensitiveData(), style = tabular())
        Text(stringResource(contact.effectiveAccess.filterLabel()), Modifier.sensitiveData())
        TextButton(onClick = history, enabled = !editor.saving) {
            Text(stringResource(R.string.directory_history))
        }
        Field(
            R.string.alias_name,
            editor.value,
            !editor.saving,
            hint = R.string.alias_hint,
            error = R.string.alias_invalid.takeIf { editor.invalid },
            change = editor::edit,
        )
        content()
    }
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
                if (book.value !== displayed) return@launchExclusive
                resumeDirectory(displayed.selected)
                rejected()
            } finally {
                busy(false)
            }
        }
    }
}
