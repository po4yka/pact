// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.RemoteCommand
import dev.po4yka.pact.core.ffi.RemotePairing
import dev.po4yka.pact.core.ffi.RemoteProgress
import dev.po4yka.pact.core.ffi.SavedContact
import java.text.DateFormat
import kotlinx.coroutines.launch

private class Exchange(
    private val operation: DirectoryOperation,
    private val session: RemotePairing,
) {
    var state by mutableStateOf<RemoteProgress?>(null)
    private var reviewed = byteArrayOf()
    var pick = RemoteCommand.OPEN
    var witness: SavedContact? = null

    fun run(
        action: RemoteCommand,
        bytes: ByteArray = byteArrayOf(),
        channel: String = "",
        completed: () -> Unit = {},
    ) {
        val selected = witness
        operation.run(R.string.remote_failed) {
            val next = session.remote(action, bytes, channel, selected)
            reviewed = if (action == RemoteCommand.PREVIEW) bytes else byteArrayOf()
            state = next
            completed()
        }
    }

    fun endorse() = run(RemoteCommand.ENDORSE, reviewed)
}

@Composable
internal fun RemoteActions(
    model: InboxModel,
    book: ContactBook,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    directory: Boolean,
) {
    val session = model.persistent as? RemotePairing ?: return
    val operation = remember(model, book) { DirectoryOperation(model, book) }
    val exchange = remember(operation) { Exchange(operation, session) }
    val state = exchange.state
    fun close() {
        exchange.state = null
        model.refresh()
    }
    if (directory || input != null) {
        TransferButton(if (input == null) R.string.remote_title else R.string.remote_shared) {
            exchange.run(RemoteCommand.RESUME)
        }
    }
    if (input != null) TransferButton(R.string.confirm_cancel, consumed)
    if (state != null)
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text(stringResource(R.string.remote_title)) },
            text = {
                key(state) {
                    Column(Modifier.verticalScroll(rememberScrollState()).sensitiveData()) {
                        RemoteSummary(state)
                        RemoteGuides()
                        RemoteFiles(book, exchange, state, input?.uri, consumed)
                        RemoteConfirmation(exchange, state)
                        EndInvitation(state.stage, exchange)
                    }
                }
            },
            confirmButton = {
                ProtectWindow()
                TransferButton(R.string.remote_later, ::close)
            },
        )
    operation.Status()
}

@Composable
private fun RemoteSummary(state: RemoteProgress) {
    Text(stringResource(remoteInstruction(state.stage)))
    if (state.peer.isNotEmpty()) Text(state.peer)
    if (state.method.isNotEmpty()) Text(state.method)
    if (state.expires.time > 0)
        Text(
            stringResource(R.string.remote_expires) +
                " " +
                DateFormat.getDateTimeInstance().format(state.expires),
        )
}

@Composable
private fun RemoteConfirmation(exchange: Exchange, state: RemoteProgress) {
    if (state.code.isNotEmpty()) Comparison(exchange, state)
    if (state.stage == "confirm")
        TransferButton(R.string.remote_sign) {
            exchange.run(RemoteCommand.SIGN)
        }
    if (state.stage == "preview") TransferButton(R.string.remote_endorse, exchange::endorse)
}

internal fun remoteInstruction(stage: String): Int =
    when (stage) {
        "" -> R.string.remote_start
        "offer" -> R.string.remote_offer
        "first" -> R.string.remote_first
        "introduction" -> R.string.remote_introduction
        "second" -> R.string.remote_second
        "confirm" -> R.string.remote_confirm
        "receipt" -> R.string.remote_receipt
        "saved" -> R.string.remote_saved
        "expired" -> R.string.remote_expired
        "preview" -> R.string.remote_preview
        "endorsed" -> R.string.remote_endorsed
        else -> R.string.remote_failed
    }

@Composable
internal fun RemoteGuides(initiallyExpanded: Boolean = false) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Text(stringResource(R.string.remote_safety))
    val description =
        stringResource(if (expanded) R.string.remote_expanded else R.string.remote_collapsed)
    TextButton({ expanded = !expanded }, Modifier.semantics { stateDescription = description }) {
        Text(stringResource(if (expanded) R.string.remote_hide else R.string.remote_guides))
    }
    if (expanded) {
        var guide by remember { mutableStateOf("Signal") }
        Text(stringResource(R.string.remote_reference))
        ChannelSelection(guide) { guide = it }
        val instructions =
            when (guide) {
                "Signal" -> R.string.remote_signal
                "Telegram" -> R.string.remote_telegram
                else -> R.string.remote_imessage
            }
        Text(stringResource(instructions), Modifier.padding(vertical = 12.dp))
    }
}

