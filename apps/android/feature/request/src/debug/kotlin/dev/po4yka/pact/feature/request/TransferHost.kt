// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.TransferPacket
import dev.po4yka.pact.core.ffi.decodeFile
import dev.po4yka.pact.core.ffi.encodeFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun transferSlots(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    matrix: (String) -> QrMatrix,
    scanner: PairingScanner,
    haptics: Boolean,
    applyHaptics: (Boolean) -> Unit,
    activity: Class<out Activity>,
): TransferSlots {
    val radio = RadioUi(matrix, scanner)
    return TransferSlots(
        receive = { book, directory ->
            key(book) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    RemoteActions(model, book, input?.takeIf { it.invitation }, consumed, directory)
                    if (directory) {
                        ManagementTools(model, book, radio, haptics, applyHaptics)
                    } else {
                        RecoveryActions(model, book)
                        ReceiveFiles(
                            model,
                            book,
                            input?.takeUnless { it.invitation },
                            consumed,
                            radio,
                        )
                        NotificationPreference(model, activity)
                    }
                }
            }
        },
        send = { screen ->
            key(screen) {
                SendFiles(model, radio, screen) {
                    val packet = withContext(Dispatchers.Main) { model.awaitPacket(screen) }
                    encodeFile(checkNotNull(packet), false)
                }
            }
        },
        revoke = { text ->
            PrintEmergency(model, radio, text)
            SendFiles(model, radio) {
                encodeFile(checkNotNull(RevocationText.decode(text)), true)
            }
        },
    )
}

@Composable
private fun ManagementTools(
    model: InboxModel,
    book: ContactBook,
    radio: RadioUi,
    haptics: Boolean,
    applyHaptics: (Boolean) -> Unit,
) {
    var managing by remember { mutableStateOf(false) }
    TransferButton(
        if (managing) R.string.device_hide else R.string.device_manage,
    ) {
        managing = !managing
    }
    if (managing) {
        DeviceActions(model, book)
        CircleActions(model, book)
        ArchiveActions(model, book, haptics, applyHaptics)
        ScanEmergency(model, radio)
    }
}

@Composable
internal fun TransferButton(label: Int, click: () -> Unit) {
    TextButton(click) { Text(stringResource(label)) }
}

@Composable
internal fun TransferNotice(message: Int?, dismiss: () -> Unit) {
    if (message != null)
        AlertDialog(
            onDismissRequest = dismiss,
            text = { Text(stringResource(message)) },
            confirmButton = {
                ProtectWindow()
                TransferButton(R.string.transfer_close, dismiss)
            },
        )
}

@Composable
internal fun TransferConfirm(body: String, accept: () -> Unit, cancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        text = { Text(body, Modifier.sensitiveData()) },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.send_explain_continue, accept)
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, cancel) },
    )
}

@Composable
internal fun documentPicker(read: (Uri) -> Unit): () -> Unit {
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let(read) }
    return { open.launch(arrayOf("*/*")) }
}

@Composable
internal fun savePicker(
    type: Document,
    cancel: () -> Unit = {},
    filename: String = "Pact",
    write: (Uri) -> Unit,
): () -> Unit {
    val save =
        rememberLauncherForActivityResult(CreateDocument(type.mime)) { uri ->
            if (uri != null) write(uri) else cancel()
        }
    return { save.launch("$filename.${type.extension}") }
}

@Composable
private fun ReceiveFiles(
    model: InboxModel,
    book: ContactBook,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    radio: RadioUi,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(input)
    var received by remember { mutableStateOf<TransferPacket?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    val failed = { notice = R.string.transfer_error }
    fun receive(value: IncomingTransfer) {
        scope.launch {
            attemptTransfer(failed) {
                val file =
                    if (value.uri != null) context.readDocument(value.uri, Document.Packet)
                    else {
                        val text = checkNotNull(value.text)
                        val revoke = RevocationText.decode(text)
                        encodeFile(revoke ?: checkNotNull(CapsuleText.decode(text)), revoke != null)
                    }
                if (value === input && value !== latest) return@attemptTransfer
                val packet = decodeFile(file)
                if (value === input && (packet.revocation || book.selected != null)) consumed()
                received = packet
            }
        }
    }
    if (input != null) {
        Text(stringResource(R.string.transfer_waiting))
        TransferButton(R.string.transfer_shared) { receive(input) }
        TransferButton(R.string.confirm_cancel, consumed)
    }
    TransferButton(R.string.transfer_open, documentPicker() { receive(IncomingTransfer(it, null)) })
    TransferNotice(notice) { notice = null }
    if (book.selected != null) ReceiveQr(model, radio) { received = TransferPacket(it, false) }
    RadioActions(radio, null) { received = decodeFile(it) }
    received?.let { packet ->
        val selected = book.selected
        when {
            packet.revocation ->
                TransferConfirm(
                    stringResource(R.string.transfer_block),
                    {
                        received = null
                        model.withSelection(book) {
                            model.previewRevocation(packet.packet)
                        }
                    },
                    { received = null },
                )
            selected == null -> TransferNotice(R.string.transfer_select) { received = null }
            else ->
                TransferConfirm(
                    stringResource(R.string.transfer_check, selected.label),
                    {
                        received = null
                        model.withSelection(book) { model.receivePacket(packet.packet) }
                    },
                    { received = null },
                )
        }
    }
}

@Composable
private fun SendFiles(
    model: InboxModel,
    radio: RadioUi,
    screen: RequestRoute.Send? = null,
    deliver: suspend () -> ByteArray,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<Int?>(null) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val failed = { notice = R.string.transfer_error }
    fun explain(action: () -> Unit) {
        if (model.carrierExplanationPending) pending = action else action()
    }
    val save =
        savePicker(Document.Packet) { uri ->
            scope.launch {
                attemptTransfer(failed) {
                    context.writeDocument(uri, Document.Packet, deliver)
                    notice = R.string.transfer_saved
                }
            }
        }
    Column {
        TransferButton(R.string.transfer_save) { explain(save) }
        TransferButton(R.string.transfer_share) {
            explain {
                scope.launch {
                    attemptTransfer(failed) {
                        val file = deliver()
                        context.shareDocument(Document.Packet, file) {
                            check(file.contentEquals(deliver()))
                        }
                    }
                }
            }
        }
        if (screen != null) ShowPacket(model, screen, radio, ::explain)
        RadioActions(radio, deliver, ::explain) {}
    }
    pending?.let { action ->
        CarrierExplanation(
            onContinue = {
                pending = null
                model.markCarrierExplained()
                action()
            },
            onCancel = { pending = null },
        )
    }
    TransferNotice(notice) { notice = null }
}
