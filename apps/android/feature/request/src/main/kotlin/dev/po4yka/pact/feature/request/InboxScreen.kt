// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.sensitiveData

/**
 * The inbox of the Requests destination (ADR-038): the requests and answers of the paired device in
 * the order incoming, outgoing, answer, and the two actions. Each one is a card, and [cancel] is
 * the action of the card that removes its request from this device. The bar does not collapse
 * (docs/DESIGN.md §9.3), and the destination has no badge (docs/DESIGN.md §5.1). Without a contact
 * the screen shows [EmptyDirectory]. The last action, "End session", shows only when
 * [InboxActions.endSession] is set and the inbox holds a contact or a request state. It asks for a
 * confirmation first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    modifier: Modifier = Modifier,
    directory: Boolean = false,
    durable: Boolean = false,
    hasDevices: Boolean = false,
    list: LazyListState = rememberLazyListState(),
    cancel: @Composable (headline: String) -> Unit = {},
    saved: LazyListScope.() -> Unit = {},
) {
    val context = LocalContext.current
    ShowMessage(state, list)
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                actions = {
                    if (directory && actions.history != null) {
                        HistoryButton(actions.history, state.historyCount)
                    }
                    if (durable && actions.endSession != null) {
                        EndSessionAction(actions.endSession, durable)
                    }
                },
                title = {
                    Text(
                        stringResource(
                            if (directory) R.string.book_title else R.string.inbox_title,
                        ),
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            list,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.message?.let { item { MessageText(it, contactLabel, durable) } }
            when {
                directory -> directorySelection(state, contactLabel)
                !state.hasContact -> noContact(actions, hasDevices)
                else -> {
                    inboxRows(state, contactLabel, actions, durable, cancel)
                    item {
                        Actions(state, actions, durable) {
                            actions.paste(readClipboardText(context))
                        }
                    }
                }
            }
            saved()
            if (!durable) endSessionAction(actions.endSession, state.holdsSession, false)
        }
    }
}

/**
 * The message is the first item. An action at the end of a long list must not hide its result, also
 * when it gives the same message again. A return to the list does not scroll to an old message.
 */
@Composable
internal fun ShowMessage(state: InboxState, list: LazyListState) {
    val current = state.message?.let { it to state.action }
    var shown by retain { mutableStateOf<Pair<InboxMessage, Int>?>(null) }
    LaunchedEffect(current) {
        val isNew = current != null && current != shown
        shown = current
        if (isNew) list.animateScrollToItem(0)
    }
}

@Composable
private fun HistoryButton(open: () -> Unit, count: Int?) {
    IconButton(open) {
        Icon(painterResource(DesignR.drawable.symbol_history), historyTitle(count))
    }
}

private fun LazyListScope.directorySelection(state: InboxState, contactLabel: String) {
    if (state.hasContact) item { InfoText(stringResource(R.string.book_continue, contactLabel)) }
}

private fun LazyListScope.noContact(actions: InboxActions, hasDevices: Boolean) {
    if (!hasDevices) {
        item { EmptyDirectory(actions.pair) }
        return
    }
    item { InfoText(stringResource(R.string.book_select)) }
    actions.pair?.let { pair -> item { PairAction(pair) } }
}

private fun LazyListScope.inboxRows(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    durable: Boolean,
    cancel: @Composable (headline: String) -> Unit,
) {
    if (durable) item { InfoText(contactLabel) }
    if (state.incoming == null && !state.outgoing && !state.answer) {
        item { InfoText(stringResource(R.string.inbox_empty)) }
    }
    requestCards(state, contactLabel, actions, cancel)
}

private val InboxState.holdsSession: Boolean
    get() = hasContact || incoming != null || outgoing || answer

@Composable
private fun Actions(state: InboxState, actions: InboxActions, durable: Boolean, paste: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.outgoing && state.incoming == null) {
            Button(actions.sendContactCheck, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.inbox_action_request))
            }
            Text(
                stringResource(R.string.inbox_contact_check_note),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!durable || state.incoming == null)
            OutlinedButton(paste, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.inbox_action_paste))
            }
    }
}

@Composable
private fun PairAction(pair: () -> Unit) {
    Button(pair, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.pairing_start_title))
    }
}

@Composable
private fun InfoText(text: String) {
    Text(
        text,
        Modifier.sensitiveData().padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
internal fun MessageText(message: InboxMessage, contactLabel: String, durable: Boolean) {
    Text(
        messageText(message, contactLabel, durable),
        Modifier.sensitiveData().padding(horizontal = 16.dp, vertical = 8.dp).semantics {
            liveRegion = LiveRegionMode.Polite
        },
        style = MaterialTheme.typography.bodyLarge,
    )
}

/**
 * The text of the primary clip, or null when it has no text or the text is too long. The call reads
 * the clipboard, so it runs only on a user tap. It reads the text of the first item only: it does
 * not resolve a content URI, and it does not copy a text over [CapsuleText.MAX_LENGTH].
 */
internal fun readClipboardText(context: Context): String? {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
    return CapsuleText.bounded(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text)
}
