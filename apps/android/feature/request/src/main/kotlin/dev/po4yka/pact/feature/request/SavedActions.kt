// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.SavedContact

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

/** The parts of [InboxScreen] for the saved contact that the user selected in Contacts. */
internal fun requestSections(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    actions: SavedActions,
): InboxSections =
    InboxSections(
        header = {
            if (actions.tools != null)
                item(TransferPlace.Input.name) { Tools(actions, book, TransferPlace.Input) }
            book.selected?.let { item { ContactHeader(it) } }
        },
        others = {
            val contact = book.selected
            val open = state.outgoing || state.incoming != null
            if (!open && contact?.effectiveAccess == ContactAccess.Ordinary) {
                otherRequests(model, book, contact)
            }
        },
        tools =
            if (actions.tools == null) null else ({ Tools(actions, book, TransferPlace.Receive) }),
    )

internal fun LazyListScope.requestNotifications(book: ContactBook, actions: SavedActions) {
    if (actions.tools != null)
        item(TransferPlace.Notifications.name) { Tools(actions, book, TransferPlace.Notifications) }
}

internal fun LazyListScope.directoryItems(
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
            JournalActions(model, book)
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

private fun LazyListScope.otherRequests(
    model: InboxModel,
    book: ContactBook,
    contact: SavedContact,
) {
    item { SectionTitle(stringResource(R.string.inbox_other)) }
    item {
        key(book) {
            ToolCard {
                ConfirmAction(
                    R.string.deferred_check,
                    contact.label + "\n\n" + stringResource(R.string.deferred_limit),
                    target = contact.label,
                    icon = DesignR.drawable.symbol_schedule,
                ) {
                    model.drafts.sendDeferredCheck(book)
                }
                DirectoryRow(R.string.payment_title, R.drawable.symbol_payments) {
                    model.withSelection(book, action = model.drafts::payment)
                }
                DirectoryRow(R.string.consent_title, R.drawable.symbol_fact_check) {
                    model.withSelection(book, action = model.drafts::propose)
                }
            }
        }
    }
}

/** Removes the open request from this device. The card of the request shows it. */
@Composable
internal fun CancelRequest(
    model: InboxModel,
    book: ContactBook,
    state: InboxState,
    headline: String,
) {
    key(book) {
        ConfirmAction(
            if (state.outgoing) R.string.book_cancel else R.string.book_abandon,
            stringResource(
                if (state.outgoing) R.string.book_cancel_body else R.string.book_abandon_body,
            ),
            target = headline,
            modifier = Modifier.fillMaxWidth(),
        ) {
            model.withSelection(book, action = model::cancel)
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

@Composable
@ReadOnlyComposable
internal fun historyTitle(count: Int?): String =
    if (count == null) stringResource(R.string.book_history)
    else stringResource(R.string.book_count, count)

/** The two uses of a revocation code. A code can also name a device that is blocked already. */
@Composable
private fun JournalActions(model: InboxModel, book: ContactBook) {
    if (book.hasIdentity) {
        ConfirmAction(
            R.string.book_export,
            stringResource(R.string.book_export_body),
            icon = R.drawable.request_prepare,
            action = model::exportRevocation,
        )
    }
    if (book.saved.isNotEmpty()) {
        DirectoryRow(R.string.book_import, R.drawable.request_check) {
            model.withSelection(book) { model.directory.openCheck() }
        }
    }
}
