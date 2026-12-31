// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import java.time.Instant
import java.util.Date

@Composable
@ReadOnlyComposable
internal fun messageText(
    message: InboxMessage,
    contactLabel: String,
    durable: Boolean,
    opensAt: Instant? = null,
): String =
    when (message) {
        InboxMessage.NotOpen ->
            opensAt?.let {
                stringResource(R.string.request_not_open, dateTimeFormat().format(Date.from(it)))
            } ?: stringResource(R.string.request_not_open_title)
        InboxMessage.NotSendable -> stringResource(R.string.book_not_sendable)
        InboxMessage.RotationPending -> stringResource(R.string.book_rotation_pending)
        InboxMessage.ContactPaused -> stringResource(R.string.contact_paused)
        InboxMessage.Expired -> stringResource(R.string.inbox_expired)
        InboxMessage.PairingInterrupted -> stringResource(R.string.pairing_paused)
        InboxMessage.RecoveryKeyLost -> stringResource(R.string.book_key_lost)
        InboxMessage.Restored -> stringResource(R.string.archive_restored)
        InboxMessage.Locked -> stringResource(R.string.book_locked_confirm)
        InboxMessage.PromptCancelled -> stringResource(R.string.failure_cancelled)
        InboxMessage.StorageFailed -> stringResource(R.string.book_failed)
        InboxMessage.Revoked -> stringResource(R.string.book_revoked)
        InboxMessage.Removed -> stringResource(R.string.book_removed)
        InboxMessage.RevocationFailed -> stringResource(R.string.book_invalid)
        InboxMessage.NotRevocation -> stringResource(R.string.check_not_code)
        InboxMessage.RevocationUnverified -> stringResource(R.string.check_unverified)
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
