// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.PortableArchive
import dev.po4yka.pact.core.ffi.RecoveredData
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val KEY_LENGTH = 64
private const val KEY_GROUP_SIZE = 8

/** A key copied in groups can contain spaces and line breaks. */
internal fun compactKey(text: CharSequence): String = text.filterNot(Char::isWhitespace).toString()

internal fun validRecoveryKey(text: CharSequence): Boolean =
    text.length == KEY_LENGTH && text.all { it in '0'..'9' || it in 'a'..'f' }

@Composable
internal fun ArchiveActions(
    model: InboxModel,
    book: ContactBook,
    haptics: Boolean,
    applyHaptics: (Boolean) -> Unit,
) {
    val archive = model.persistent as? ArchiveOperations ?: return
    val operation = retain { DirectoryOperation(model, book, RequestRoute.Manage) }
    val note = if (book.hasIdentity) null else R.string.archive_restore_hint
    ToolGroup(R.string.manage_archive, note) {
        if (book.hasIdentity) {
            ExportArchive(model, archive, operation, haptics)
            HistoricalData(archive, operation, applyHaptics) {
                model.withSelection(book, RequestRoute.Manage) {
                    model.back()
                    model.startPairing()
                }
            }
        } else RestoreArchive(archive, operation, model.deviceName, model::restored)
    }
    operation.Status()
}

@Composable
private fun ExportArchive(
    model: InboxModel,
    archive: ArchiveOperations,
    operation: DirectoryOperation,
    haptics: Boolean,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var pending by retain { mutableStateOf<PortableArchive?>(null) }
    fun discard() {
        pending?.close()
        pending = null
    }
    RetainedEffect(operation) { onRetire { discard() } }
    val save =
        savePicker(Document.Archive, ::discard) { uri ->
            val result = pending
            pending = null
            if (result != null)
                model.keepRecoveryKey {
                    var key: String? = null
                    result.use {
                        attemptTransfer({ operation.notice = R.string.archive_failed }) {
                            context.writeDocument(uri, Document.Archive) { result.file }
                            key = result.takeRecoveryKey()
                        }
                    }
                    key
                }
        }
    DirectoryRow(
        R.string.archive_export,
        R.drawable.request_archive,
        supporting = stringResource(R.string.archive_export_hint),
    ) {
        if (pending == null) confirm = true
    }
    if (confirm)
        TransferConfirm(
            R.string.archive_export,
            stringResource(R.string.archive_warning),
            {
                confirm = false
                operation.run(R.string.archive_failed) {
                    val archiveFile = archive.exportArchive(haptics)
                    if (!scope.isActive) {
                        archiveFile.close()
                        return@run
                    }
                    pending = archiveFile
                    attemptTransfer({
                        discard()
                        operation.notice = R.string.archive_failed
                    }) {
                        save()
                    }
                }
            },
            { confirm = false },
        )
}

/**
 * Shows the key until the user confirms that they stored it, also after the user used another
 * application. Only a lock of the session removes it, and then the inbox tells the user.
 */
@Composable
internal fun RecoveryKeyNotice(model: InboxModel) {
    val key by model.recoveryKey.collectAsState()
    val secret = key ?: return
    KeepScreenOn()
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.archive_key)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.archive_store))
                Text(
                    secret.chunked(KEY_GROUP_SIZE).joinToString(" "),
                    Modifier.sensitiveData(),
                    fontFamily = FontFamily.Monospace,
                )
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.archive_recorded) { model.recoveryKey.value = null }
        },
    )
}

@Composable
private fun RestoreArchive(
    archive: ArchiveOperations,
    operation: DirectoryOperation,
    name: DeviceNameDraft,
    restored: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf<ByteArray?>(null) }
    val open = documentPicker { uri ->
        scope.launch {
            attemptTransfer({ operation.notice = R.string.archive_failed }) {
                val file = context.readDocument(uri, Document.Archive)
                archive.checkArchive(file)
                input = file
            }
        }
    }
    DirectoryRow(R.string.archive_restore, R.drawable.request_restore, onClick = open)
    input?.let { file ->
        RecoveryKeyDialog(name, { input = null }) { key ->
            input = null
            operation.run(R.string.archive_failed) {
                archive.restoreArchive(file, key)
                restored()
            }
        }
    }
}

