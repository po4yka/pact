// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.ProtectDialogWindow
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.designsystem.textLocale
import dev.po4yka.pact.core.ffi.VaultCapacity
import dev.po4yka.pact.core.ffi.VaultContact
import dev.po4yka.pact.core.ffi.VaultRecord
import dev.po4yka.pact.core.ffi.VaultStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class JournalPosition {
    var selected by mutableStateOf<VaultContact?>(null)
    val contacts = LazyListState()
    var records = LazyListState()
    val expanded = mutableStateSetOf<Int>()

    fun open(contact: VaultContact?) {
        selected = contact
        records = LazyListState()
        expanded.clear()
    }
}

@Composable
internal fun JournalSettings(
    status: VaultStatus,
    operation: VaultOperation?,
    completed: VaultOperation?,
    actions: VaultActions,
    position: JournalPosition = remember(status) { JournalPosition() },
) {
    val contacts = status.journal
    val capacity = status.journalCapacity
    val contact = position.selected
    LazyColumn(
        Modifier.sensitiveData(),
        state = if (contact == null) position.contacts else position.records,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.journal_local)) }
        when {
            contacts == null -> {
                item { Text(stringResource(R.string.journal_previous)) }
                item { ConfirmChange(status, operation, true, actions.prepare) }
            }
            capacity == null -> item { Text(stringResource(R.string.journal_unavailable)) }
            contact != null -> {
                item {
                    TextButton(onClick = { position.open(null) }) {
                        Text(stringResource(R.string.journal_all))
                    }
                }
                contactDetail(contact, position.expanded)
            }
            else -> {
                item { Capacity(capacity) }
                if (completed == VaultOperation.CLEAN_JOURNAL)
                    item { Text(stringResource(R.string.journal_cleaned)) }
                if (capacity.removableBytes > 0u)
                    item { ConfirmChange(status, operation, false, actions.clean) }
                if (contacts.isEmpty()) item { Text(stringResource(R.string.journal_empty)) }
                itemsIndexed(contacts) { index, item ->
                    TextButton(
                        onClick = { position.open(item) },
                        enabled = operation == null,
                        modifier = Modifier.sensitiveData(),
                    ) {
                        Text(
                            stringResource(
                                R.string.journal_contact,
                                index + 1,
                                isolated(item.label),
                                stringResource(item.access.label()),
                            ),
                            Modifier.sensitiveData(),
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
                Modifier.sensitiveData(),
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
            Modifier.sensitiveData(),
        )
        Text(
            stringResource(
                R.string.journal_size,
                capacity.bytes.toString(),
                capacity.byteLimit.toString(),
                capacity.reservedBytes.toString(),
            ),
            Modifier.sensitiveData(),
        )
        Text(
            stringResource(
                R.string.journal_retention,
                capacity.retentionDays.toString(),
                capacity.removableBytes.toString(),
            ),
            Modifier.sensitiveData(),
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
    TextButton(onClick = { confirming = true }, enabled = operation == null) {
        VaultActionLabel(
            operation != null,
            R.string.journal_busy,
            if (prepare) R.string.journal_start else R.string.journal_clean,
        )
    }
    if (!confirming) return
    val label = if (prepare) R.string.journal_upgrade else R.string.journal_remove
    PaneAlertDialog(
        onDismissRequest = { confirming = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(label)) },
        text = {
            val warning = if (prepare) R.string.journal_warning else R.string.journal_remove_warning
            Text(stringResource(warning), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            ProtectDialogWindow()
            Button(
                onClick = {
                    confirming = false
                    commit()
                },
            ) {
                Text(stringResource(label))
            }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) {
                Text(stringResource(R.string.journal_cancel))
            }
        },
    )
}

internal fun LazyListScope.contactDetail(contact: VaultContact, expanded: MutableSet<Int>) {
    item {
        Text(
            contact.label,
            Modifier.semantics { heading() }.sensitiveData(),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    item {
        Text(
            stringResource(R.string.journal_access, stringResource(contact.access.label())),
            Modifier.sensitiveData(),
        )
    }
    item { Text(stringResource(R.string.journal_history), Modifier.semantics { heading() }) }
    itemsIndexed(contact.trustHistory) { index, access ->
        Text(
            stringResource(R.string.journal_item, index + 1, stringResource(access.label())),
            Modifier.sensitiveData(),
        )
    }
    item { Text(stringResource(R.string.journal_operations), Modifier.semantics { heading() }) }
    if (contact.operations.isEmpty()) item { Text(stringResource(R.string.journal_no_operations)) }
    itemsIndexed(contact.operations) { index, record ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(
                onClick = { if (!expanded.remove(index)) expanded.add(index) },
                modifier = Modifier.sensitiveData(),
            ) {
                Text(
                    stringResource(
                        R.string.journal_item,
                        index + 1,
                        stringResource(record.phase.label()),
                    ),
                    Modifier.sensitiveData(),
                )
            }
            if (index in expanded) RecordDetail(record)
        }
    }
}

@Composable
private fun RecordDetail(record: VaultRecord) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (record.incoming) R.string.journal_in else R.string.journal_out),
            Modifier.sensitiveData(),
        )
        val locale = textLocale()
        val hours = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hma"
        val deadline = runCatching {
            require(record.deadline <= Long.MAX_VALUE.toULong())
            val pattern = DateFormat.getBestDateTimePattern(locale, "dMMMyyyy$hours")
            DateTimeFormatter.ofPattern(pattern, locale)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(record.deadline.toLong()))
        }
            .getOrNull()
        Text(
            stringResource(
                R.string.journal_deadline,
                deadline ?: stringResource(R.string.journal_date_unknown),
            ),
            Modifier.sensitiveData(),
        )
        Text(stringResource(record.nextAction.label()), Modifier.sensitiveData())
        if (record.bodiesRemoved)
            Text(stringResource(R.string.journal_removed), Modifier.sensitiveData())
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
