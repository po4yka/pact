// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.BLUETOOTH_ADVERTISE
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.CAMERA
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.po4yka.pact.core.ffi.TrialRadio
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal val RADIO_PACKET: UUID = UUID.fromString("a90f7a0d-d650-448b-a830-01a9cda33c71")
internal const val FRAME_LIMIT = 188
internal const val MTU_COST = 3
private const val TIME_LIMIT = 90_000L
private const val KEY_SIZE = 64
internal val FINISH = byteArrayOf(-1, -1, -1, -1)

internal fun cursor(offset: Int): ByteArray =
    ByteBuffer.allocate(Int.SIZE_BYTES).putInt(offset).array()

internal fun invitation(sending: Boolean, key: String): String =
    if (sending) "pact-ble1:s:$key" else "pact-ble1:r:$key"

internal fun invitationKey(text: String, sending: Boolean): String? {
    val expected = invitation(!sending, "")
    return text
        .takeIf { it.startsWith(expected) && it.length == expected.length + KEY_SIZE }
        ?.removePrefix(expected)
        ?.takeIf { it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
}

internal class RadioUi(
    val matrix: (String) -> QrMatrix,
    val scan: PairingScanner,
    val io: CoroutineDispatcher = Dispatchers.IO,
    val qr: CoroutineDispatcher = Dispatchers.Default,
)

internal class RadioSession(
    val central: Boolean,
    val source: (suspend () -> ByteArray)?,
) {
    private var exchange: Job? = null
    private var stopped = false

    suspend fun run(block: suspend () -> Unit) {
        if (stopped) return
        exchange = coroutineContext[Job]
        try {
            block()
        } finally {
            exchange = null
            stopped = true
        }
    }

    fun stop() {
        stopped = true
        exchange?.cancel()
    }
}

private fun radioPermissions(central: Boolean): Array<String> =
    if (central) arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_SCAN, CAMERA)
    else arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE)

internal fun radioPermissionError(central: Boolean?, grants: Map<String, Boolean>): Int? {
    if (central == null) return R.string.radio_denied
    return when (radioPermissions(central).firstOrNull { grants[it] != true }) {
        null -> null
        CAMERA -> R.string.pairing_camera_denied
        else -> R.string.radio_denied
    }
}

@Composable
internal fun RadioActions(
    ui: RadioUi,
    prepare: (suspend () -> ByteArray)?,
    beforeStart: (() -> Unit) -> Unit = { it() },
    row: @Composable (Int, () -> Unit) -> Unit = { label, start -> TransferButton(label, start) },
    complete: (ByteArray) -> Unit,
) {
    var active by remember { mutableStateOf<RadioSession?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var role by remember { mutableStateOf<Boolean?>(null) }
    val launcher =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) { grants ->
            val central = role
            role = null
            notice = radioPermissionError(central, grants)
            if (central != null && notice == null) active = RadioSession(central, prepare)
        }
    fun start(central: Boolean) {
        role = central
        launcher.launch(radioPermissions(central))
    }
    row(if (prepare == null) R.string.radio_receive else R.string.radio_send) {
        beforeStart { start(false) }
    }
    row(if (prepare == null) R.string.radio_scan_receive else R.string.radio_scan_send) {
        beforeStart { start(true) }
    }
    if (notice == R.string.pairing_camera_denied) {
        CameraSettingsDialog({ notice = null }) { notice = R.string.radio_failed }
    } else TransferNotice(notice) { notice = null }
    active?.let { session ->
        RadioDialog(
            ui,
            session,
            {
                session.stop()
                active = null
            },
            { message ->
                session.stop()
                notice = message
                active = null
            },
        ) { bytes ->
            active = null
            if (session.source != null) notice = R.string.radio_sent else complete(bytes)
        }
    }
}

@Composable
private fun RadioDialog(
    ui: RadioUi,
    session: RadioSession,
    close: () -> Unit,
    stopped: (Int) -> Unit,
    complete: (ByteArray) -> Unit,
) {
    val fail = { stopped(R.string.radio_failed) }
    val sending = session.source != null
    var transferring by remember(session) { mutableStateOf(false) }
    var key by remember(session) { mutableStateOf<String?>(null) }
    StopOnPause(session, stopped)
    LaunchedEffect(session) {
        if (!session.central) attemptTransfer(fail) { key = TrialRadio.newKey() }
        delay(TIME_LIMIT)
        stopped(R.string.radio_timeout)
    }
    session.Exchange(key, ui.io, { transferring = true }, fail, complete)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.radio_title)) },
        text = {
            RadioContent(ui, session, if (transferring) null else key, stopped) { text ->
                if (key == null) {
                    val candidate = invitationKey(text, sending)
                    if (candidate != null) key = candidate else stopped(R.string.radio_mismatch)
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.confirm_cancel, close)
        },
    )
}

@Composable
private fun RadioSession.Exchange(
    key: String?,
    io: CoroutineDispatcher,
    started: () -> Unit,
    fail: () -> Unit,
    complete: (ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(this, key) {
        val secret = key ?: return@LaunchedEffect
        this@Exchange.run {
            attemptTransfer(fail) {
                check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                val packet =
                    withContext(io) {
                        val radio = TrialRadio(secret, source)
                        context.radioExchange(this@Exchange, radio, started)
                    }
                check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                complete(packet)
            }
        }
    }
}

@Composable
private fun StopOnPause(session: RadioSession, stopped: (Int) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stopped(R.string.radio_background)
        }
        lifecycle.addObserver(observer)
        onDispose {
            session.stop()
            lifecycle.removeObserver(observer)
        }
    }
}

@Composable
private fun RadioContent(
    ui: RadioUi,
    session: RadioSession,
    key: String?,
    stopped: (Int) -> Unit,
    scanned: (String) -> Unit,
) {
    Column(Modifier.keepScreenOn()) {
        when {
            !session.central && key != null -> {
                Text(stringResource(R.string.radio_display))
                QrImage(rememberQrMatrix(invitation(session.source != null, key), ui.matrix, ui.qr))
            }
            session.central && key == null -> {
                Text(stringResource(R.string.radio_scan))
                ui.scan(scanned, { stopped(R.string.pairing_camera_denied) }, Modifier.size(240.dp))
            }
            else -> Text(stringResource(R.string.radio_wait))
        }
    }
}

private suspend fun Context.radioExchange(
    session: RadioSession,
    radio: TrialRadio,
    hide: () -> Unit,
): ByteArray {
    val manager = checkNotNull(getSystemService(BluetoothManager::class.java))
    check(checkSelfPermission(BLUETOOTH_CONNECT) == PERMISSION_GRANTED)
    return if (session.central) {
        check(checkSelfPermission(BLUETOOTH_SCAN) == PERMISSION_GRANTED)
        CentralTransfer().transfer(manager, radio, session.source != null)
    } else {
        check(checkSelfPermission(BLUETOOTH_ADVERTISE) == PERMISSION_GRANTED)
        PeripheralTransfer(radio.service, hide)
            .transfer(this, manager, radio, session.source != null)
    }
}
