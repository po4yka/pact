// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestRecord
import java.util.Date

@Composable
internal fun HistoryEntry(record: RequestRecord) {
    val direction = if (record.incoming) R.string.history_from else R.string.history_to
    val time = dateTimeFormat().format(Date.from(record.created))
    ListItem(
        modifier = Modifier.sensitiveData(),
        supportingContent = {
            Text(
                stringResource(
                    direction,
                    isolated(record.deviceName),
                    time,
                    record.deviceId,
                ) +
                    record.remote
                        ?.let {
                            "\n" + stringResource(R.string.remote_status, remoteMethodLabel(it))
                        }
                        .orEmpty(),
                Modifier.sensitiveData(),
            )
        },
    ) {
        HistoryTitle(record.kind, record.status)
    }
}

/** The name of the request type in the history and in the permissions of a pairing. */
internal val RequestKind.title: Int
    get() =
        when (this) {
            RequestKind.ContactCheck -> R.string.history_check
            RequestKind.ClaimConfirmation -> R.string.payment_title
            RequestKind.ActionApproval -> R.string.consent_family
            RequestKind.DeviceAdmission -> R.string.consent_admit
            RequestKind.DeviceRevocation -> R.string.consent_revoke
            RequestKind.DetailsConfirmation -> R.string.details_title
            RequestKind.PaymentOpinion -> R.string.opinion_title
        }

@Composable
internal fun HistoryTitle(kind: RequestKind, status: RecordStatus) {
    val label = kind.title
    Text(
        if (status == RecordStatus.Revoked && kind == RequestKind.ContactCheck)
            stringResource(R.string.history_revoked)
        else
            stringResource(
                R.string.history_status,
                stringResource(label),
                stringResource(status.label(kind)),
            ),
        Modifier.sensitiveData(),
    )
}

private fun RecordStatus.label(kind: RequestKind): Int =
    when (this) {
        RecordStatus.Pending -> R.string.history_pending
        RecordStatus.Reviewing -> R.string.history_reviewing
        RecordStatus.Approved ->
            if (kind == RequestKind.PaymentOpinion) R.string.history_no_objection
            else R.string.history_approved
        RecordStatus.Declined ->
            if (kind == RequestKind.PaymentOpinion) R.string.history_advised_against
            else R.string.history_declined
        RecordStatus.Cancelled -> R.string.history_cancelled
        RecordStatus.Expired -> R.string.history_expired
        RecordStatus.Revoked -> R.string.history_peer_revoked
        RecordStatus.Invalid -> R.string.history_invalid
    }
