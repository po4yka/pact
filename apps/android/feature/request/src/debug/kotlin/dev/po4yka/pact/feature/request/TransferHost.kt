// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedCard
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
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.RecoveryJournal
import dev.po4yka.pact.core.ffi.SavedContact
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
        tools = { book, place ->
            key(book) {
                val invitation = input?.takeIf { it.invitation }
                when (place) {
                    TransferPlace.Requests -> RequestTools(model, book, input, consumed, platform)
                    TransferPlace.Arrival ->
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            RemoteActions(model, book, invitation, consumed, false)
                            if (book.hasIdentity && book.devices.isEmpty()) {
                                Text(stringResource(R.string.archive_updated))
                            }
                        }
                    TransferPlace.Remote ->
                        RemoteActions(model, book, null, {}, directory = invitation == null)
                    TransferPlace.Management -> ManageDevicesRow(model, book)
                    TransferPlace.RevocationFile -> RevocationFile(model, book)
                    TransferPlace.RevocationCopy ->
                        ToolGroup(R.string.manage_paper, R.string.check_scan_note) {
                            ScanEmergency(model, radio)
                        }
                }
            }
        },
        manage = { book, modifier ->
            ManageDevicesScreen(model, book, radio, haptics, modifier)
        },
        notice = { RecoveryKeyNotice(model) },
        resume = { book, opened -> ResumeExchange(model, book, opened) },
        trust = { book, contact -> EndPause(model, book, contact) },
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
private fun RequestTools(
    model: InboxModel,
    book: ContactBook,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    platform: TransferPlatform,
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        RemoteActions(model, book, input?.takeIf { it.invitation }, consumed, false)
        RecoveryActions(model, book)
        ReceiveFiles(model, book, input?.takeUnless { it.invitation }, consumed, platform.radio)
        NotificationPreference(model, platform.activity)
    }
}

@Composable
private fun ResumeExchange(model: InboxModel, book: ContactBook, opened: (() -> Unit)?) {
    if (model.persistent !is RecoveryJournal) return
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        RecoveryActions(model, book, opened) { label, open ->
            DirectoryRow(label, DesignR.drawable.symbol_sync, onClick = open)
        }
    }
}

/**
 * The history of trust ends its own pause. An unfinished key change has its own task.
 *
 * shortcut: an open task shows only while its card is on the screen, so after a rotation the user
 * may have to scroll back to it. Move the task out of the list if this happens in practice.
 */
@Composable
private fun EndPause(model: InboxModel, book: ContactBook, contact: SavedContact) {
    val devices = model.persistent as? DeviceEnrollment ?: return
    val operation = retain(model, book) { DirectoryOperation(model, book) }
    var output by retain(book) { mutableStateOf<DeviceDocument?>(null) }
    if (contact.access == ContactAccess.Paused) {
        TrustActions(devices, operation, model::refresh, output = { output = it }) { label, open ->
            DirectoryRow(label, R.drawable.request_trust, contact.label, onClick = open)
        }
    } else {
        RotationActions(book, devices, operation, contact, output = { output = it }) { _, open ->
            DirectoryRow(
                R.string.rotation_resume,
                DesignR.drawable.symbol_sync,
                contact.label,
                onClick = open,
            )
        }
    }
    operation.Status()
    output?.let { document -> DeliverDeviceDocument(document, operation) { output = null } }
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
    fun open(packet: TransferPacket, taken: () -> Unit = {}) {
        if (packet.revocation) {
            taken()
            received = packet
        } else {
            var started = false
            model.withSelection(book) { started = model.openArrival(packet.packet, taken) }
            if (!started) failed()
        }
    }
    fun receive(value: IncomingTransfer) {
        scope.launch {
            attemptTransfer(failed) {
                val file = context.packetFile(value)
                if (value === input && value !== latest) return@attemptTransfer
                open(decodeFile(file)) { if (value === input) consumed() }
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
    if (book.selected == null) {
        TransferButton(R.string.inbox_action_paste) {
            model.withSelection(book) { model.paste(readClipboardText(context)) }
        }
    } else {
        ReceiveQr(model, radio) { open(TransferPacket(it, false)) }
    }
    RadioActions(radio, null) { open(decodeFile(it)) }
    received?.let { packet -> ConfirmRevocation(model, book, packet) { received = null } }
}

@Composable
private fun RevocationFile(model: InboxModel, book: ContactBook) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<Int?>(null) }
    val open = documentPicker { uri ->
        model.dismissMessage()
        scope.launch {
            attemptTransfer({ notice = R.string.transfer_error }) {
                model.checkFile(book, decodeFile(context.readDocument(uri, Document.Packet)))
            }
        }
    }
    DirectoryRow(
        R.string.transfer_open,
        DesignR.drawable.symbol_description,
        disclosure = false,
        onClick = open,
    )
    TransferNotice(notice) { notice = null }
}

internal fun InboxModel.checkFile(book: ContactBook, file: TransferPacket) =
    withSelection(book, RequestRoute.Check) {
        previewRevocation(file.packet.takeIf { file.revocation })
    }

private suspend fun Context.packetFile(value: IncomingTransfer): ByteArray {
    if (value.uri != null) return readDocument(value.uri, Document.Packet)
    val text = checkNotNull(value.text)
    val revoke = RevocationText.decode(text)
    return encodeFile(revoke ?: checkNotNull(CapsuleText.decode(text)), revoke != null)
}

@Composable
private fun ConfirmRevocation(
    model: InboxModel,
    book: ContactBook,
    packet: TransferPacket,
    clear: () -> Unit,
) {
    TransferConfirm(
        R.string.confirm_check_revocation,
        stringResource(R.string.transfer_block),
        {
            clear()
            model.withSelection(book) { model.previewRevocation(packet.packet) }
        },
        clear,
    )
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
