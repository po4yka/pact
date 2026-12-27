// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.ffi.ContactAccess

/**
 * A rotation can put this row off the screen while a system picker is open. The tools keep their
 * state until the directory locks or the user leaves the screen.
 */
@Composable
private fun KeptTools(
    actions: SavedActions,
    key: String,
    content: @Composable (TransferSlots) -> Unit,
) {
    val tools = actions.tools ?: return
    actions.kept?.LocalRetainedValuesStoreProvider(key) { content(tools) }
}

@Composable
private fun Tools(actions: SavedActions, book: ContactBook, place: TransferPlace) {
    KeptTools(actions, place.name) { it.tools(book, place) }
}

internal fun LazyListScope.savedActions(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    actions: SavedActions,
    filter: DirectoryFilter,
) {
    if (actions.directory) directoryItems(model, book, actions, filter)
    else {
        contactItems(model, book, state, actions)
        item {
            Column(Modifier.padding(horizontal = 16.dp)) { JournalActions(model, book) }
        }
    }
}

private fun LazyListScope.directoryItems(
    model: InboxModel,
    book: ContactBook,
    actions: SavedActions,
    filter: DirectoryFilter,
) {
    val empty = book.devices.isEmpty()
    if (empty) item { EmptyDirectory(if (actions.canPair) model::startPairing else null) }
    if (actions.tools != null) {
        item {
            Tools(actions, book, TransferPlace.Arrival)
            if (!empty) KeptTools(actions, "resume") { it.resume(book, actions.openRequests) }
        }
    }
    directoryContacts(model, book, actions, filter)
    pairingTools(model, book, actions, pair = actions.canPair && !empty)
    item(TransferPlace.Management.name) {
        ToolCard {
            BlockedDevicesRow(model, book)
            Tools(actions, book, TransferPlace.Management)
            PhoneLossRow()
            JournalActions(model, book, rows = true)
        }
    }
}

private fun LazyListScope.pairingTools(
    model: InboxModel,
    book: ContactBook,
    actions: SavedActions,
    pair: Boolean,
) {
    if (!pair && actions.tools == null) return
    item(TransferPlace.Remote.name) {
        ToolCard {
            if (pair) {
                DirectoryRow(
                    R.string.pairing_start_title,
                    R.drawable.request_pair,
                    onClick = model::startPairing,
                )
            }
            Tools(actions, book, TransferPlace.Remote)
        }
    }
}

@Composable
private fun ToolCard(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), content = content)
}

private fun LazyListScope.contactItems(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    actions: SavedActions,
) {
    if (actions.tools != null) item { Tools(actions, book, TransferPlace.Requests) }
    if (state.hasContact) {
        item { key(book) { SelectedContactActions(model, book, state) } }
        if (actions.canPair) pairItem(model)
    }
    savedDevices(model, book)
    item { HistoryAction(model, state.historyCount) }
}

private fun LazyListScope.pairItem(model: InboxModel) {
    item {
        OutlinedButton(
            model::startPairing,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Text(stringResource(R.string.pairing_start_title))
        }
    }
}

@Composable
private fun SelectedContactActions(model: InboxModel, book: ContactBook, state: InboxState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (state.outgoing)
            ConfirmAction(
                R.string.book_cancel,
                stringResource(R.string.book_cancel_body),
            ) {
                model.withSelection(book, action = model::cancel)
            }
        else if (state.incoming != null)
            ConfirmAction(
                R.string.book_abandon,
                stringResource(R.string.book_abandon_body),
            ) {
                model.withSelection(book, action = model::cancel)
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
                { model.withSelection(book, action = model.drafts::payment) },
                Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.payment_title))
            }
            OutlinedButton(
                { model.withSelection(book, action = model.drafts::propose) },
                Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.consent_title))
            }
        }
    }
}

private fun LazyListScope.directoryContacts(
    model: InboxModel,
    book: ContactBook,
    actions: SavedActions,
    filter: DirectoryFilter,
) {
    if (book.devices.isEmpty()) return
    val visible = filter.matching(book.devices)
    item { SearchDevices(filter, visible.isEmpty()) }
    items(
        visible.size,
        key = { if (book.added?.marks(visible[it]) == true) NewContact.KEY else it },
    ) { index ->
        val device = visible[index]
        val paused = device.effectiveAccess == ContactAccess.Paused
        val trust: @Composable () -> Unit = {
            KeptTools(actions, "trust ${device.deviceId}") { it.trust(book, device) }
        }
        key(book, device) {
            ContactCard(
                device,
                added = book.added?.takeIf { it.marks(device) },
                openRequests =
                    if (paused) null
                    else
                        ({
                            model.withSelection(book) { model.select(device, actions.openRequests) }
                        }),
                trust = if (paused && actions.tools != null) trust else null,
            ) {
                ContactDetails(model, book, device)
            }
        }
    }
}

private fun LazyListScope.savedDevices(model: InboxModel, book: ContactBook) {
    if (book.devices.isEmpty()) return
    item { SectionTitle(stringResource(R.string.book_devices)) }
    items(book.devices.size) { index ->
        val device = book.devices[index]
        key(book, device) {
            OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                ContactChoice(device, book.selected?.deviceId == device.deviceId) {
                    model.withSelection(book) { model.select(device) }
                }
            }
        }
    }
}

@Composable
private fun HistoryAction(model: InboxModel, count: Int?) {
    TextButton({ model.journal() }, Modifier.padding(horizontal = 16.dp)) {
        Text(historyTitle(count))
    }
}

@Composable
@ReadOnlyComposable
internal fun historyTitle(count: Int?): String =
    if (count == null) stringResource(R.string.book_history)
    else stringResource(R.string.book_count, count)

/** The two uses of a revocation code. A code can also name a device that is blocked already. */
@Composable
private fun JournalActions(model: InboxModel, book: ContactBook, rows: Boolean = false) {
    val context = LocalContext.current
    if (book.hasIdentity) {
        ConfirmAction(
            R.string.book_export,
            stringResource(R.string.book_export_body),
            icon = R.drawable.request_prepare.takeIf { rows },
            action = model::exportRevocation,
        )
    }
    if (book.saved.isNotEmpty()) {
        ConfirmAction(
            R.string.book_import,
            stringResource(R.string.book_import_body),
            icon = R.drawable.request_check.takeIf { rows },
        ) {
            model.withSelection(book) {
                model.previewRevocation(RevocationText.decode(readClipboardText(context)))
            }
        }
    }
}
