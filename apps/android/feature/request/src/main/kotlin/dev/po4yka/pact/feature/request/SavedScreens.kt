// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import java.text.DateFormat
import java.util.Date
import kotlinx.collections.immutable.ImmutableList

internal fun LazyListScope.savedActions(
    model: InboxModel,
    book: ContactBook?,
    state: InboxState,
    canPair: Boolean,
    directory: Boolean,
    tools: TransferSlots?,
    filter: DirectoryFilter,
) {
    if (book == null) {
        item {
            TextButton(model::unlock, Modifier.padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.book_open))
            }
        }
        return
    }
    if (!directory && tools != null) item { tools.receive(book, false) }
    if (directory) item { HistoryAction(model, state.historyCount) }
    if (state.hasContact && !directory) {
        item { key(book) { SelectedContactActions(model, book, state) } }
    }
    if (canPair && (state.hasContact || directory)) {
        item {
            OutlinedButton(
                model::startPairing,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Text(stringResource(R.string.pairing_start_title))
            }
        }
    }
    if (directory && tools != null) item { tools.receive(book, true) }
    savedDevices(model, book, if (directory) filter else null)
    if (!directory) item { HistoryAction(model, state.historyCount) }
    item { JournalActions(model, book) }
}

@Composable
private fun SelectedContactActions(model: InboxModel, book: ContactBook, state: InboxState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (state.outgoing)
            ConfirmAction(
                R.string.book_cancel,
                stringResource(R.string.book_cancel_body),
            ) {
                model.withSelection(book, model::cancel)
            }
        else if (state.incoming != null)
            ConfirmAction(
                R.string.book_abandon,
                stringResource(R.string.book_abandon_body),
            ) {
                model.withSelection(book, model::cancel)
            }
        else if (book.selected?.remote == null && book.selected?.access == ContactAccess.Ordinary) {
            book.selected.let { contact ->
                ConfirmAction(
                    R.string.deferred_check,
                    contact.label + "\n\n" + stringResource(R.string.deferred_limit),
                    target = contact.label,
                ) {
                    model.sendDeferredCheck(book)
                }
            }
            OutlinedButton({ model.withSelection(book, model::payment) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.payment_title))
            }
            OutlinedButton({ model.withSelection(book, model::propose) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.consent_title))
            }
        }
    }
}

