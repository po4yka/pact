// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.ffi.TransferPacket
import dev.po4yka.pact.core.ffi.decodeFile
import dev.po4yka.pact.core.ffi.encodeFile
import kotlinx.coroutines.launch

/** Opens a received packet. A revocation needs a confirmation first. */
private class PacketReceiver(private val model: InboxModel, private val book: ContactBook) {
    private var revocation by mutableStateOf<TransferPacket?>(null)
    private var notice by mutableStateOf<Int?>(null)

    fun fail() {
        notice = R.string.transfer_error
    }

    fun open(packet: TransferPacket, taken: () -> Unit = {}) {
        if (packet.revocation) {
            taken()
            revocation = packet
        } else {
            var started = false
            model.withSelection(book) { started = model.openArrival(packet.packet, taken) }
            if (!started) fail()
        }
    }

    @Composable
    fun Dialogs() {
        TransferNotice(notice) { notice = null }
        revocation?.let { packet -> ConfirmRevocation(model, book, packet) { revocation = null } }
    }
}

/** The item that another app sent to Pact. It stays above the contact until the user opens it. */
@Composable
internal fun SharedPacket(
    model: InboxModel,
    book: ContactBook,
    input: IncomingTransfer?,
    consumed: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(input)
    val receiver = remember { PacketReceiver(model, book) }
    if (input != null) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            DirectoryRow(
                R.string.transfer_shared,
                DesignR.drawable.symbol_description,
                supporting = stringResource(R.string.transfer_waiting),
            ) {
                scope.launch {
                    attemptTransfer(receiver::fail) {
                        val file = context.packetFile(input)
                        if (input === latest) receiver.open(decodeFile(file), consumed)
                    }
                }
            }
            TransferButton(R.string.confirm_cancel, consumed)
        }
    }
    receiver.Dialogs()
}

/**
 * A file and a radio transfer find their contact. A QR code needs the selected contact. The list
 * keeps this item while it is out of view, because an open exchange must not stop then.
 */
@Composable
internal fun ReceiveTools(model: InboxModel, book: ContactBook, radio: RadioUi) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val receiver = remember { PacketReceiver(model, book) }
    val item = LocalPinnableContainer.current
    DisposableEffect(item) {
        val pin = item?.pin()
        onDispose { pin?.release() }
    }
    val pick = documentPicker { uri ->
        scope.launch {
            attemptTransfer(receiver::fail) {
                receiver.open(decodeFile(context.readDocument(uri, Document.Packet)))
            }
        }
    }
    ReceiveTiles { tile ->
        tile(R.string.transfer_open, DesignR.drawable.symbol_description, pick)
        if (book.selected != null) {
            ReceiveQr(
                model,
                radio,
                { label, open -> tile(label, R.drawable.symbol_qr_code_scanner, open) },
            ) {
                receiver.open(TransferPacket(it, false))
            }
        }
        RadioActions(
            radio,
            null,
            row = { label, start ->
                val showsCode = label == R.string.radio_receive
                tile(
                    label,
                    if (showsCode) R.drawable.symbol_bluetooth else R.drawable.symbol_android,
                    start,
                )
            },
        ) {
            receiver.open(decodeFile(it))
        }
    }
    receiver.Dialogs()
}

/** Two tiles on a line. Large text gets rows, so that a word does not break in a narrow tile. */
@Composable
private fun ReceiveTiles(
    content: @Composable (tile: @Composable (Int, Int, () -> Unit) -> Unit) -> Unit,
) {
    val width = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    if (LocalDensity.current.fontScale > LARGE_TEXT) {
        OutlinedCard(width) {
            content { label, icon, open -> DirectoryRow(label, icon, onClick = open) }
        }
        return
    }
    TileGrid(width) { content { label, icon, open -> Tile(label, icon, open) } }
}

/**
 * Two columns with tiles of one height on each line. The last tile fills its line when it is alone.
 * A flow row measures the height of a tile at its smallest width, thus it leaves empty space.
 */
@Composable
private fun TileGrid(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { tiles, constraints ->
        val gap = 8.dp.roundToPx()
        val full = constraints.maxWidth
        val lines =
            tiles.chunked(2).map { line ->
                val width = if (line.size == 1) full else (full - gap) / 2
                val height = line.maxOf { it.maxIntrinsicHeight(width) }
                line.map { it.measure(Constraints.fixed(width, height)) }
            }
        layout(full, lines.sumOf { it.first().height + gap } - gap) {
            var y = 0
            lines.forEach { line ->
                line.first().placeRelative(0, y)
                line.getOrNull(1)?.let { it.placeRelative(full - it.width, y) }
                y += line.first().height + gap
            }
        }
    }
}

@Composable
private fun Tile(label: Int, icon: Int, open: () -> Unit) {
    OutlinedCard(open, Modifier.semantics { role = Role.Button }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(icon), contentDescription = null)
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
        }
    }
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
