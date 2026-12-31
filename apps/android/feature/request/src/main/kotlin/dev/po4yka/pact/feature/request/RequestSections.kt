// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact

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
            if (!open && contact != null && contact.effectiveAccess != ContactAccess.Paused) {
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

/**
 * The requests besides the immediate contact check. Each contact that is not paused has the 24-hour
 * contact check. A contact from a meeting also has the payment and approval requests. For the other
 * requests, the types that the core gives decide (ADR-053).
 */
private fun LazyListScope.otherRequests(
    model: InboxModel,
    book: ContactBook,
    contact: SavedContact,
) {
    val met = contact.remote == null && contact.access == ContactAccess.Ordinary
    val kinds = contact.requestKinds
    item { SectionTitle(stringResource(R.string.inbox_other)) }
    item {
        key(book) {
            ToolCard {
                DeferredCheckRow(model, book, contact)
                if (met || RequestKind.ClaimConfirmation in kinds) {
                    DirectoryRow(R.string.payment_title, R.drawable.symbol_payments) {
                        model.withSelection(book, action = model.drafts::payment)
                    }
                }
                OpenRequestRows(model, book, contact)
                if (met) {
                    DirectoryRow(R.string.consent_title, R.drawable.symbol_fact_check) {
                        model.withSelection(book, action = model.drafts::propose)
                    }
                }
            }
        }
    }
    if (contact.opensAt != null) {
        item { OpensAtNote(contact, Modifier.padding(horizontal = 16.dp)) }
    }
}

@Composable
private fun DeferredCheckRow(model: InboxModel, book: ContactBook, contact: SavedContact) {
    ConfirmAction(
        R.string.deferred_check,
        contact.label + "\n\n" + stringResource(R.string.deferred_limit),
        target = contact.label,
        icon = DesignR.drawable.symbol_schedule,
    ) {
        model.drafts.sendDeferredCheck(book)
    }
}

internal fun LazyListScope.contactItems(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    durable: Boolean,
    cancel: @Composable (headline: String) -> Unit,
) {
    if (!durable && !state.hasRequest) {
        item { InfoText(stringResource(R.string.inbox_empty)) }
    }
    requestCards(state, contactLabel, actions, cancel)
    if (!state.outgoing && state.incoming == null) {
        item { ContactCheck(actions.sendContactCheck) }
    }
}

@Composable
private fun ContactCheck(send: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(send, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.inbox_action_request))
        }
        Text(
            stringResource(R.string.inbox_contact_check_note),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

internal fun LazyListScope.noContact(actions: InboxActions, hasDevices: Boolean) {
    if (!hasDevices) {
        item { EmptyDirectory(actions.pair) }
        return
    }
    item { InfoText(stringResource(R.string.book_select)) }
    actions.contacts?.let { open -> item { OpenContacts(open) } }
}

@Composable
private fun OpenContacts(open: () -> Unit) {
    Button(open, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.loss_open))
    }
}

internal fun LazyListScope.receiveItems(
    canPaste: Boolean,
    paste: (String?) -> Unit,
    tools: (@Composable () -> Unit)?,
) {
    if (!canPaste && tools == null) return
    item { SectionTitle(stringResource(R.string.inbox_receive)) }
    if (canPaste) {
        item {
            val context = LocalContext.current
            OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                DirectoryRow(
                    R.string.inbox_action_paste,
                    DesignR.drawable.symbol_content_paste,
                    disclosure = false,
                ) {
                    paste(readClipboardText(context))
                }
            }
        }
    }
    if (tools != null) item(TransferPlace.Receive.name) { tools() }
}
