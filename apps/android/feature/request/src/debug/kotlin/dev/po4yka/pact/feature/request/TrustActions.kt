// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.TrustEvent
import dev.po4yka.pact.core.ffi.TrustHistory
import dev.po4yka.pact.core.ffi.TrustPermission
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch

internal val TrustPermission.label: Int
    get() =
        when (this) {
            TrustPermission.Linked -> R.string.policy_linked
            TrustPermission.Checks -> R.string.policy_checks
            TrustPermission.Full -> R.string.policy_full
            TrustPermission.Revoked -> R.string.policy_revoked
        }

/** The history line states what holds. [label] is a command on a button. */
private val TrustPermission.state: Int
    get() =
        when (this) {
            TrustPermission.Full -> R.string.policy_state_full
            TrustPermission.Revoked -> R.string.policy_state_revoked
            else -> label
        }

@Composable
@ReadOnlyComposable
private fun identity(link: TrustHistory): String =
    stringResource(
        R.string.policy_devices,
        isolated(link.primaryName),
        link.primaryId,
        isolated(link.secondaryName),
        link.secondaryId,
    )

@Composable
@ReadOnlyComposable
private fun status(link: TrustHistory): String =
    when (link.status) {
        "current" -> stringResource(R.string.policy_current, link.version.toString())
        "older" -> stringResource(R.string.policy_older)
        "missing" -> stringResource(R.string.policy_missing, (link.version + 1u).toString())
        "conflict" -> stringResource(R.string.policy_conflict)
        "rollback" -> stringResource(R.string.policy_rollback)
        else -> stringResource(R.string.policy_blocked)
    }

@Composable
@ReadOnlyComposable
private fun summary(event: TrustEvent) =
    stringResource(
        R.string.policy_event,
        event.version.toString(),
        stringResource(event.permission.state),
    )

private class ProposedChange(val link: TrustHistory, val saved: TrustHistory, val packet: ByteArray)

@Composable
internal fun TrustActions(
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    close: () -> Unit,
    output: (DeviceDocument) -> Unit,
    row: @Composable (Int, () -> Unit) -> Unit = { label, open -> TransferButton(label, open) },
) {
    var history by retain { mutableStateOf<ImmutableList<TrustHistory>?>(null) }
    var preview by remember { mutableStateOf<ProposedChange?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val open = documentPicker { uri ->
        scope.launch {
            attemptTransfer({ operation.notice = R.string.policy_failed }) {
                val bytes = context.readDocument(uri, Document.Device)
                operation.run(R.string.policy_failed) {
                    val link = devices.inspectTrust(bytes)
                    val saved = history?.singleOrNull(link::sameLinkAs)
                    if (saved == null) operation.notice = R.string.policy_failed
                    else preview = ProposedChange(link, saved, bytes)
                }
            }
        }
    }
    row(R.string.policy_history) {
        operation.run(R.string.policy_failed) { history = devices.trustHistory().toImmutableList() }
    }
    val links = history ?: return
    HistoryDialog(
        links,
        open,
        {
            history = null
            close()
        },
    ) { link ->
        TrustEntry(devices, operation, link, output) { history = it.toImmutableList() }
    }
    preview?.let { change ->
        TrustConfirmation(
            previewText(change.link, change.saved),
            R.string.policy_update,
            change.link.secondaryId,
            { preview = null },
        ) {
            preview = null
            operation.run(R.string.policy_failed) {
                val updated = devices.applyTrust(change.packet)
                history =
                    links.map { if (it.sameLinkAs(updated)) updated else it }.toImmutableList()
            }
        }
    }
}

@Composable
private fun HistoryDialog(
    links: ImmutableList<TrustHistory>,
    open: () -> Unit,
    close: () -> Unit,
    content: @Composable (TrustHistory) -> Unit,
) {
    DeviceTask(R.string.policy_history, close) {
        Text(stringResource(R.string.policy_help))
        TransferButton(R.string.policy_import, open)
        links.forEach { link -> key(link) { content(link) } }
    }
}

@Composable
private fun TrustEntry(
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    link: TrustHistory,
    output: (DeviceDocument) -> Unit,
    refresh: (List<TrustHistory>) -> Unit,
) {
    Column {
        HorizontalDivider()
        Text(identity(link), Modifier.sensitiveData())
        if (link.localSecondary)
            Text(stringResource(R.string.policy_this), Modifier.sensitiveData())
        Text(status(link), Modifier.sensitiveData())
        ManageTrust(devices, operation, link) { packet, refreshed ->
            refresh(refreshed)
            output(DeviceDocument(R.string.policy_share, packet))
        }
        link.events.forEach { event ->
            Text(summary(event), Modifier.sensitiveData())
            if (event.packet.isNotEmpty())
                TransferButton(R.string.policy_send) {
                    output(DeviceDocument(R.string.policy_share, event.packet))
                }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun previewText(link: TrustHistory, saved: TrustHistory): String {
    val incoming = link.events.last()
    val waiting = saved.waiting
    var body = identity(link) + "\n" + summary(incoming) + "\n" + status(link)
    if (link.localSecondary) body += "\n" + stringResource(R.string.policy_this)
    if (waiting.isNotEmpty()) {
        body += "\n" + stringResource(R.string.policy_queued)
        waiting.forEach { body += "\n" + summary(it) }
    }
    return body + "\n" + stringResource(R.string.policy_confirm)
}

@Composable
internal fun TrustConfirmation(
    body: String,
    action: Int,
    target: String?,
    cancel: () -> Unit,
    accept: () -> Unit,
) {
    PaneAlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(action)) },
        text = { Text(body, Modifier.verticalScroll(rememberScrollState()).sensitiveData()) },
        confirmButton = {
            ProtectWindow()
            Column {
                if (target != null) Text(target.substringAfterLast(' '), Modifier.sensitiveData())
                TransferButton(action, accept)
            }
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, cancel) },
    )
}

@Composable
private fun ManageTrust(
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    link: TrustHistory,
    changed: (ByteArray, List<TrustHistory>) -> Unit,
) {
    if (!link.canManage) return
    var choice by remember(link) { mutableStateOf<TrustPermission?>(null) }
    val active = link.events.last().permission
    TrustPermission.entries
        .filter {
            it != TrustPermission.Linked &&
                it != active &&
                (!link.revocationOnly || it == TrustPermission.Revoked)
        }
        .forEach { permission ->
            TransferButton(permission.label) { choice = permission }
        }
    choice?.let { permission ->
        val warning =
            if (permission == TrustPermission.Revoked) R.string.policy_remove
            else R.string.policy_sign
        TrustConfirmation(
            identity(link) +
                "\n" +
                stringResource(permission.label) +
                "\n" +
                stringResource(warning),
            when (permission) {
                TrustPermission.Checks -> R.string.policy_limit
                TrustPermission.Full -> R.string.policy_permit
                TrustPermission.Revoked -> R.string.policy_revoke_phone
                TrustPermission.Linked -> error("A link has no permission action")
            },
            link.secondaryId,
            { choice = null },
        ) {
            choice = null
            operation.run(R.string.policy_failed) {
                val packet = devices.changeTrust(link, permission)
                changed(packet, devices.trustHistory())
            }
        }
    }
}
