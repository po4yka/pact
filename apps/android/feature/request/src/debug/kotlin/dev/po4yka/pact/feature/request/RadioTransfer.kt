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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.po4yka.pact.core.ffi.TrialRadio
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.Dispatchers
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

internal class RadioUi(val matrix: (String) -> QrMatrix, val scan: PairingScanner)

private class RadioSession(val central: Boolean, val prepare: (((ByteArray) -> Unit) -> Unit)?)

@Composable
internal fun RadioActions(
    ui: RadioUi,
    prepare: (((ByteArray) -> Unit) -> Unit)?,
    beforeStart: (() -> Unit) -> Unit = { it() },
    complete: (ByteArray) -> Unit,
) {
    var active by remember { mutableStateOf<RadioSession?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var role by remember { mutableStateOf<Boolean?>(null) }
    val launcher =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) { grants ->
            val central = role
            role = null
            if (central == null || grants.isEmpty() || grants.values.any { !it })
                notice = R.string.radio_denied
            else active = RadioSession(central, prepare)
        }
    fun start(central: Boolean) {
        role = central
        launcher.launch(
            if (central) arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_SCAN, CAMERA)
            else arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE),
        )
    }
    TransferButton(if (prepare == null) R.string.radio_receive else R.string.radio_send) {
        beforeStart { start(false) }
    }
    TransferButton(if (prepare == null) R.string.radio_scan_receive else R.string.radio_scan_send) {
        beforeStart { start(true) }
    }
    TransferNotice(notice) { notice = null }
    active?.let { session ->
        RadioDialog(
            ui,
            session,
            { active = null },
            {
                notice = R.string.radio_failed
                active = null
            },
        ) { bytes ->
            active = null
            if (session.prepare != null) notice = R.string.radio_sent else complete(bytes)
        }
    }
}

@Composable
private fun RadioDialog(
    ui: RadioUi,
    session: RadioSession,
    close: () -> Unit,
    fail: () -> Unit,
    complete: (ByteArray) -> Unit,
) {
    val sending = session.prepare != null
    var transferring by remember(session) { mutableStateOf(false) }
    var file by remember(session) { mutableStateOf<ByteArray?>(null) }
    var key by remember(session) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) close()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(session) {
        if (!session.central) attemptTransfer(fail) { key = TrialRadio.newKey() }
        delay(TIME_LIMIT)
        fail()
    }
    LaunchedEffect(session, key) {
        if (key != null) session.prepare?.invoke { file = it }
    }
    LaunchedEffect(session, key, file) {
        val secret = key ?: return@LaunchedEffect
        val bytes = file
        if (sending && bytes == null) return@LaunchedEffect
        attemptTransfer(fail) {
            check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            val packet =
                withContext(Dispatchers.IO) {
                    val radio = TrialRadio(secret, bytes)
                    context.radioExchange(session, radio) { transferring = true }
                }
            check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            complete(packet)
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.radio_title)) },
        text = {
            Column {
                val secret = key
                when {
                    !session.central &&
                        secret != null &&
                        !transferring &&
                        (!sending || file != null) -> {
                        Text(stringResource(R.string.radio_display))
                        QrImage(
                            rememberQrMatrix(
                                invitation(sending, secret),
                                ui.matrix,
                                Dispatchers.Default,
                            ),
                        )
                    }
                    session.central && secret == null -> {
                        Text(stringResource(R.string.radio_scan))
                        ui.scan(
                            { text ->
                                if (key == null) {
                                    val candidate = invitationKey(text, sending)
                                    if (candidate != null) key = candidate else fail()
                                }
                            },
                            fail,
                            Modifier.size(240.dp),
                        )
                    }
                    else -> Text(stringResource(R.string.radio_wait))
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.confirm_cancel, close)
        },
    )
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
        CentralTransfer().transfer(manager, radio, session.prepare != null)
    } else {
        check(checkSelfPermission(BLUETOOTH_ADVERTISE) == PERMISSION_GRANTED)
        PeripheralTransfer(radio.service, hide)
            .transfer(this, manager, radio, session.prepare != null)
    }
}
