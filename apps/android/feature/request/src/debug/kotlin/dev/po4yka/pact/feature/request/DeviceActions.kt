// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.DeviceAssociation
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch

@Composable
internal fun DeviceActions(model: InboxModel, book: ContactBook) {
    val devices = model.persistent as? DeviceEnrollment ?: return
    if (!book.hasIdentity) return
    val operation = retain { DirectoryOperation(model, book, RequestRoute.Manage) }
    var links by retain { mutableStateOf<List<DeviceAssociation>?>(null) }
    var output by retain { mutableStateOf<DeviceDocument?>(null) }
    fun show() {
        operation.run(R.string.device_failed) { links = devices.deviceLinks() }
    }
    ToolGroup(R.string.manage_phones) {
        DirectoryRow(
            R.string.device_links,
            R.drawable.request_devices,
            supporting = stringResource(R.string.device_links_hint),
            onClick = ::show,
        )
        val hint = stringResource(R.string.policy_hint)
        TrustActions(devices, operation, model::refresh, output = { output = it }) { label, open ->
            DirectoryRow(label, R.drawable.request_trust, supporting = hint, onClick = open)
        }
        if (book.devices.isNotEmpty()) {
            val warning = stringResource(R.string.rotation_hint)
            RotationActions(book, devices, operation, output = { output = it }) { label, open ->
                DirectoryRow(label, R.drawable.request_key, supporting = warning, onClick = open)
            }
        }
    }
    ToolGroup(R.string.manage_contacts) {
        if (book.devices.any { it.remote == null }) {
            val hint = stringResource(R.string.intro_hint)
            IntroductionActions(book, devices, operation, output = { output = it }) { label, open ->
                val icon = R.drawable.request_person_add
                DirectoryRow(label, icon, supporting = hint, onClick = open)
            }
        }
        CircleActions(model, book)
    }
    links?.let { current ->
        DeviceDialog(
            current.toImmutableList(),
            {
                links = null
                model.refresh()
            },
            { output = DeviceDocument(R.string.device_event_ready, it) },
        ) {
            EnrollmentActions(book, devices, operation, { output = it }) {
                links = it
            }
        }
    }
    operation.Status()
    output?.let { document ->
        DeliverDeviceDocument(document, operation) { output = null }
    }
}

@Composable
private fun DeviceDialog(
    links: ImmutableList<DeviceAssociation>,
    close: () -> Unit,
    resend: (ByteArray) -> Unit,
    content: @Composable () -> Unit,
) {
    DeviceTask(R.string.device_links, close) {
        Text(stringResource(R.string.device_steps))
        content()
        links.forEach { link ->
            Text(
                stringResource(
                    R.string.device_link,
                    isolated(link.primaryName),
                    link.primaryId,
                    isolated(link.secondaryName),
                    link.secondaryId,
                ),
                Modifier.sensitiveData(),
            )
            if (link.event.isNotEmpty())
                TransferButton(R.string.device_resend) { resend(link.event) }
        }
    }
}

@Composable
internal fun DeviceTask(title: Int, close: () -> Unit, content: @Composable () -> Unit) {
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
            Column(Modifier.padding(horizontal = 16.dp)) {
                TransferButton(R.string.transfer_close, close)
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(title),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    content()
                }
            }
        }
    }
}

@Composable
private fun EnrollmentActions(
    book: ContactBook,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    output: (DeviceDocument) -> Unit,
    updated: (List<DeviceAssociation>) -> Unit,
) {
    val selected = book.selected
    var confirmProof by remember { mutableStateOf(false) }
    if (selected != null && selected.remote == null) {
        Text(selected.label, Modifier.sensitiveData())
        TransferButton(R.string.device_proof) { confirmProof = true }
        if (confirmProof)
            TransferConfirm(
                R.string.confirm_create_proof,
                stringResource(R.string.device_proof_confirm, selected.label),
                {
                    confirmProof = false
                    operation.run(R.string.device_failed) {
                        output(
                            DeviceDocument(
                                R.string.device_proof_ready,
                                devices.deviceProof(selected),
                            ),
                        )
                    }
                },
                { confirmProof = false },
            )
        OpenDeviceDocument(
            R.string.device_admit,
            R.string.confirm_sign_link,
            stringResource(R.string.device_admit_confirm, selected.label),
            operation,
        ) { proof ->
            val event = devices.admitDevice(selected, proof)
            updated(devices.deviceLinks())
            output(DeviceDocument(R.string.device_event_ready, event))
        }
    } else Text(stringResource(R.string.device_select))
    AcceptDeviceLink(devices, operation, updated)
}

@Composable
private fun AcceptDeviceLink(
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    updated: (List<DeviceAssociation>) -> Unit,
) {
    var candidate by remember { mutableStateOf<DeviceAssociation?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val open = documentPicker { uri ->
        scope.launch {
            attemptTransfer({ operation.notice = R.string.device_failed }) {
                val file = context.readDocument(uri, Document.Device)
                operation.run(R.string.device_failed) {
                    candidate = devices.inspectDevice(file)
                }
            }
        }
    }
    TransferButton(R.string.device_accept, open)
    candidate?.let { link ->
        val phones =
            stringResource(
                R.string.policy_devices,
                isolated(link.primaryName),
                link.primaryId,
                isolated(link.secondaryName),
                link.secondaryId,
            )
        TrustConfirmation(
            phones + "\n" + stringResource(R.string.device_accept_confirm),
            R.string.device_save_link,
            link.secondaryId,
            { candidate = null },
        ) {
            candidate = null
            operation.run(R.string.device_failed) {
                devices.acceptDevice(link.event)
                updated(devices.deviceLinks())
                operation.notice = R.string.device_accepted
            }
        }
    }
}

@Composable
internal fun OpenDeviceDocument(
    label: Int,
    action: Int,
    body: String,
    operation: DirectoryOperation,
    failure: Int = R.string.device_failed,
    accept: suspend (ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf<ByteArray?>(null) }
    val open = documentPicker { uri ->
        scope.launch {
            attemptTransfer({ operation.notice = failure }) {
                input = context.readDocument(uri, Document.Device)
            }
        }
    }
    TransferButton(label, open)
    input?.let { bytes ->
        TransferConfirm(
            action,
            body,
            {
                input = null
                operation.run(failure) { accept(bytes) }
            },
            { input = null },
        )
    }
}

@Composable
internal fun DeliverDeviceDocument(
    document: DeviceDocument,
    operation: DirectoryOperation,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    val save =
        savePicker(Document.Device) { uri ->
            scope.launch {
                attemptTransfer({ failed = true }) {
                    context.writeDocument(uri, Document.Device) { document.bytes }
                    close()
                    operation.notice = R.string.transfer_saved
                }
            }
        }
    AlertDialog(
        onDismissRequest = close,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(document.body))
                document.recipient?.let { Text(it, Modifier.sensitiveData()) }
                TransferButton(R.string.device_save, save)
                TransferButton(R.string.device_share) {
                    scope.launch {
                        attemptTransfer({ failed = true }) {
                            context.shareDocument(Document.Device, document.bytes)
                        }
                    }
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.transfer_close, close)
        },
    )
    TransferNotice(if (failed) R.string.transfer_error else null) { failed = false }
}
