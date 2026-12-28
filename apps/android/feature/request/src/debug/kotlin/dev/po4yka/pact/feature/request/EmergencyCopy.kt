// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.EmergencyCopy
import dev.po4yka.pact.core.ffi.EmergencyExport
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.encodeFile
import dev.po4yka.pact.core.ffi.readEmergencyCopy
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PrintEmergency(model: InboxModel, radio: RadioUi, text: String) {
    val session = model.persistent ?: return
    val export = session as? EmergencyExport ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    val title = stringResource(R.string.paper_title)
    val steps = stringResource(R.string.paper_steps)
    val save =
        savePicker(Document.Paper) { uri ->
            scope.launch {
                attemptTransfer({ notice = R.string.paper_failed }) {
                    val event = checkNotNull(RevocationText.decode(text))
                    val bytes = export.emergencyCopy(event)
                    context.writeDocument(uri, Document.Paper) {
                        val copy = readEmergencyCopy(bytes)
                        check(copy.event.contentEquals(event))
                        session.qrParts(QrKind.Emergency, bytes).use { parts ->
                            paperDocument(title, steps, copy.deviceId, parts, radio.matrix)
                        }
                    }
                    notice = R.string.paper_saved
                }
            }
        }
    Column {
        TransferButton(R.string.paper_print) { preparing = true }
        if (preparing)
            TransferConfirm(
                R.string.paper_print,
                stringResource(R.string.paper_warning),
                {
                    preparing = false
                    save()
                },
                { preparing = false },
            )
        TransferNotice(notice) { notice = null }
    }
}

@Composable
internal fun ScanEmergency(
    model: InboxModel,
    radio: RadioUi,
    qrContext: CoroutineContext = Dispatchers.Default,
) {
    val session = model.persistent ?: return
    val scope = rememberCoroutineScope()
    var checked by retain { mutableStateOf<EmergencyCopy?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    val row: @Composable (Int, () -> Unit) -> Unit = { label, open ->
        DirectoryRow(label, R.drawable.request_pair, onClick = open)
    }
    ScanPacket(session, radio, QrKind.Emergency, R.string.paper_scan, qrContext, row) { bytes ->
        scope.launch {
            attemptTransfer({ notice = R.string.paper_invalid }) {
                checked = withContext(qrContext) { readEmergencyCopy(bytes) }
            }
        }
    }
    checked?.let { copy ->
        SendEmergencyCopy(
            copy.deviceId,
            { encodeFile(copy.event, true) },
            { notice = it },
            { checked = null },
        )
    }
    TransferNotice(notice) { notice = null }
}

/** The question stays open behind the file picker, so a cancelled save does not lose the copy. */
@Composable
internal fun SendEmergencyCopy(
    deviceId: String,
    file: () -> ByteArray,
    notify: (Int) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun send(action: suspend (ByteArray) -> Unit) {
        scope.launch {
            attemptTransfer({ notify(R.string.transfer_error) }) {
                action(file())
                close()
            }
        }
    }
    val save =
        savePicker(Document.Packet) { uri ->
            send { bytes ->
                context.writeDocument(uri, Document.Packet) { bytes }
                notify(R.string.transfer_saved)
            }
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.confirm_share_revocation)) },
        text = {
            Text(
                stringResource(R.string.paper_confirm, deviceId),
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
            )
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.transfer_save, save)
            TransferButton(R.string.confirm_share_revocation) {
                send { bytes -> context.shareDocument(Document.Packet, bytes) }
            }
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, close) },
    )
}
