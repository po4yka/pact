// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.sensitiveData

@Composable
internal fun OutgoingRow(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    durable: Boolean,
) {
    val outgoing =
        stringResource(
            if (durable) R.string.inbox_request_to else R.string.inbox_outgoing,
            contactLabel,
        )
    val deadline = state.outgoingDeadline
    val now = deadline?.let { rememberMinuteNow(it.at) }
    ListItem(
        modifier = Modifier.sensitiveData(),
        supportingContent = {
            Column {
                if (deadline != null && now != null) {
                    Text(
                        deadlineText(deadline.freshness, deadline.at, now),
                        Modifier.sensitiveData(),
                    )
                }
                if (deadline == null || now == null || now.isBefore(deadline.at)) {
                    if (state.receiveOnly) Text(stringResource(R.string.inbox_outgoing_waiting))
                    else
                        SendAgain(
                            R.string.inbox_outgoing_waiting,
                            R.string.inbox_resend_request,
                            outgoing,
                            actions.sendRequestAgain,
                        )
                }
            }
        },
    ) {
        Text(outgoing, Modifier.sensitiveData())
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