@Composable
internal fun RecoveryKeyDialog(
    name: DeviceNameDraft,
    close: () -> Unit,
    restore: (String) -> Unit,
) {
    val key = remember { TextFieldState() }
    val entry = compactKey(key.text)
    var tooLong by remember { mutableStateOf(false) }
    val error =
        when {
            tooLong -> R.string.archive_extra
            entry.any { it !in '0'..'9' && it !in 'a'..'f' } -> R.string.archive_invalid_digit
            else -> null
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.archive_restore)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.archive_fresh))
                OutlinedSecureTextField(
                    state = key,
                    label = { Text(stringResource(R.string.archive_key)) },
                    inputTransformation =
                        InputTransformation {
                            tooLong = compactKey(asCharSequence()).length > KEY_LENGTH
                            if (tooLong) revertAllChanges()
                        },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(stringResource(message)) } },
                    modifier = Modifier.sensitiveData(),
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                )
                Text(stringResource(R.string.archive_digits, entry.length))
                DeviceNameField(name)
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton(
                onClick = { if (name.accept()) restore(entry) },
                enabled = !tooLong && validRecoveryKey(entry),
            ) {
                Text(stringResource(R.string.archive_restore))
            }
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, close) },
    )
}

@Composable
private fun HistoricalData(
    archive: ArchiveOperations,
    operation: DirectoryOperation,
    applyHaptics: (Boolean) -> Unit,
    pair: () -> Unit,
) {
    var data by retain { mutableStateOf<RecoveryGuide?>(null) }
    var clear by remember { mutableStateOf(false) }
    DirectoryRow(
        R.string.archive_records,
        DesignR.drawable.symbol_history,
        supporting = stringResource(R.string.archive_records_hint),
    ) {
        operation.run(R.string.archive_failed) {
            val guide = RecoveryGuide(archive.recoveredData(), archive.replacementPlan())
            if (guide.empty) operation.notice = R.string.archive_empty else data = guide
        }
    }
    data?.let { guide ->
        val pick = replacementPicker(archive, operation)
        RecoveryDialog(
            guide.records,
            { data = null },
            { clear = true },
            {
                replacementSteps(guide, pick) {
                    data = null
                    pair()
                }
            },
        ) { setting ->
            applyHaptics(setting)
            operation.notice = R.string.archive_applied
        }
    }
    if (clear)
        TransferConfirm(
            R.string.archive_clear,
            stringResource(R.string.archive_confirm_clear),
            {
                clear = false
                operation.run(R.string.archive_failed) {
                    archive.clearRecoveredData()
                    data = null
                    operation.notice = R.string.archive_cleared
                }
            },
            { clear = false },
        )
}

@Composable
private fun RecoveryDialog(
    records: RecoveredData,
    close: () -> Unit,
    clear: () -> Unit,
    steps: LazyListScope.() -> Unit,
    applyHaptics: (Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.archive_records)) },
        text = {
            LazyColumn {
                steps()
                item { Text(stringResource(R.string.archive_history)) }
                records.haptics?.let { value ->
                    item {
                        TransferButton(
                            if (value) R.string.archive_haptics_on
                            else R.string.archive_haptics_off,
                        ) {
                            applyHaptics(value)
                        }
                    }
                }
                items(records.contacts.size) { index ->
                    val device = records.contacts[index]
                    Text(
                        stringResource(
                            if (device.revoked) R.string.archive_revoked
                            else R.string.archive_unverified,
                            isolated(device.deviceName),
                            device.deviceId,
                        ),
                        Modifier.sensitiveData(),
                    )
                }
                records.history.forEach { record ->
                    item { HistoryEntry(record) }
                    record.terms?.let { terms(it) }
                }
                item { TransferButton(R.string.archive_clear, clear) }
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.transfer_close, close)
        },
    )
}
