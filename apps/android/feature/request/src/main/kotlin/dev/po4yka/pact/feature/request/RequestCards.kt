// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestTerms

/**
 * The open request of the contact, the request of this device and the answer to send. Each one is a
 * card below a title that says who must act. [cancel] removes the open request from this device.
 */
internal fun LazyListScope.requestCards(
    state: InboxState,
    contactLabel: String,
    actions: InboxActions,
    cancel: @Composable (headline: String) -> Unit,
) {
    state.incoming?.let { incoming ->
        item { SectionTitle(stringResource(R.string.inbox_waiting_for_you)) }
        item {
            IncomingCard(incoming, contactLabel, actions.openIncoming) {
                if (!state.outgoing) cancel(it)
            }
        }
    }
    if (state.outgoing) item { OutgoingCard(state, contactLabel, actions.sendRequestAgain, cancel) }
    if (state.answer) {
        item { SectionTitle(stringResource(R.string.inbox_ready)) }
        item {
            val headline = stringResource(R.string.inbox_answer, contactLabel)
            RequestCard(R.drawable.request_answered, headline, deadline = null) {
                SendAgain(R.string.inbox_resend_answer, headline, actions.sendAnswerAgain)
            }
        }
    }
}

@Composable
private fun IncomingCard(
    incoming: PreparedRequest,
    contactLabel: String,
    open: () -> Unit,
    cancel: @Composable (headline: String) -> Unit,
) {
    val now = rememberMinuteNow(incoming.expiresAt)
    val headline = stringResource(incoming.terms.receivedTitle, contactLabel)
    RequestCard(
        R.drawable.request_received,
        headline,
        deadlineText(incoming.freshness, incoming.expiresAt, now),
    ) {
        Button(open, Modifier.fillMaxWidth().sensitiveData()) {
            ActionText(R.string.inbox_review_request, headline)
        }
        cancel(headline)
    }
}

/** After the deadline, only the removal of the request stays. */
@Composable
private fun OutgoingCard(
    state: InboxState,
    contactLabel: String,
    send: () -> Unit,
    cancel: @Composable (headline: String) -> Unit,
) {
    val deadline = state.outgoingDeadline
    val now = deadline?.let { rememberMinuteNow(it.at) }
    val open = deadline == null || now == null || now.isBefore(deadline.at)
    val headline = stringResource(state.outgoingKind.sentTitle, contactLabel)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (open) SectionTitle(stringResource(R.string.inbox_waiting_for_them))
        RequestCard(
            R.drawable.request_sent,
            headline,
            if (deadline == null || now == null) null
            else deadlineText(deadline.freshness, deadline.at, now),
        ) {
            if (open) {
                Text(
                    stringResource(R.string.inbox_outgoing_waiting),
                    Modifier.sensitiveData(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!state.receiveOnly) SendAgain(R.string.inbox_resend_request, headline, send)
            }
            cancel(headline)
        }
    }
}

/**
 * [direction] shows who sent the item. It does not show a delivery, because Pact cannot know it.
 */
@Composable
private fun RequestCard(
    @DrawableRes direction: Int,
    headline: String,
    deadline: String?,
    content: @Composable () -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (LocalDensity.current.fontScale <= LARGE_TEXT) DirectionTile(direction)
                Column(
                    Modifier.heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {}
                        .sensitiveData(),
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    Text(
                        headline,
                        Modifier.sensitiveData(),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    deadline?.let { DeadlineLine(it) }
                }
            }
            content()
        }
    }
}

@Composable
private fun DirectionTile(@DrawableRes direction: Int) {
    Box(
        Modifier.size(48.dp)
            .background(
                MaterialTheme.colorScheme.surfaceContainerHighest,
                MaterialTheme.shapes.small,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(direction), contentDescription = null)
    }
}

@Composable
private fun DeadlineLine(text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(DesignR.drawable.symbol_schedule),
            contentDescription = null,
            Modifier.size(16.dp),
        )
        Text(text, Modifier.sensitiveData(), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SendAgain(@StringRes action: Int, headline: String, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().sensitiveData()) {
        ActionText(action, headline)
    }
}

/** TalkBack reads the action and its request, because the inbox can have more than one card. */
@Composable
private fun ActionText(@StringRes action: Int, headline: String) {
    val label = stringResource(action)
    Text(
        label,
        Modifier.clearAndSetSemantics {
            isSensitiveData = true
            contentDescription = "$label. $headline"
        },
    )
}

private val RequestTerms.receivedTitle: Int
    @StringRes
    get() =
        when (this) {
            RequestTerms.ContactCheck -> R.string.inbox_incoming
            is RequestTerms.ClaimConfirmation -> R.string.inbox_payment_from
            is RequestTerms.DetailsConfirmation -> R.string.details_from
            is RequestTerms.PaymentOpinion -> R.string.opinion_from
            is Consent.Family -> R.string.consent_family_from
            is Consent.Device ->
                when (change) {
                    DeviceChange.Admission -> R.string.consent_admit_from
                    DeviceChange.Revocation -> R.string.consent_revoke_from
                }
        }

private val RequestKind?.sentTitle: Int
    @StringRes
    get() =
        when (this) {
            RequestKind.ContactCheck -> R.string.inbox_outgoing
            RequestKind.ClaimConfirmation -> R.string.inbox_payment_to
            RequestKind.ActionApproval -> R.string.consent_family_to
            RequestKind.DeviceAdmission -> R.string.consent_admit_to
            RequestKind.DeviceRevocation -> R.string.consent_revoke_to
            RequestKind.DetailsConfirmation -> R.string.details_for
            RequestKind.PaymentOpinion -> R.string.opinion_for
            null -> R.string.inbox_request_to
        }
