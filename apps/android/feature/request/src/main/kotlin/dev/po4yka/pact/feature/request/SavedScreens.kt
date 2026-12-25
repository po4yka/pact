// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.ImmutableList

/**
 * A rotation can put this row off the screen while a system picker is open. The tools keep their
 * state until the directory locks or the user leaves the screen.
 */
@Composable
private fun DirectoryTools(actions: SavedActions, book: ContactBook) {
    val tools = actions.tools ?: return
    actions.kept?.LocalRetainedValuesStoreProvider("tools") {
        tools.receive(book, actions.directory)
    }
}

internal fun LazyListScope.savedActions(
    model: InboxModel,
    book: ContactBook?,
    state: InboxState,
    actions: SavedActions,
    filter: DirectoryFilter,
) {
    val directory = actions.directory
    val tools = actions.tools
    if (book == null) {
        item {
            TextButton(model::unlock, Modifier.padding(horizontal = 16.dp)) {
                Text(
                    stringResource(
                        if (state.checkHistoryAfterUnlock) R.string.book_check_history
                        else R.string.book_open,
                    ),
                )
            }
        }
        return
    }
    if (!directory && tools != null) item { DirectoryTools(actions, book) }
    if (directory) item { HistoryAction(model, state.historyCount) }
    if (state.hasContact && !directory) {
        item { key(book) { SelectedContactActions(model, book, state) } }
    }
    if (actions.canPair && (state.hasContact || directory)) {
        item {
            OutlinedButton(
                model::startPairing,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Text(stringResource(R.string.pairing_start_title))
            }
        }
    }
    if (directory && tools != null) item { DirectoryTools(actions, book) }
    if (directory && book.devices.isEmpty())
        item { PhoneLossGuide(true, Modifier.padding(horizontal = 16.dp)) }
    savedDevices(model, book, if (directory) filter else null, actions.openRequests)
    if (directory) blockedDevices(model, book)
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
                    model.drafts.sendDeferredCheck(book)
                }
            }
            OutlinedButton(
                { model.withSelection(book, model.drafts::payment) },
                Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.payment_title))
            }
            OutlinedButton(
                { model.withSelection(book, model.drafts::propose) },
                Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.consent_title))
            }
        }
    }
}

private fun LazyListScope.savedDevices(
    model: InboxModel,
    book: ContactBook,
    filter: DirectoryFilter?,
    openRequests: (() -> Unit)?,
) {
    if (book.devices.isEmpty()) return
    item { SectionTitle(stringResource(R.string.book_devices)) }
    val visible = filter?.matching(book.devices) ?: book.devices
    if (filter != null) item { SearchDevices(filter, visible.isEmpty()) }
    items(
        visible.size,
        key = { if (book.added?.marks(visible[it]) == true) NewContact.KEY else it },
    ) { index ->
        val device = visible[index]
        val added = book.added?.takeIf { it.marks(device) }
        key(book, device) {
            OutlinedCard(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                colors = newContactCardColors(added),
            ) {
                if (added != null) NewContactLabel(added)
                ContactChoice(
                    device,
                    book.selected?.deviceId == device.deviceId,
                    openRequests != null,
                ) {
                    model.withSelection(book) { model.select(device, openRequests) }
                }
                if (filter != null) ContactDetails(model, book, device)
            }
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
                FingerprintBlock(stringResource(R.string.device_fingerprint), target.deviceId)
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
internal fun ConfirmAction(label: Int, body: String, target: String? = null, action: () -> Unit) {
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
    lookup: Boolean? = null,
) {
    val displayed =
        if (contact == null) records else records.filter { it.deviceId == contact.deviceId }
    RequestScaffold(stringResource(R.string.book_history), model::back, modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (contact != null) item { Paragraph(contact.label, Modifier.sensitiveData()) }
            if (lookup != null)
                item {
                    Paragraph(
                        stringResource(
                            if (lookup) R.string.history_exact else R.string.history_missing,
                        ),
                    )
                }
            if (displayed.isEmpty()) item { Paragraph(stringResource(R.string.history_empty)) }
            else if (contact == null && lookup == null)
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
