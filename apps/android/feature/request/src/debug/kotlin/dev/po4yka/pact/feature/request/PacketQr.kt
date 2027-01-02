// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.WindowDialog
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.QrProgress
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestSession
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val FRAME_MILLIS = 220L
private const val RECHECK_FRAMES = 10

internal val SendKind.qrKind: QrKind
    get() = if (this == SendKind.Request) QrKind.Capsule else QrKind.Reply

internal val InboxState.receiveKind: QrKind?
    get() =
        when {
            !hasContact || incoming != null -> null
            outgoing -> QrKind.Reply
            else -> QrKind.Capsule
        }

@Composable
internal fun ReceiveQr(
    model: InboxModel,
    radio: RadioUi,
    row: @Composable (Int, () -> Unit) -> Unit,
    complete: (ByteArray) -> Unit,
) {
    val state by model.state.collectAsState()
    val kind = state.receiveKind ?: return
    val session = model.persistent ?: return
    val action = if (kind == QrKind.Reply) R.string.qr_scan_reply else R.string.qr_scan_request
    ScanPacket(session, radio, kind, action, row = row, complete = complete)
}

@Composable
internal fun ScanPacket(
    session: RequestSession,
    radio: RadioUi,
    kind: QrKind,
    action: Int,
    qrContext: CoroutineContext = Dispatchers.Default,
    row: @Composable (Int, () -> Unit) -> Unit = { label, open -> TransferButton(label, open) },
    complete: (ByteArray) -> Unit,
) {
    var scanning by remember(kind) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    row(action) { scanning = true }
    if (notice == R.string.pairing_camera_denied) {
        CameraSettingsDialog({ notice = null }) { notice = R.string.qr_failed }
    } else TransferNotice(notice) { notice = null }
    if (!scanning) return
    val frames = remember(kind) { Channel<String>(Channel.CONFLATED) }
    var progress by remember(kind) { mutableStateOf<QrProgress?>(null) }
    var rejected by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(frames) {
        attemptTransfer({
            scanning = false
            notice = R.string.qr_failed
        }) {
            val packet =
                session.qrReader(kind).use { reader ->
                    reader.readPacket(frames, qrContext) { current, ignored ->
                        rejected = ignored
                        progress = current
                    }
                }
            if (scanning) complete(packet)
            scanning = false
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        scanning = false
        notice = R.string.qr_stopped
    }
    PacketDialog(
        action,
        { scanning = false },
        media = { size ->
            radio.scan(
                { frames.trySend(it) },
                {
                    scanning = false
                    notice = R.string.pairing_camera_denied
                },
                size,
            )
        },
    ) {
        PacketProgress(progress, rejected)
    }
}

@Composable
private fun PacketProgress(current: QrProgress?, rejected: Boolean) {
    if (current != null && current.total > 0)
        Text(
            stringResource(R.string.qr_progress, current.read, current.total),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    Text(stringResource(if (rejected) R.string.qr_ignored else R.string.qr_keep))
}

@Composable
internal fun CameraSettingsDialog(close: () -> Unit, failed: () -> Unit) {
    val context = LocalContext.current
    PaneAlertDialog(
        onDismissRequest = close,
        text = {
            Text(
                stringResource(R.string.pairing_camera_denied),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.pairing_camera_settings) {
                val settings =
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                try {
                    context.startActivity(settings)
                    close()
                } catch (_: ActivityNotFoundException) {
                    failed()
                }
            }
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, close) },
    )
}

private suspend fun QrReader.readPacket(
    frames: ReceiveChannel<String>,
    qrContext: CoroutineContext,
    update: (QrProgress, Boolean) -> Unit,
): ByteArray {
    while (true) {
        val frame = frames.receive()
        val accepted = withContext(qrContext) { receive(frame) }
        update(accepted ?: progress(), accepted == null)
        if (accepted?.complete == true) return checkNotNull(message())
    }
}

@Composable
internal fun ShowPacket(
    model: InboxModel,
    screen: RequestRoute.Send,
    radio: RadioUi,
    explain: (() -> Unit) -> Unit,
    qrContext: CoroutineContext = Dispatchers.Default,
) {
    val session = model.persistent ?: return
    var showing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    TransferButton(R.string.qr_show) { explain { showing = true } }
    TransferNotice(error) { error = null }
    if (!showing) return
    var image by remember { mutableStateOf<QrMatrix?>(null) }
    LaunchedEffect(screen) {
        attemptTransfer({
            showing = false
            error = R.string.qr_failed
        }) {
            val packet = checkNotNull(model.awaitPacket(screen))
            session.qrParts(screen.kind.qrKind, packet).use { parts ->
                var sent = 0
                while (showing) {
                    if (sent == RECHECK_FRAMES) {
                        check(model.stillDelivers(screen, packet))
                        sent = 0
                    }
                    val next = withContext(qrContext) { radio.matrix(parts.next()) }
                    image = next
                    sent++
                    delay(FRAME_MILLIS)
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        showing = false
        error = R.string.qr_stopped
    }
    PacketDialog(R.string.qr_show, { showing = false }, media = { QrImage(image, it) }) {
        Text(stringResource(R.string.qr_send_help))
    }
}

/** Checks the packet between two code parts. Only a changed packet needs a full read. */
internal suspend fun InboxModel.stillDelivers(
    screen: RequestRoute.Send,
    packet: ByteArray,
): Boolean {
    val engine = persistent
    if (engine != null) {
        var saved: ByteArray? = null
        val started = screen === route.value && launchExclusive { saved = engine.handoff() }
        if (started) task?.join()
        if (!started || packet.contentEquals(saved)) return started && screen === route.value
    }
    return packet.contentEquals(awaitPacket(screen))
}

@Composable
internal fun PacketDialog(
    action: Int,
    close: () -> Unit,
    media: (@Composable (Modifier) -> Unit)?,
    cancel: Int = R.string.transfer_close,
    content: @Composable () -> Unit,
) {
    WindowDialog(close) { fold ->
        Surface(Modifier.fillMaxSize().keepScreenOn()) {
            CodeLayout(fold, media, limit = 240.dp) { code ->
                StepTitle(stringResource(action))
                code()
                content()
                TransferButton(cancel, close)
            }
        }
    }
}
