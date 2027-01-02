// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retainRetainedValuesStoreRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

@Composable
internal fun InboxRoute(
    model: InboxModel,
    onEndSession: (() -> Unit)?,
    canPair: Boolean,
    modifier: Modifier = Modifier,
    directory: Boolean = false,
    tools: TransferSlots? = null,
    openRequests: (() -> Unit)? = null,
    openContacts: (() -> Unit)? = null,
    list: LazyListState = rememberLazyListState(),
) {
    val state by model.state.collectAsState()
    val book by model.book.collectAsState()
    InboxDialogs(state, model)
    val filter = remember(book) { DirectoryFilter() }
    if (model.hasDirectory && book == null) {
        LockedDirectory(state, model::unlock, directory, modifier)
        return
    }
    NewContactArrival(book, list)
    val kept = if (book == null) null else retainRetainedValuesStoreRegistry()
    val actions = SavedActions(canPair, tools, kept, openRequests)
    InboxScreen(
        state,
        book?.selected?.label ?: stringResource(R.string.inbox_contact_label),
        model.inboxActions(book, canPair, onEndSession).copy(contacts = openContacts),
        modifier,
        directory,
        model.hasDirectory,
        hasDevices = book?.devices?.isNotEmpty() == true,
        list = list,
        cancel = { headline -> book?.let { CancelRequest(model, it, state, headline) } },
        sections = book?.let { requestSections(model, it, state, actions) } ?: InboxSections(),
        detail = if (directory) book?.let { directoryDetail(model, it, actions, filter) } else null,
        saved = { split ->
            book?.let {
                if (directory) directoryItems(model, it, actions, filter, split)
                else requestNotifications(it, actions)
            }
        },
    )
}

@Composable
private fun InboxDialogs(state: InboxState, model: InboxModel) {
    state.incoming?.let { request ->
        val now = rememberMinuteNow(request.expiresAt)
        if (now >= request.expiresAt) {
            LaunchedEffect(request) { model.expireIncoming(request, now) }
        }
    }
    val target by model.revocation.collectAsState()
    target?.let { RevocationDialog(it, model) }
    val arrival by model.arrival.collectAsState()
    arrival?.let { ArrivalDialog(it, model) }
}

private fun directoryDetail(
    model: InboxModel,
    book: ContactBook,
    actions: SavedActions,
    filter: DirectoryFilter,
): LazyListScope.() -> Unit {
    val device = filter.detail(book)
    return {
        if (device != null) item { DirectoryCard(model, book, device, actions) }
        else item { InfoText(stringResource(R.string.directory_empty)) }
    }
}

/** A callback can outlive the row that displayed its contact. */
internal fun InboxModel.inboxActions(
    displayed: ContactBook?,
    canPair: Boolean,
    onEndSession: (() -> Unit)?,
): InboxActions =
    InboxActions(
        openIncoming = { withSelection(displayed) { openIncoming() } },
        sendRequestAgain = { withSelection(displayed) { send(SendKind.Request) } },
        sendAnswerAgain = { withSelection(displayed) { send(SendKind.Answer) } },
        sendContactCheck = { withSelection(displayed) { sendContactCheck() } },
        paste = { text -> withSelection(displayed) { paste(text) } },
        endSession = onEndSession,
        pair = if (canPair && (!hasDirectory || displayed != null)) ::startPairing else null,
        history = if (displayed == null) null else ({ journal() }),
    )

internal fun InboxModel.withSelection(
    displayed: ContactBook?,
    screen: RequestRoute = RequestRoute.Inbox,
    action: () -> Unit,
) {
    if (route.value == screen && book.value === displayed) action()
}
