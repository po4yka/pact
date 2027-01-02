// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.ContactBiometricKey
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact

private const val ALIAS_BYTES = 64

/** The access label. A remote contact after its wait has more than contact checks. */
internal val SavedContact.effectiveAccess: ContactAccess
    get() =
        when {
            access == ContactAccess.Paused || rotationPending -> ContactAccess.Paused
            remote != null && RequestKind.ClaimConfirmation !in requestKinds -> ContactAccess.Checks
            else -> access
        }

internal class DirectoryFilter {
    var focused by mutableStateOf<SavedContact?>(null)

    fun detail(book: ContactBook): SavedContact? {
        val visible = matching(book.devices)
        return focused?.takeIf { it in visible }
            ?: visible.firstOrNull { book.added?.marks(it) == true }
            ?: book.selected?.takeIf { it in visible }
            ?: visible.firstOrNull()
    }

    var query by mutableStateOf("")
    var access by mutableStateOf<ContactAccess?>(null)

    val active: Boolean
        get() = access != null || query.isNotBlank()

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
    }
}

internal fun ContactAccess.filterLabel(): Int =
    when (this) {
        ContactAccess.Ordinary -> R.string.directory_ordinary
        ContactAccess.Checks -> R.string.directory_checks
        ContactAccess.Paused -> R.string.directory_paused
    }

@Composable
internal fun ContactDetails(model: InboxModel, book: ContactBook, contact: SavedContact) {
    var showing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.directory_details)
    DirectoryRow(R.string.directory_details, R.drawable.request_info, contact.label) {
        showing = true
    }
    if (!showing) return
    val editor = remember(contact) { AliasEditor(contact.localAlias) }
    val alias = editor.alias
    fun close() {
        if (!editor.saving) showing = false
    }
    PaneAlertDialog(
        onDismissRequest = ::close,
        title = { Text(title) },
        text = {
            ContactProfile(
                contact,
                editor,
                history = { model.withSelection(book) { model.journal(contact) } },
            ) {
                if (contact.biometricKey != ContactBiometricKey.None) {
                    BiometricKeyOfContact(contact, editor.saving) {
                        model.stopExpectingBiometricKey(book, contact)
                    }
                }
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

/**
 * The biometric key that the phone of the contact reports, and the local action that stops the
 * expectation of it (ADR-054). The action sends nothing.
 */
@Composable
private fun BiometricKeyOfContact(contact: SavedContact, busy: Boolean, stop: () -> Unit) {
    Text(stringResource(R.string.contact_reports_biometric_key))
    if (contact.biometricKey == ContactBiometricKey.NotExpected) {
        Text(stringResource(R.string.biometric_key_not_expected))
    } else if (!busy) {
        ConfirmAction(
            R.string.do_not_expect_biometric_key,
            stringResource(R.string.do_not_expect_biometric_key_effect),
            target = contact.label,
            action = stop,
        )
    }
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
        DialogTerm(stringResource(R.string.device_reported), contact.name)
        FingerprintBlock(stringResource(R.string.device_fingerprint), contact.deviceId)
        Text(stringResource(contact.effectiveAccess.filterLabel()), Modifier.sensitiveData())
        OpensAtNote(contact)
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

internal fun InboxModel.stopExpectingBiometricKey(displayed: ContactBook, contact: SavedContact) {
    val session = persistent ?: return
    withSelection(displayed) {
        if (contact !in displayed.devices) return@withSelection
        launchExclusive {
            try {
                session.stopExpectingBiometricKey(contact)
                refreshAfterTask(displayed)
            } catch (failure: RequestException) {
                if (failure.failure != RequestFailure.Rejected) throw failure
                if (book.value === displayed) resumeDirectory(displayed.selected)
            }
        }
    }
}