@Composable
private fun RemoteFiles(
    book: ContactBook,
    exchange: Exchange,
    state: RemoteProgress,
    shared: Uri?,
    consumed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    fun read(uri: Uri) {
        val command = exchange.pick
        val onSuccess: () -> Unit = if (uri == shared) consumed else ({})
        scope.launch {
            attemptTransfer({ failed = true }) {
                val bytes = context.readDocument(uri, Document.Invite)
                exchange.run(command, bytes, completed = onSuccess)
            }
        }
    }
    val picker = documentPicker(::read)
    fun open(command: RemoteCommand, contact: SavedContact? = null) {
        exchange.pick = command
        exchange.witness = contact
        if (shared != null) read(shared) else picker()
    }
    fun send(bytes: ByteArray) {
        scope.launch {
            attemptTransfer({ failed = true }) { context.shareDocument(Document.Invite, bytes) }
        }
    }
    val save =
        savePicker(Document.Invite) { uri ->
            scope.launch {
                attemptTransfer({ failed = true }) {
                    context.writeDocument(uri, Document.Invite) { state.packet }
                }
            }
        }
    if (state.stage in listOf("", "expired")) {
        TransferButton(R.string.remote_create) { exchange.run(RemoteCommand.CREATE) }
        TransferButton(R.string.remote_assist) { open(RemoteCommand.PREVIEW) }
    }
    if (state.packet.isNotEmpty()) {
        TransferButton(R.string.remote_share) { send(state.packet) }
        TransferButton(R.string.remote_save, save)
    }
    if (state.stage in listOf("", "expired", "offer", "introduction", "receipt")) {
        TransferButton(if (shared != null) R.string.remote_shared else R.string.remote_open) {
            open(RemoteCommand.OPEN)
        }
    }
    if (state.stage == "first") {
        WitnessSelection(book, { send(state.reference) }) { open(RemoteCommand.DELEGATE, it) }
    }
    TransferNotice(if (failed) R.string.remote_failed else null) { failed = false }
}

@Composable
private fun WitnessSelection(book: ContactBook, share: () -> Unit, select: (SavedContact) -> Unit) {
    Text(stringResource(R.string.remote_help))
    TransferButton(R.string.remote_witness, share)
    val known = book.devices.filter { it.remote == null }
    if (known.isNotEmpty()) Text(stringResource(R.string.remote_select))
    known.forEach { contact ->
        TextButton({ select(contact) }) { Text(contact.label) }
    }
}

@Composable
private fun ChannelSelection(channel: String, select: (String) -> Unit) {
    Column(Modifier.selectableGroup()) {
        listOf("Signal", "Telegram", "iMessage").forEach { name ->
            val active = name == channel
            Row(
                Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) {
                    select(name)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(active, onClick = null, modifier = Modifier.padding(14.dp))
                Text(name)
            }
        }
    }
}

@Composable
private fun Comparison(exchange: Exchange, state: RemoteProgress) {
    val context = LocalContext.current
    var channel by remember { mutableStateOf(state.method) }
    val first = state.stage == "first"
    val command = if (first) RemoteCommand.COMPARE else RemoteCommand.SIGN
    val action = if (first) R.string.remote_check else R.string.remote_sign
    Column {
        TransferButton(R.string.remote_code) { shareText(context, state.code) }
        if (!first && state.stage != "second") return@Column
        Text(stringResource(R.string.remote_channel))
        if (first) {
            ChannelSelection(channel) { channel = it }
        }
        ComparisonCode(channel, action) { code ->
            exchange.run(command, code.toByteArray(), channel)
        }
    }
}

private const val MAX_CODE_LENGTH = 256

@Composable
internal fun ComparisonCode(channel: String, action: Int, compare: (String) -> Unit) {
    var code by remember(channel) { mutableStateOf("") }
    var tooLong by remember(channel) { mutableStateOf(false) }
    Column {
        OutlinedTextField(
            value = code,
            onValueChange = {
                tooLong = it.length > MAX_CODE_LENGTH
                if (!tooLong) code = it
            },
            isError = tooLong,
            supportingText =
                if (tooLong) ({ Text(stringResource(R.string.remote_length)) }) else null,
            label = { Text(stringResource(R.string.remote_paste)) },
            modifier = Modifier.sensitiveData(),
        )
        TextButton(
            onClick = { compare(code) },
            enabled = !tooLong && channel.isNotEmpty() && code.isNotEmpty(),
        ) {
            Text(stringResource(action))
        }
    }
}

@Composable
private fun EndInvitation(stage: String, exchange: Exchange) {
    var cancel by remember { mutableStateOf(false) }
    if (stage == "saved") TransferButton(R.string.remote_done) { exchange.run(RemoteCommand.CLOSE) }
    else if (stage !in listOf("", "expired", "preview", "endorsed")) {
        TransferButton(R.string.remote_cancel) { cancel = true }
        if (cancel)
            TransferConfirm(
                stringResource(R.string.remote_cancel_body),
                {
                    cancel = false
                    exchange.run(RemoteCommand.CLOSE)
                },
                { cancel = false },
            )
    }
}
