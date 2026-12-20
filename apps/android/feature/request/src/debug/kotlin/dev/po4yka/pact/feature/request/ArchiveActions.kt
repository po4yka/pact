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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.PortableArchive
import dev.po4yka.pact.core.ffi.RecoveredData
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val KEY_LENGTH = 64
private const val KEY_GROUP_SIZE = 8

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
    val operation = remember { DirectoryOperation(model, book) }
    Column {
        if (book.hasIdentity) {
            ExportArchive(archive, operation, haptics)
            HistoricalData(archive, operation, applyHaptics) {
                model.withSelection(book, model::startPairing)
            }
        } else RestoreArchive(archive, operation, model::restored)
    }
    operation.Status()
}

@Composable
private fun ExportArchive(
    archive: ArchiveOperations,
    operation: DirectoryOperation,
    haptics: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var confirm by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PortableArchive?>(null) }
    var key by remember { mutableStateOf<String?>(null) }
    fun discard() {
        pending?.close()
        pending = null
    }
    DisposableEffect(operation) { onDispose { discard() } }
    val save =
        savePicker(Document.Archive, ::discard) { uri ->
            val result = pending
            if (result != null)
                scope.launch {
                    attemptTransfer({ operation.notice = R.string.archive_failed }) {
                        try {
                            context.writeDocument(uri, Document.Archive) { result.file }
                            lifecycle.withResumed { key = result.takeRecoveryKey() }
                        } finally {
                            discard()
                        }
                    }
                }
        }
    TransferButton(R.string.archive_export) { if (pending == null) confirm = true }
    if (confirm)
        TransferConfirm(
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
    key?.let { secret -> RecoveryKeyNotice(secret) { key = null } }
}

@Composable
private fun RecoveryKeyNotice(secret: String, clear: () -> Unit) {
    ClearOnPause(clear)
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
            TransferButton(R.string.archive_recorded, clear)
        },
    )
}

@Composable
private fun RestoreArchive(
    archive: ArchiveOperations,
    operation: DirectoryOperation,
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
    TransferButton(R.string.archive_restore, open)
    input?.let { file ->
        RecoveryKeyDialog({ input = null }) { key ->
            input = null
            operation.run(R.string.archive_failed) {
                archive.restoreArchive(file, key)
                restored()
            }
        }
    }
}

@Composable
internal fun RecoveryKeyDialog(close: () -> Unit, restore: (String) -> Unit) {
    val key = remember { TextFieldState() }
    var tooLong by remember { mutableStateOf(false) }
    val badDigit = key.text.any { it !in '0'..'9' && it !in 'a'..'f' }
    ClearOnPause(close)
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
                            tooLong = length > KEY_LENGTH
                            if (tooLong) revertAllChanges()
                        },
                    isError = tooLong || badDigit,
                    supportingText =
                        if (tooLong || badDigit)
                            ({
                                Text(
                                    stringResource(
                                        if (tooLong) R.string.archive_extra
                                        else R.string.archive_invalid_digit,
                                    ),
                                )
                            })
                        else null,
                    modifier = Modifier.sensitiveData(),
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                )
                Text(stringResource(R.string.archive_digits, key.text.length))
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton(
                onClick = { restore(key.text.toString()) },
                enabled = !tooLong && validRecoveryKey(key.text),
            ) {
                Text(stringResource(R.string.archive_restore))
            }
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, close) },
    )
}

@Composable
private fun ClearOnPause(clear: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) clear()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun HistoricalData(
    archive: ArchiveOperations,
    operation: DirectoryOperation,
    applyHaptics: (Boolean) -> Unit,
    pair: () -> Unit,
) {
    var data by remember { mutableStateOf<RecoveryGuide?>(null) }
    var clear by remember { mutableStateOf(false) }
    TransferButton(R.string.archive_records) {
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
                item { TransferButton(R.string.archive_clear, clear) }
                items(records.contacts.size) { index ->
                    val device = records.contacts[index]
                    Text(
                        stringResource(
                            if (device.revoked) R.string.archive_revoked
                            else R.string.archive_unverified,
                            device.deviceName,
                            device.deviceId,
                        ),
                        Modifier.sensitiveData(),
                    )
                }
                records.history.forEach { record ->
                    item { HistoryEntry(record) }
                    record.terms?.let { terms(it) }
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.transfer_close, close)
        },
    )
}
