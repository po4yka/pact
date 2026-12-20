// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.VaultCapacity
import dev.po4yka.pact.core.ffi.VaultContact
import dev.po4yka.pact.core.ffi.VaultRecord
import dev.po4yka.pact.core.ffi.VaultStatus
import java.text.DateFormat
import java.time.Instant
import java.util.Date

@Composable
internal fun JournalSettings(
    status: VaultStatus,
    operation: VaultOperation?,
    completed: VaultOperation?,
    actions: VaultActions,
) {
    val contacts = status.journal
    val capacity = status.journalCapacity
    var selected by remember(status) { mutableStateOf<VaultContact?>(null) }
    Column(
        Modifier.padding(20.dp).sensitiveData(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.journal_local))
        val contact = selected
        when {
            contacts == null -> {
                Text(stringResource(R.string.journal_previous))
                ConfirmChange(status, operation, true, actions.prepare)
            }
            capacity == null -> Text(stringResource(R.string.journal_unavailable))
            contact != null -> {
                TextButton(onClick = { selected = null }) {
                    Text(stringResource(R.string.journal_all))
                }
                ContactDetail(contact)
            }
            else -> {
                Capacity(capacity)
                if (completed == VaultOperation.CLEAN_JOURNAL)
                    Text(stringResource(R.string.journal_cleaned))
                if (capacity.removableBytes > 0u)
                    ConfirmChange(status, operation, false, actions.clean)
                if (contacts.isEmpty()) Text(stringResource(R.string.journal_empty))
                contacts.forEachIndexed { index, item ->
                    TextButton(onClick = { selected = item }, enabled = operation == null) {
                        Text(
                            stringResource(
                                R.string.journal_contact,
                                index + 1,
                                item.label,
                                stringResource(item.access.label()),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Capacity(capacity: VaultCapacity) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.journal_current))
        if (capacity.nearLimit) {
            Text(
                stringResource(R.string.journal_near_limit),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Text(
            stringResource(
                R.string.journal_count,
                capacity.events.toString(),
                capacity.eventLimit.toString(),
                capacity.reservedEvents.toString(),
            ),
        )
        Text(
            stringResource(
                R.string.journal_size,
                capacity.bytes.toString(),
                capacity.byteLimit.toString(),
                capacity.reservedBytes.toString(),
            ),
        )
        Text(
            stringResource(
                R.string.journal_retention,
                capacity.retentionDays.toString(),
                capacity.removableBytes.toString(),
            ),
        )
    }
}

@Composable
private fun ConfirmChange(
    status: VaultStatus,
    operation: VaultOperation?,
    prepare: Boolean,
    commit: () -> Unit,
) {
    var confirming by remember(status, operation) { mutableStateOf(false) }
    if (confirming) {
        Text(
            stringResource(
                if (prepare) R.string.journal_warning else R.string.journal_remove_warning,
            ),
        )
        Button(
            onClick = {
                confirming = false
                commit()
            },
        ) {
            Text(stringResource(if (prepare) R.string.journal_upgrade else R.string.journal_remove))
        }
        TextButton(onClick = { confirming = false }) {
            Text(stringResource(R.string.journal_cancel))
        }
    } else {
        TextButton(onClick = { confirming = true }, enabled = operation == null) {
            VaultActionLabel(
                operation != null,
                R.string.journal_busy,
                if (prepare) R.string.journal_start else R.string.journal_clean,
            )
        }
    }
}

@Composable
private fun ContactDetail(contact: VaultContact) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            contact.label,
            Modifier.semantics { heading() }.sensitiveData(),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(R.string.journal_access, stringResource(contact.access.label())))
        Text(stringResource(R.string.journal_history), Modifier.semantics { heading() })
        contact.trustHistory.forEachIndexed { index, access ->
            Text(stringResource(R.string.journal_item, index + 1, stringResource(access.label())))
        }
        Text(stringResource(R.string.journal_operations), Modifier.semantics { heading() })
        if (contact.operations.isEmpty()) Text(stringResource(R.string.journal_no_operations))
        contact.operations.forEachIndexed { index, record ->
            var expanded by remember(record) { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }) {
                Text(
                    stringResource(
                        R.string.journal_item,
                        index + 1,
                        stringResource(record.phase.label()),
                    ),
                )
            }
            if (expanded) RecordDetail(record)
        }
    }
}

@Composable
private fun RecordDetail(record: VaultRecord) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(if (record.incoming) R.string.journal_in else R.string.journal_out))
        val deadline = runCatching {
            DateFormat.getDateTimeInstance()
                .format(Date.from(Instant.ofEpochSecond(record.deadline.toLong())))
        }
            .getOrNull()
            ?.takeIf { record.deadline <= Long.MAX_VALUE.toULong() }
        Text(
            stringResource(
                R.string.journal_deadline,
                deadline ?: stringResource(R.string.journal_date_unknown),
            ),
        )
        Text(stringResource(record.nextAction.label()))
        if (record.bodiesRemoved) Text(stringResource(R.string.journal_removed))
    }
}

private fun VaultContact.Access.label(): Int =
    when (this) {
        VaultContact.Access.Active -> R.string.journal_active
        VaultContact.Access.Suspended -> R.string.journal_suspended
        VaultContact.Access.Revoked -> R.string.journal_revoked
    }

private fun VaultRecord.Phase.label(): Int =
    when (this) {
        VaultRecord.Phase.AwaitingReview -> R.string.journal_review
        VaultRecord.Phase.AwaitingReply -> R.string.journal_pending
        VaultRecord.Phase.Approved -> R.string.journal_approved
        VaultRecord.Phase.Declined -> R.string.journal_declined
        VaultRecord.Phase.Cancelled -> R.string.journal_cancelled
        VaultRecord.Phase.Expired -> R.string.journal_expired
        VaultRecord.Phase.Invalidated -> R.string.journal_invalidated
    }

private fun VaultRecord.NextAction.label(): Int =
    when (this) {
        VaultRecord.NextAction.Review -> R.string.journal_check
        VaultRecord.NextAction.WaitForReply -> R.string.journal_wait
        VaultRecord.NextAction.RetryDelivery -> R.string.journal_retry
        VaultRecord.NextAction.Inspect -> R.string.journal_inspect
        VaultRecord.NextAction.None -> R.string.journal_none
        VaultRecord.NextAction.ReopenVault -> R.string.journal_reopen
        VaultRecord.NextAction.ResolveTrust -> R.string.journal_resolve
    }
