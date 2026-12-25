// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
private fun DirectoryTools(actions: SavedActions, book: ContactBook) {
    val tools = actions.tools ?: return
    actions.kept?.LocalRetainedValuesStoreProvider("tools") {
        tools.receive(book, actions.directory)
    }
}

internal fun LazyListScope.savedActions(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    actions: SavedActions,
    filter: DirectoryFilter,
) {
    if (actions.directory) directoryItems(model, book, state, actions, filter)
    else contactItems(model, book, state, actions)
    item { JournalActions(model, book) }
}

private fun LazyListScope.directoryItems(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    actions: SavedActions,
    filter: DirectoryFilter,
) {
    val empty = book.devices.isEmpty()
    if (empty) item { EmptyDirectory(if (actions.canPair) model::startPairing else null) }
    item { HistoryAction(model, state.historyCount) }
    if (actions.canPair && !empty) pairItem(model)
    if (actions.tools != null) item { DirectoryTools(actions, book) }
    if (empty) item { PhoneLossGuide(true, Modifier.padding(horizontal = 16.dp)) }
    savedDevices(model, book, filter, actions.openRequests)
    blockedDevices(model, book)
}

private fun LazyListScope.contactItems(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    actions: SavedActions,
) {
    if (actions.tools != null) item { DirectoryTools(actions, book) }
    if (state.hasContact) {
        item { key(book) { SelectedContactActions(model, book, state) } }
        if (actions.canPair) pairItem(model)
    }
    savedDevices(model, book, null, actions.openRequests)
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
