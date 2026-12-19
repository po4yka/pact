// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestTerms

/** The test tag of the disclosure symbol at the end of the incoming row. */
internal const val INBOX_DISCLOSURE_TAG: String = "inbox.incoming.disclosure"

/**
 * The inbox of the Requests destination (ADR-038): the requests and answers of the paired device in
 * the order incoming, outgoing, answer, and the two actions. The incoming row opens the review. It
 * ends with a disclosure symbol, as the rows of the other destinations that open a screen. The bar
 * does not collapse (docs/DESIGN.md §9.3), and the destination has no badge (docs/DESIGN.md §5.1).
 * Without a contact the screen shows one sentence and no action. The last action, "End session",
 * shows only when [InboxActions.endSession] is set and the inbox holds a contact or a request
 * state. It asks for a confirmation first.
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
    unlocked: Boolean = false,
    hasDevices: Boolean = false,
    saved: LazyListScope.() -> Unit = {},
) {
    val context = LocalContext.current
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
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
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.message?.let { item { MessageText(it, contactLabel) } }
            if (directory) {
                if (state.hasContact)
                    item { InfoText(stringResource(R.string.book_continue, contactLabel)) }
            } else if (!state.hasContact) {
                if (!durable || unlocked)
                    item {
                        InfoText(
                            stringResource(
                                if (hasDevices) R.string.book_select else R.string.inbox_no_contact,
                            ),
                        )
                    }
                actions.pair?.let { pair -> item { PairAction(pair) } }
            } else {
                if (durable) item { InfoText(contactLabel) }
                inboxRows(state, contactLabel, actions, durable)
                item {
                    Actions(state, actions, durable) { actions.paste(readClipboardText(context)) }
                }
            }
            saved()
            val endSession = actions.endSession
            if (endSession != null && (unlocked || state.holdsSession)) {
                item { EndSessionAction(endSession, durable) }
            }
        }
    }
}

private fun LazyListScope.inboxRows(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    durable: Boolean,
) {
    val incoming = state.incoming
    if (incoming == null && !state.outgoing && !state.answer) {
        item { InfoText(stringResource(R.string.inbox_empty)) }
    }
    if (incoming != null) {
        item { IncomingRow(incoming, contactLabel, actions.openIncoming) }
    }
    if (state.outgoing) {
        item {
            val outgoing =
                stringResource(
                    if (durable) R.string.inbox_request_to else R.string.inbox_outgoing,
                    contactLabel,
                )
            ListItem(
                supportingContent = {
                    SendAgain(R.string.inbox_outgoing_waiting, outgoing, actions.sendRequestAgain)
                },
            ) {
                Text(outgoing)
            }
        }
    }
    if (state.answer) {
        item {
            val answer = stringResource(R.string.inbox_answer, contactLabel)
            ListItem(supportingContent = { SendAgain(null, answer, actions.sendAnswerAgain) }) {
                Text(answer)
            }
        }
    }
}

@Composable
private fun IncomingRow(incoming: PreparedRequest, contactLabel: String, onClick: () -> Unit) {
    val now = rememberMinuteNow(incoming.expiresAt)
    ListItem(
        supportingContent = {
            Text(deadlineText(incoming.freshness, incoming.expiresAt, now))
        },
        trailingContent = {
            Icon(
                painterResource(R.drawable.request_disclosure),
                contentDescription = null,
                modifier = Modifier.testTag(INBOX_DISCLOSURE_TAG),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        modifier =
            Modifier.clickable(
                onClickLabel = stringResource(R.string.inbox_review_request),
                onClick = onClick,
            ),
    ) {
        Text(
            stringResource(
                if (incoming.terms is RequestTerms.ClaimConfirmation) R.string.inbox_payment_from
                else R.string.inbox_incoming,
                contactLabel,
            ),
        )
    }
}

private val InboxState.holdsSession: Boolean
    get() = hasContact || incoming != null || outgoing || answer

@Composable
private fun EndSessionAction(endSession: () -> Unit, durable: Boolean) {
    var confirming by remember { mutableStateOf(false) }
    TextButton({ confirming = true }, Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.inbox_end_session))
    }
    if (confirming) {
        EndSessionDialog(
            durable = durable,
            confirm = {
                confirming = false
                endSession()
            },
            cancel = { confirming = false },
        )
    }
}

/** The confirmation of the "End session" action: [confirm] ends the session, [cancel] keeps it. */
@Composable
internal fun EndSessionDialog(confirm: () -> Unit, cancel: () -> Unit, durable: Boolean = false) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.inbox_end_session_title)) },
        text = {
            Text(
                stringResource(
                    if (durable) R.string.book_close_session else R.string.inbox_end_session_text,
                ),
            )
        },
        confirmButton = {
            TextButton(confirm) { Text(stringResource(R.string.inbox_end_session)) }
        },
        dismissButton = { TextButton(cancel) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}

@Composable
private fun SendAgain(status: Int?, headline: String, onClick: () -> Unit) {
    val label = stringResource(R.string.inbox_send_again)
    Column {
        if (status != null) Text(stringResource(status))
        TextButton(onClick) {
            Text(label, Modifier.clearAndSetSemantics { contentDescription = "$label. $headline" })
        }
    }
}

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
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun MessageText(message: InboxMessage, contactLabel: String) {
    val text =
        when (message) {
            InboxMessage.NotSendable -> stringResource(R.string.book_not_sendable)
            InboxMessage.Locked -> stringResource(R.string.book_locked)
            InboxMessage.StorageFailed -> stringResource(R.string.book_failed)
            InboxMessage.Revoked -> stringResource(R.string.book_revoked)
            InboxMessage.RevocationFailed -> stringResource(R.string.book_invalid)
            InboxMessage.Cancelled -> stringResource(R.string.book_cancelled)
            InboxMessage.HistoryCleared -> stringResource(R.string.history_cleared)
            InboxMessage.NothingUsable -> stringResource(R.string.inbox_paste_nothing)
            InboxMessage.CouldNotOpen -> stringResource(R.string.inbox_paste_rejected, contactLabel)
            InboxMessage.RequestFailed ->
                stringResource(R.string.inbox_request_failed, contactLabel)
        }
    Text(
        text,
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics {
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
