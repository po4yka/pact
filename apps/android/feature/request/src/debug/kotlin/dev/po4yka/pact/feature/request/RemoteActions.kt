// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.RemoteCommand
import dev.po4yka.pact.core.ffi.RemotePairing
import dev.po4yka.pact.core.ffi.RemoteProgress

@Composable
internal fun RemoteActions(
    model: InboxModel,
    book: ContactBook,
    input: IncomingTransfer?,
    consumed: () -> Unit,
    directory: Boolean,
) {
    val session = model.persistent as? RemotePairing ?: return
    val operation = retain(model, book) { DirectoryOperation(model, book) }
    val exchange =
        retain(operation) {
            RemoteExchange(operation, session) { book.hasIdentity || model.deviceName.accept() }
        }
    val state = exchange.state
    fun close() {
        exchange.state = null
        model.refresh()
    }

    if (directory || input != null) {
        if (input == null) Text(stringResource(R.string.remote_limit))
        val label =
            when {
                input != null -> stringResource(R.string.remote_shared)
                book.remoteStage.isNotEmpty() ->
                    stringResource(R.string.remote_resume_pairing) +
                        " · " +
                        stringResource(remoteTitle(book.remoteStage))
                else -> stringResource(R.string.remote_title)
            }
        TextButton({ exchange.run(RemoteCommand.RESUME) }) { Text(label) }
    }
    if (input != null) TransferButton(R.string.confirm_cancel, consumed)
    if (state != null)
        RemoteDialog(state, ::close) {
            if (state.stage.isEmpty() && !book.hasIdentity) DeviceNameField(model.deviceName)
            RemoteContent(book, exchange, state, input?.uri, consumed)
        }
    operation.Status()
}

@Composable
private fun RemoteDialog(
    state: RemoteProgress,
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = close,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                securePolicy = SecureFlagPolicy.SecureOn,
            ),
    ) {
        ProtectWindow()
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .sensitiveData(),
            ) {
                key(state) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        content()
                    }
                }
                TransferButton(R.string.remote_later, close)
            }
        }
    }
}

@Composable
private fun RemoteContent(
    book: ContactBook,
    exchange: RemoteExchange,
    state: RemoteProgress,
    shared: Uri?,
    consumed: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    val stage = if (editing) "plan" else state.stage
    val asking = stage == "first" && state.verification == "Witness"
    val title = stringResource(remoteTitle(stage))
    Text(
        title,
        Modifier.semantics {
            heading()
            paneTitle = title
            liveRegion = LiveRegionMode.Polite
        },
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(stringResource(if (asking) R.string.remote_help else remoteInstruction(stage)))
    if (stage == "plan") {
        RemotePlan(Chat.find(state.delivery), Chat.find(state.verification)) { files, checks ->
            exchange.run(RemoteCommand.PLAN, checks.channel.toByteArray(), files.channel)
        }
    } else {
        if (!asking) RemoteConfirmation(exchange, state)
        RemoteFiles(book, exchange, state, shared, consumed)
        if (stage in listOf("offer", "first", "reply"))
            TransferButton(R.string.remote_change) { editing = true }
    }
    RemoteDetails(state)
    EndInvitation(stage) { exchange.run(RemoteCommand.CLOSE) }
}

@Composable
private fun RemoteDetails(state: RemoteProgress) {
    if (state.peer.isNotEmpty() && state.stage !in listOf("second", "preview", "confirm")) {
        var expanded by remember { mutableStateOf(false) }
        TransferButton(R.string.remote_peer) { expanded = !expanded }
        if (expanded) Text(state.peer, Modifier.sensitiveData())
    }
    if (state.stage in listOf("saved", "receipt"))
        Text(stringResource(R.string.remote_method) + " · " + remoteMethodLabel(state.method))
    if (state.expires.time > 0) {
        val label = if (state.stage == "saved") R.string.remote_until else R.string.remote_expires
        Text(stringResource(label) + " " + dateTimeFormat().format(state.expires))
    }
}

@Composable
private fun RemoteConfirmation(exchange: RemoteExchange, state: RemoteProgress) {
    when (state.stage) {
        "first",
        "second" -> {
            val first = state.stage == "first"
            val method = if (first) state.verification else state.method
            RemoteCheck(first, state.code, Chat.find(method), state.peer) { bytes ->
                exchange.run(
                    if (first) RemoteCommand.COMPARE else RemoteCommand.SIGN,
                    bytes,
                    method,
                )
            }
        }
        "confirm" -> {
            Text(state.peer, Modifier.sensitiveData())
            Text(stringResource(R.string.remote_method) + " · " + remoteMethodLabel(state.method))
            Text(stringResource(R.string.remote_contact_check))
            RemotePrimary(R.string.remote_sign) { exchange.run(RemoteCommand.SIGN) }
        }
        "preview" -> {
            Text(state.peer, Modifier.sensitiveData())
            RemotePrimary(R.string.remote_endorse, action = exchange::endorse)
        }
    }
}

internal fun remoteInstruction(stage: String): Int =
    when (stage) {
        "" -> R.string.remote_start
        "plan" -> R.string.remote_plan
        "reply" -> R.string.remote_reply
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
internal fun EndInvitation(stage: String, close: () -> Unit) {
    if (stage in listOf("", "expired", "preview", "endorsed")) return
    val saved = stage == "saved"
    var closing by remember { mutableStateOf(false) }
    TransferButton(if (saved) R.string.remote_done else R.string.remote_cancel) { closing = true }
    if (closing)
        TransferConfirm(
            if (saved) R.string.remote_done else R.string.remote_cancel,
            stringResource(if (saved) R.string.remote_finish_body else R.string.remote_cancel_body),
            {
                closing = false
                close()
            },
            { closing = false },
        )
}
