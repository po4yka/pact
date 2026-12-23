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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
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
    list: LazyListState = rememberLazyListState(),
    saved: LazyListScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val current = state.message?.let { it to state.action }
    var shown by retain { mutableStateOf<Pair<InboxMessage, Int>?>(null) }
    LaunchedEffect(current) {
        if (current != null && current != shown) list.scrollToItem(0)
        shown = current
    }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                actions = {
                    if (durable && unlocked && actions.endSession != null) {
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
                !state.hasContact -> noContact(actions, !durable || unlocked, hasDevices)
                else -> {
                    inboxRows(state, contactLabel, actions, durable)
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

private fun LazyListScope.directorySelection(state: InboxState, contactLabel: String) {
    if (state.hasContact) item { InfoText(stringResource(R.string.book_continue, contactLabel)) }
}

private fun LazyListScope.noContact(actions: InboxActions, showHint: Boolean, hasDevices: Boolean) {
    if (showHint) {
        val hint = if (hasDevices) R.string.book_select else R.string.inbox_no_contact
        item { InfoText(stringResource(hint)) }
    }
    actions.pair?.let { pair -> item { PairAction(pair) } }
}

private fun LazyListScope.inboxRows(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    durable: Boolean,
) {
    if (durable) item { InfoText(contactLabel) }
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
                modifier = Modifier.sensitiveData(),
                supportingContent = {
                    if (state.receiveOnly) Text(stringResource(R.string.inbox_outgoing_waiting))
                    else
                        SendAgain(
                            R.string.inbox_outgoing_waiting,
                            R.string.inbox_resend_request,
                            outgoing,
                            actions.sendRequestAgain,
                        )
                },
            ) {
                Text(outgoing, Modifier.sensitiveData())
            }
        }
    }
    if (state.answer) {
        item {
            val answer = stringResource(R.string.inbox_answer, contactLabel)
            ListItem(
                modifier = Modifier.sensitiveData(),
                supportingContent = {
                    SendAgain(null, R.string.inbox_resend_answer, answer, actions.sendAnswerAgain)
                },
            ) {
                Text(answer, Modifier.sensitiveData())
            }
        }
    }
}

@Composable
private fun IncomingRow(incoming: PreparedRequest, contactLabel: String, onClick: () -> Unit) {
    val now = rememberMinuteNow(incoming.expiresAt)
    ListItem(
        supportingContent = {
            Text(
                deadlineText(incoming.freshness, incoming.expiresAt, now),
                Modifier.sensitiveData(),
            )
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
            Modifier.sensitiveData()
                .clickable(
                    onClickLabel = stringResource(R.string.inbox_review_request),
                    onClick = onClick,
                ),
    ) {
        Text(
            stringResource(
                when (val terms = incoming.terms) {
                    RequestTerms.ContactCheck -> R.string.inbox_incoming
                    is RequestTerms.ClaimConfirmation -> R.string.inbox_payment_from
                    is Consent.Family -> R.string.consent_family_from
                    is Consent.Device ->
                        when (terms.change) {
                            DeviceChange.Admission -> R.string.consent_admit_from
                            DeviceChange.Revocation -> R.string.consent_revoke_from
                        }
                },
                contactLabel,
            ),
            Modifier.sensitiveData(),
        )
    }
}

private val InboxState.holdsSession: Boolean
    get() = hasContact || incoming != null || outgoing || answer

@Composable
private fun SendAgain(status: Int?, action: Int, headline: String, onClick: () -> Unit) {
    val label = stringResource(action)
    Column {
        if (status != null) Text(stringResource(status), Modifier.sensitiveData())
        TextButton(onClick, Modifier.sensitiveData()) {
            Text(
                label,
                Modifier.clearAndSetSemantics {
                    isSensitiveData = true
                    contentDescription = "$label. $headline"
                },
            )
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
        Modifier.sensitiveData().padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun MessageText(message: InboxMessage, contactLabel: String, durable: Boolean) {
    val text =
        when (message) {
            InboxMessage.NotSendable -> stringResource(R.string.book_not_sendable)
            InboxMessage.RotationPending -> stringResource(R.string.book_rotation_pending)
            InboxMessage.Restored -> stringResource(R.string.archive_restored)
            InboxMessage.Locked -> stringResource(R.string.book_locked)
            InboxMessage.PromptCancelled -> stringResource(R.string.failure_cancelled)
            InboxMessage.StorageFailed -> stringResource(R.string.book_failed)
            InboxMessage.Revoked -> stringResource(R.string.book_revoked)
            InboxMessage.RevocationFailed -> stringResource(R.string.book_invalid)
            InboxMessage.Cancelled -> stringResource(R.string.book_cancelled)
            InboxMessage.HistoryCleared -> stringResource(R.string.history_cleared)
            InboxMessage.NothingUsable -> stringResource(R.string.inbox_paste_nothing)
            InboxMessage.CouldNotOpen ->
                if (durable) stringResource(R.string.book_paste_rejected)
                else stringResource(R.string.inbox_paste_rejected, contactLabel)
            InboxMessage.RequestFailed ->
                if (durable) stringResource(R.string.book_request_failed)
                else stringResource(R.string.inbox_request_failed, contactLabel)
        }
    Text(
        text,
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