private fun LazyListScope.savedDevices(
    model: InboxModel,
    book: ContactBook,
    filter: DirectoryFilter?,
) {
    if (book.devices.isNotEmpty()) {
        item { SectionTitle(stringResource(R.string.book_devices)) }
        val visible = filter?.matching(book.devices) ?: book.devices
        if (filter != null) item { SearchDevices(filter, visible.isEmpty()) }
        items(visible.size) { index ->
            val device = visible[index]
            val selected = book.selected?.deviceId == device.deviceId
            val available = device.access != ContactAccess.Paused
            OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                ListItem(
                    modifier =
                        Modifier.sensitiveData().selectable(
                            selected = selected,
                            enabled = available,
                            role = Role.RadioButton,
                        ) {
                            model.withSelection(book) { model.select(device) }
                        },
                    supportingContent = {
                        Column {
                            Text(device.deviceId, Modifier.sensitiveData(), style = tabular())
                            if (available) {
                                Text(
                                    stringResource(
                                        if (selected) R.string.book_selected
                                        else R.string.book_choose,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    },
                ) {
                    DeviceTrust(device)
                }
                FlowRow {
                    if (filter != null) key(book, device) { ContactDetails(model, book, device) }
                    ConfirmAction(
                        R.string.book_revoke,
                        stringResource(R.string.book_revoke_body, device.name, device.deviceId),
                        target = device.label,
                    ) {
                        model.withSelection(book) { model.revoke(device) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeviceTrust(device: SavedContact) {
    Column {
        device.localAlias?.let {
            Text(stringResource(R.string.alias_label, it), Modifier.sensitiveData())
        }
        Text(device.name, Modifier.sensitiveData())
        device.introduced?.let { introduced ->
            val origin = if (introduced) R.string.contact_introduced else R.string.contact_person
            Text(stringResource(origin), Modifier.sensitiveData())
        }
        if (device.access != ContactAccess.Ordinary) {
            val status =
                if (device.access == ContactAccess.Paused) R.string.contact_paused
                else R.string.contact_checks
            Text(stringResource(status), Modifier.sensitiveData())
        }
        device.remote?.let {
            Text(
                stringResource(R.string.remote_status, it) +
                    device.verifiedAt
                        ?.let { instant ->
                            "\n" + DateFormat.getDateTimeInstance().format(Date.from(instant))
                        }
                        .orEmpty(),
                Modifier.sensitiveData(),
            )
        }
    }
}

@Composable
private fun HistoryAction(model: InboxModel, count: Int?) {
    TextButton({ model.journal() }, Modifier.padding(horizontal = 16.dp)) {
        Text(
            if (count == null) stringResource(R.string.book_history)
            else stringResource(R.string.book_count, count),
        )
    }
}

@Composable
private fun JournalActions(model: InboxModel, book: ContactBook) {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp)) {
        if (book.hasIdentity) {
            ConfirmAction(
                R.string.book_export,
                stringResource(R.string.book_export_body),
                action = model::exportRevocation,
            )
        }
        if (book.devices.isNotEmpty()) {
            ConfirmAction(R.string.book_import, stringResource(R.string.book_import_body)) {
                model.withSelection(book) {
                    model.previewRevocation(RevocationText.decode(readClipboardText(context)))
                }
            }
        }
    }
}

@Composable
internal fun RevocationDialog(target: RevocationPreview, model: InboxModel) {
    val dismiss = { model.dismissRevocation(target) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.book_verified_revocation)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DialogTerm(stringResource(R.string.device_reported), target.name)
                DialogTerm(stringResource(R.string.device_fingerprint), target.deviceId)
                Text(stringResource(R.string.book_revoke_effect))
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton({ model.applyRevocation(target) }) {
                Text(stringResource(R.string.book_revoke))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}

@Composable
private fun ConfirmAction(label: Int, body: String, target: String? = null, action: () -> Unit) {
    var showing by remember(body) { mutableStateOf(false) }
    val title = stringResource(label)
    val button =
        if (target == null) Modifier
        else Modifier.sensitiveData().semantics { contentDescription = "$title · $target" }
    TextButton({ showing = true }, button) { Text(title) }
    if (showing)
        AlertDialog(
            onDismissRequest = { showing = false },
            title = { Text(title) },
            text = { Text(body, Modifier.verticalScroll(rememberScrollState()).sensitiveData()) },
            confirmButton = {
                ProtectWindow()
                TextButton({
                    showing = false
                    action()
                }) {
                    Text(title)
                }
            },
            dismissButton = {
                TextButton({ showing = false }) { Text(stringResource(R.string.confirm_cancel)) }
            },
        )
}

@Composable
internal fun HistoryScreen(
    records: ImmutableList<RequestRecord>,
    model: InboxModel,
    modifier: Modifier = Modifier,
    contact: SavedContact? = null,
) {
    val displayed =
        if (contact == null) records else records.filter { it.deviceId == contact.deviceId }
    RequestScaffold(stringResource(R.string.book_history), model::back, modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (contact != null) item { Paragraph(contact.label) }
            if (displayed.isEmpty()) item { Paragraph(stringResource(R.string.history_empty)) }
            else if (contact == null)
                item {
                    ConfirmAction(
                        R.string.history_clear,
                        stringResource(R.string.history_clear_body),
                        action = model::clearHistory,
                    )
                }
            displayed.forEach { record ->
                item { HistoryEntry(record) }
                record.terms?.let { terms(it) }
            }
        }
    }
}

@Composable
internal fun HistoryEntry(record: RequestRecord) {
    val direction = if (record.incoming) R.string.history_from else R.string.history_to
    val time = DateFormat.getDateTimeInstance().format(Date.from(record.created))
    ListItem(
        modifier = Modifier.sensitiveData(),
        supportingContent = {
            Text(
                stringResource(
                    direction,
                    record.deviceName,
                    time,
                    record.deviceId,
                ) +
                    record.remote
                        ?.let { "\n" + stringResource(R.string.remote_status, it) }
                        .orEmpty(),
                Modifier.sensitiveData(),
            )
        },
    ) {
        HistoryTitle(record.kind, record.status)
    }
}

@Composable
internal fun HistoryTitle(kind: RequestKind, status: RecordStatus) {
    val label =
        when (kind) {
            RequestKind.ContactCheck -> R.string.history_check
            RequestKind.ClaimConfirmation -> R.string.history_payment
            RequestKind.ActionApproval -> R.string.consent_family
            RequestKind.DeviceAdmission -> R.string.consent_admit
            RequestKind.DeviceRevocation -> R.string.consent_revoke
        }
    Text(
        if (status == RecordStatus.Revoked && kind == RequestKind.ContactCheck)
            stringResource(R.string.history_revoked)
        else
            stringResource(
                R.string.history_status,
                stringResource(label),
                stringResource(status.label()),
            ),
        Modifier.sensitiveData(),
    )
}

private fun RecordStatus.label(): Int =
    when (this) {
        RecordStatus.Pending -> R.string.history_pending
        RecordStatus.Reviewing -> R.string.history_reviewing
        RecordStatus.Approved -> R.string.history_approved
        RecordStatus.Declined -> R.string.history_declined
        RecordStatus.Cancelled -> R.string.history_cancelled
        RecordStatus.Expired -> R.string.history_expired
        RecordStatus.Revoked -> R.string.history_peer_revoked
        RecordStatus.Invalid -> R.string.history_invalid
    }

@Composable
internal fun ExportRevocation(
    text: String,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    tools: TransferSlots? = null,
) {
    val context = LocalContext.current
    RequestScaffold(stringResource(R.string.book_export), close, modifier) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Paragraph(stringResource(R.string.book_export_body)) }
            item { tools?.revoke?.invoke(text) }
            item {
                Button({ shareText(context, text) }, Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.book_save))
                }
            }
        }
    }
}
