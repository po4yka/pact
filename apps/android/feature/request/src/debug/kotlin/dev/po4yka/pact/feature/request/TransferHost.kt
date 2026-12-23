// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.retain.retain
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

class TransferPlatform(
    matrix: (String) -> QrMatrix,
    scanner: PairingScanner,
    internal val activity: Class<out Activity>,
) {
    internal val radio = RadioUi(matrix, scanner)
}

class TransferHaptics(internal val enabled: Boolean, internal val apply: (Boolean) -> Unit)

fun transferSlots(
    model: InboxModel,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    platform: TransferPlatform,
    haptics: TransferHaptics,
): TransferSlots {
    val radio = platform.radio
    return TransferSlots(
        receive = { book, directory ->
            key(book) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    RemoteActions(model, book, input?.takeIf { it.invitation }, consumed, directory)
                    RecoveryKeyNotice(model)
                    if (directory) {
                        if (book.hasIdentity && book.devices.isEmpty()) {
                            Text(stringResource(R.string.archive_updated))
                        }
                        ManagementTools(model, book, radio, haptics)
                    } else {
                        RecoveryActions(model, book)
                        ReceiveFiles(
                            model,
                            book,
                            input?.takeUnless { it.invitation },
                            consumed,
                            radio,
                        )
                        NotificationPreference(model, platform.activity)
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
    haptics: TransferHaptics,
) {
    var managing by retain { mutableStateOf(false) }
    TransferButton(
        if (managing) R.string.device_hide else R.string.device_manage,
    ) {
        managing = !managing
    }
    if (managing) {
        DeviceActions(model, book)
        CircleActions(model, book)
        ArchiveActions(model, book, haptics.enabled, haptics.apply)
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
            text = {
                Text(stringResource(message), Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                ProtectWindow()
                TransferButton(R.string.transfer_close, dismiss)
            },
        )
}

@Composable
internal fun TransferConfirm(action: Int, body: String, accept: () -> Unit, cancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(action)) },
        text = {
            Text(body, Modifier.verticalScroll(rememberScrollState()).sensitiveData())
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(action, accept)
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
                val file = context.packetFile(value)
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
    received?.let { packet -> ConfirmPacket(model, book, packet) { received = null } }
}

private suspend fun Context.packetFile(value: IncomingTransfer): ByteArray {
    if (value.uri != null) return readDocument(value.uri, Document.Packet)
    val text = checkNotNull(value.text)
    val revoke = RevocationText.decode(text)
    return encodeFile(revoke ?: checkNotNull(CapsuleText.decode(text)), revoke != null)
}

@Composable
private fun ConfirmPacket(
    model: InboxModel,
    book: ContactBook,
    packet: TransferPacket,
    clear: () -> Unit,
) {
    val selected = book.selected
    when {
        packet.revocation ->
            TransferConfirm(
                R.string.confirm_check_revocation,
                stringResource(R.string.transfer_block),
                {
                    clear()
                    model.withSelection(book) {
                        model.previewRevocation(packet.packet)
                    }
                },
                clear,
            )
        selected == null -> TransferNotice(R.string.transfer_select, clear)
        else ->
            TransferConfirm(
                R.string.confirm_check_packet,
                stringResource(R.string.transfer_check, selected.label),
                {
                    clear()
                    model.withSelection(book) { model.receivePacket(packet.packet) }
                },
                clear,
            )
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
                    context.writeDocument(uri, Document.Packet, source = deliver)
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
