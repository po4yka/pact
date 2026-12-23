// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.RemoteCommand
import dev.po4yka.pact.core.ffi.RemoteProgress
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.launch

@Composable
internal fun RemoteFiles(
    book: ContactBook,
    exchange: RemoteExchange,
    state: RemoteProgress,
    shared: Uri?,
    consumed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf<Int?>(null) }
    val name = InviteName.forStage(state.stage)
    fun read(uri: Uri) {
        val command = exchange.pick
        val onSuccess: () -> Unit = if (uri == shared) consumed else ({})
        scope.launch {
            attemptTransfer({ failure = R.string.remote_file_error }) {
                val bytes = context.readDocument(uri, Document.Invite)
                if (command == RemoteCommand.OPEN && bytes.contentEquals(state.packet))
                    failure = R.string.remote_own_file
                else exchange.run(command, bytes, completed = onSuccess)
            }
        }
    }
    val picker = documentPicker(::read)
    fun open(command: RemoteCommand, contact: SavedContact? = null) {
        exchange.pick = command
        exchange.witness = contact
        if (shared != null) read(shared) else picker()
    }
    fun send(bytes: ByteArray, kind: InviteName? = name) {
        scope.launch {
            attemptTransfer({ failure = R.string.remote_file_error }) {
                context.shareDocument(Document.Invite, bytes, inviteName = kind)
            }
        }
    }
    val save =
        savePicker(Document.Invite, filename = name?.let { "Pact-" + it.label } ?: "Pact") { uri ->
            scope.launch {
                attemptTransfer({ failure = R.string.remote_file_error }) {
                    context.writeDocument(uri, Document.Invite) { state.packet }
                }
            }
        }

    val actions = FileActions(shared != null, ::open, ::send, save)
    FileStep(book, exchange, state, actions)
    if (shared != null) TransferButton(R.string.remote_discard, consumed)
    Recovery(state, { send(state.packet) }, save)
    TransferNotice(failure) { failure = null }
}

@Composable
private fun DeliverFile(state: RemoteProgress, send: () -> Unit, save: () -> Unit) {
    val name = InviteName.forStage(state.stage) ?: return
    Chat.find(state.delivery)?.let { chat ->
        Text(
            stringResource(R.string.remote_files) + " · " + chat.label(),
            style = MaterialTheme.typography.titleMedium,
        )
        chat.file?.let { Text(stringResource(it)) }
    }
    RemotePrimary(name.send, action = send)
    TransferButton(R.string.remote_save, save)
    RemoteGuides(files = true)
}

@Composable
private fun Recovery(state: RemoteProgress, send: () -> Unit, save: () -> Unit) {
    val previousFile =
        state.stage in listOf("first", "second", "confirm") && state.packet.isNotEmpty()
    val previousCode = state.stage in listOf("introduction", "receipt") && state.code.isNotEmpty()
    if (!previousFile && !previousCode) return
    var expanded by remember { mutableStateOf(false) }
    TransferButton(R.string.remote_recovery) { expanded = !expanded }
    if (!expanded) return
    if (previousFile) DeliverFile(state, send, save)
    else {
        val context = LocalContext.current
        Text(stringResource(R.string.remote_checks) + " · " + remoteMethodLabel(state.method))
        TransferButton(
            if (state.stage == "introduction") R.string.remote_code1 else R.string.remote_code2,
        ) {
            shareText(context, state.code)
        }
    }
}

@Composable
private fun WitnessSelection(
    known: List<SavedContact>,
    share: () -> Unit,
    select: (SavedContact) -> Unit,
) {
    if (known.isEmpty()) Text(stringResource(R.string.remote_no_witness))
    else {
        RemotePrimary(R.string.remote_witness, action = share)
        Text(stringResource(R.string.remote_select))
        known.forEach { contact ->
            TextButton({ select(contact) }, Modifier.sensitiveData()) {
                Text(contact.label, Modifier.sensitiveData())
            }
        }
    }
}

private class FileActions(
    val shared: Boolean,
    val open: (RemoteCommand, SavedContact?) -> Unit,
    val send: (ByteArray, InviteName?) -> Unit,
    val save: () -> Unit,
)

@Composable
private fun FileStep(
    book: ContactBook,
    exchange: RemoteExchange,
    state: RemoteProgress,
    actions: FileActions,
) {
    val openFile = { actions.open(RemoteCommand.OPEN, null) }
    when (state.stage) {
        "",
        "expired" -> {
            if (actions.shared) RemotePrimary(R.string.remote_shared, action = openFile)
            else {
                RemotePrimary(R.string.remote_create) { exchange.run(RemoteCommand.CREATE) }
                TransferButton(R.string.remote_open, openFile)
            }
            RemoteGuides(files = true)
            TransferButton(R.string.remote_assist) { actions.open(RemoteCommand.PREVIEW, null) }
        }
        "offer",
        "reply",
        "introduction",
        "receipt",
        "saved",
        "endorsed" -> {
            DeliveryStep(state, exchange, actions, openFile)
        }
        "first" ->
            if (state.verification == "Witness") {
                WitnessSelection(
                    book.devices.filter(state::canWitness),
                    { actions.send(state.reference, InviteName.Witness) },
                ) {
                    actions.open(RemoteCommand.DELEGATE, it)
                }
            }
    }
}

@Composable
private fun DeliveryStep(
    state: RemoteProgress,
    exchange: RemoteExchange,
    actions: FileActions,
    openFile: () -> Unit,
) {
    val incoming =
        when (state.stage) {
            "offer" -> R.string.remote_open_answer
            "introduction" -> R.string.remote_open_intro
            "receipt" -> R.string.remote_open_receipt
            else -> null
        }
    if (actions.shared && incoming != null) RemotePrimary(R.string.remote_shared, action = openFile)
    DeliverFile(
        state,
        { actions.send(state.packet, InviteName.forStage(state.stage)) },
        actions.save,
    )
    if (state.stage == "reply")
        TransferButton(R.string.remote_ready) { exchange.run(RemoteCommand.REPLY_SENT) }
    if (!actions.shared && incoming != null) TransferButton(incoming, openFile)
}
