// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.CircleMember
import dev.po4yka.pact.core.ffi.CircleReport
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import java.util.Date
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

private class ReceivedUpdate(val report: CircleReport, val packet: ByteArray)

@Composable
internal fun CircleActions(model: InboxModel, book: ContactBook) {
    val devices = model.persistent as? DeviceEnrollment ?: return
    if (!book.hasIdentity) return
    val operation = retain(model, book) { DirectoryOperation(model, book, RequestRoute.Manage) }
    var members by retain { mutableStateOf<ImmutableList<CircleMember>?>(null) }
    DirectoryRow(
        R.string.circle_title,
        R.drawable.request_circle,
        supporting = stringResource(R.string.circle_hint),
    ) {
        operation.run(R.string.circle_failed) {
            members = devices.circleMembers().toImmutableList()
        }
    }
    members?.let { list ->
        var peer by retain(list) { mutableStateOf<CircleMember?>(null) }
        val close = { if (peer != null) peer = null else members = null }
        key(peer) {
            CircleDialog(close) {
                val selected = peer
                if (selected == null) {
                    Text(stringResource(R.string.circle_guide))
                    if (list.isEmpty()) Text(stringResource(R.string.circle_empty))
                    list.forEach { phone ->
                        key(phone) {
                            MembershipRow(phone, { peer = phone }) {
                                operation.run(R.string.circle_failed) {
                                    devices.setCircleMember(phone.id, !phone.member)
                                    members = devices.circleMembers().toImmutableList()
                                }
                            }
                        }
                    }
                } else {
                    ExchangeUpdates(selected, list, devices, operation) { model.lock() }
                }
            }
        }
    }
    operation.Status()
}

@Composable
private fun CircleDialog(
    close: () -> Unit,
    action: Int? = null,
    accept: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    PaneAlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.circle_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = {
            ProtectWindow()
            if (action != null) TransferButton(action, accept)
            else TransferButton(R.string.transfer_close, close)
        },
        dismissButton = {
            if (action != null) TransferButton(R.string.confirm_cancel, close)
        },
    )
}

@Composable
private fun Identity(phone: CircleMember) {
    Column {
        Text(phone.name, Modifier.sensitiveData(), style = MaterialTheme.typography.titleMedium)
        Text(phone.fingerprint, Modifier.sensitiveData(), fontFamily = FontFamily.Monospace)
        if (phone.introduced) Text(stringResource(R.string.contact_introduced))
        if (phone.hasEvent) Text(stringResource(R.string.circle_revoked))
        else if (phone.blocked) Text(stringResource(R.string.circle_blocked))
    }
}

@Composable
internal fun MembershipRow(phone: CircleMember, exchange: () -> Unit, toggle: () -> Unit) {
    var confirm by remember(phone) { mutableStateOf(false) }
    HorizontalDivider()
    Identity(phone)
    if (phone.member && !phone.blocked) TransferButton(R.string.circle_exchange, exchange)
    if (!phone.member && phone.blocked) return
    val action = if (phone.member) R.string.circle_remove else R.string.circle_add
    TransferButton(action) { confirm = true }
    if (confirm)
        CircleDialog(
            { confirm = false },
            action,
            {
                confirm = false
                toggle()
            },
        ) {
            Text(
                stringResource(
                    if (phone.member) R.string.circle_leave else R.string.circle_consent,
                ),
            )
            Identity(phone)
        }
}

internal fun CircleMember.canReportTo(peer: CircleMember): Boolean =
    member && peer.member && !peer.blocked && !id.contentEquals(peer.id)

@Composable
private fun ExchangeUpdates(
    peer: CircleMember,
    members: ImmutableList<CircleMember>,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    applied: () -> Unit,
) {
    var received by remember { mutableStateOf<ReceivedUpdate?>(null) }
    Column {
        Identity(peer)
        OpenDeviceDocument(
            R.string.circle_open,
            R.string.confirm_check_file,
            stringResource(R.string.circle_inspect, isolated(peer.name) + "\n" + peer.fingerprint),
            operation,
            failure = R.string.circle_failed,
        ) { packet ->
            received = ReceivedUpdate(devices.inspectTrustUpdate(peer.id, packet), packet)
        }
        SendCircleUpdate(peer, members, devices, operation)
        received?.let { update ->
            CirclePreview(peer, update.report, { received = null }) {
                received = null
                operation.run(R.string.circle_failed) {
                    devices.applyTrustUpdate(peer.id, update.report.subject.id, update.packet)
                    applied()
                }
            }
        }
    }
}

@Composable
private fun SendCircleUpdate(
    peer: CircleMember,
    members: ImmutableList<CircleMember>,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
) {
    var pending by remember { mutableStateOf<CircleMember?>(null) }
    var output by retain { mutableStateOf<DeviceDocument?>(null) }
    Text(stringResource(R.string.circle_choose))
    members
        .filter { it.canReportTo(peer) }
        .forEach { subject ->
            HorizontalDivider()
            Identity(subject)
            TransferButton(subject.sendAction) { pending = subject }
        }
    pending?.let { subject ->
        CircleDialog(
            { pending = null },
            subject.sendAction,
            {
                pending = null
                operation.run(R.string.circle_failed) {
                    output =
                        DeviceDocument(
                            R.string.circle_ready,
                            devices.trustUpdate(peer.id, subject.id),
                        )
                }
            },
        ) {
            Text(stringResource(R.string.circle_outgoing))
            Text(stringResource(R.string.circle_recipient))
            Identity(peer)
            Text(stringResource(R.string.circle_subject))
            Identity(subject)
        }
    }
    output?.let { document -> DeliverDeviceDocument(document, operation) { output = null } }
}

private val CircleMember.sendAction: Int
    get() = if (hasEvent) R.string.circle_relay else R.string.circle_ask

@Composable
internal fun CirclePreview(
    peer: CircleMember,
    report: CircleReport,
    close: () -> Unit,
    apply: () -> Unit,
) {
    CircleDialog(close, if (report.revocation) R.string.circle_apply else null, apply) {
        Text(stringResource(R.string.circle_sender))
        Identity(peer)
        val time = dateTimeFormat().format(Date(report.issuedMillis))
        Text(stringResource(R.string.circle_time, time), Modifier.sensitiveData())
        Text(
            stringResource(
                if (report.revocation) R.string.circle_warning else R.string.circle_inquiry,
            ),
        )
        Text(stringResource(R.string.circle_subject))
        Identity(report.subject)
    }
}
