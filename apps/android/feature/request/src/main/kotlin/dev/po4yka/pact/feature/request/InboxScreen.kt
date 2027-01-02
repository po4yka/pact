// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.SinglePane
import dev.po4yka.pact.core.designsystem.paneWidths
import dev.po4yka.pact.core.designsystem.sensitiveData
import java.time.Instant

/**
 * The inbox of the Requests destination (ADR-038): the requests and answers of the paired device in
 * the order incoming, outgoing, answer, then the actions to send and to receive. Each request is a
 * card, and [cancel] is the action of the card that removes its request from this device. A saved
 * contact adds its [sections]. The bar does not collapse (docs/DESIGN.md §9.3), and the destination
 * has no badge (docs/DESIGN.md §5.1). Without a contact the screen shows [EmptyDirectory]. The last
 * action, "End session", shows only when [InboxActions.endSession] is set and the inbox holds a
 * contact or a request state. It asks for a confirmation first.
 */
@Composable
internal fun InboxScreen(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    modifier: Modifier = Modifier,
    directory: Boolean = false,
    durable: Boolean = false,
    hasDevices: Boolean = false,
    list: LazyListState = rememberLazyListState(),
    sections: InboxSections = InboxSections(),
    saved: LazyListScope.(Boolean) -> Unit = {},
    detail: (LazyListScope.() -> Unit)? = null,
    cancel: @Composable (headline: String) -> Unit = {},
) {
    ShowMessage(state, list)
    val receive: LazyListScope.() -> Unit = {
        if (state.hasContact) sections.others(this)
        receiveItems(state.canPaste(durable), actions.paste, sections.tools)
    }
    val cards: LazyListScope.() -> Unit = {
        if (state.hasContact) contactItems(state, contactLabel, actions, durable, cancel)
        else noContact(actions, hasDevices)
    }
    val tools: LazyListScope.() -> Unit = {
        sections.header(this)
        receive()
        saved(true)
    }
    InboxPanes(
        durable && hasDevices,
        list,
        primary = { split ->
            state.message?.let {
                item { MessageText(it, contactLabel, durable, state.opensAt) }
            }
            when {
                directory -> directorySelection(state, contactLabel)
                split -> cards()
                else -> {
                    sections.header(this)
                    cards()
                    receive()
                }
            }
            if (directory || !split) saved(split)
            if (!durable) endSessionAction(actions.endSession, state.holdsSession, false)
        },
        secondaryContent = if (directory) detail else tools,
        modifier = modifier,
    ) {
        InboxBar(state.historyCount, actions, directory, durable)
    }
}

@Composable
private fun InboxPanes(
    canSplit: Boolean,
    list: LazyListState,
    primary: LazyListScope.(Boolean) -> Unit,
    secondaryContent: (LazyListScope.() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val secondary = rememberLazyListState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val fold = PactTheme.contentFold
        val panes = if (canSplit && secondaryContent != null) paneWidths(maxWidth, fold) else null
        val listModifier =
            if (panes == null) Modifier.fillMaxSize()
            else Modifier.width(panes.list).fillMaxHeight()
        SinglePane(fold = if (panes == null) fold else null) {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = content,
            ) { padding ->
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(
                        listModifier,
                        list,
                        contentPadding = padding,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        primary(panes != null)
                    }
                    if (panes != null) {
                        VerticalDivider(thickness = panes.gap)
                        LazyColumn(
                            Modifier.weight(1f).fillMaxHeight(),
                            secondary,
                            contentPadding = padding,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            secondaryContent?.invoke(this)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxBar(
    historyCount: Int?,
    actions: InboxActions,
    directory: Boolean,
    durable: Boolean,
) {
    TopAppBar(
        actions = {
            if (directory && actions.history != null) HistoryButton(actions.history, historyCount)
            if (durable && actions.endSession != null) {
                EndSessionAction(actions.endSession, durable)
            }
        },
        title = {
            Text(stringResource(if (directory) R.string.book_title else R.string.inbox_title))
        },
    )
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

private val InboxState.holdsSession: Boolean
    get() = hasContact || hasRequest

internal val InboxState.hasRequest: Boolean
    get() = incoming != null || outgoing || answer

/** A saved session finds the contact of a pasted item, thus it needs no selected contact. */
private fun InboxState.canPaste(durable: Boolean): Boolean =
    if (hasContact) !durable || incoming == null else durable

@Composable
internal fun InfoText(text: String) {
    Text(
        text,
        Modifier.sensitiveData().padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
internal fun MessageText(
    message: InboxMessage,
    contactLabel: String,
    durable: Boolean,
    opensAt: Instant? = null,
) {
    Text(
        messageText(message, contactLabel, durable, opensAt),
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
