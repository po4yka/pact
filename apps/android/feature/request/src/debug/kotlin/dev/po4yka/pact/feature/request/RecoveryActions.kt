// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.RecoveryAction
import dev.po4yka.pact.core.ffi.RecoveryJournal
import dev.po4yka.pact.core.ffi.RecoveryTask
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun RecoveryActions(
    model: InboxModel,
    book: ContactBook,
    opened: (() -> Unit)? = null,
    row: @Composable (Int, () -> Unit) -> Unit = { label, open -> TransferButton(label, open) },
) {
    val journal = model.persistent as? RecoveryJournal ?: return
    val operation = retain(model, book) { DirectoryOperation(model, book) }
    var tasks by retain(book) { mutableStateOf<ImmutableList<RecoveryTask>?>(null) }
    row(R.string.remote_resume) {
        operation.run(R.string.pending_failure) { tasks = journal.recoveryTasks(book.devices) }
    }
    tasks?.let { list ->
        DeviceTask(R.string.remote_resume, { tasks = null }) {
            Text(
                stringResource(
                    if (list.isEmpty()) R.string.pending_empty else R.string.pending_note,
                ),
            )
            list.forEach { task ->
                key(task) {
                    HorizontalDivider()
                    RecoveryItem(model, book, operation, task, opened)
                }
            }
        }
    }
    operation.Status()
}

private fun RecoveryAction.description(): Int =
    when (this) {
        RecoveryAction.Review -> R.string.pending_review
        RecoveryAction.AwaitReply -> R.string.pending_await
        RecoveryAction.ResendRequest -> R.string.pending_request
        RecoveryAction.ResendReply -> R.string.pending_reply
        RecoveryAction.RemotePairing -> R.string.pending_remote
        RecoveryAction.Rotation -> R.string.pending_rotation
        RecoveryAction.Introduction -> R.string.pending_intro
    }

@Composable
private fun RecoveryItem(
    model: InboxModel,
    book: ContactBook,
    operation: DirectoryOperation,
    task: RecoveryTask,
    opened: (() -> Unit)?,
) {
    val contact = task.contact
    if (contact != null) Text(contact.label, Modifier.sensitiveData())
    Text(stringResource(task.action.description()), Modifier.sensitiveData())
    when {
        task.action == RecoveryAction.RemotePairing -> RemoteActions(model, book, null, {}, true)
        contact?.access == ContactAccess.Paused ->
            Text(stringResource(R.string.pending_trust), Modifier.sensitiveData())
        task.action == RecoveryAction.Introduction || task.action == RecoveryAction.Rotation -> {
            val devices = model.persistent as? DeviceEnrollment ?: return
            var output by retain { mutableStateOf<DeviceDocument?>(null) }
            if (task.action == RecoveryAction.Introduction)
                IntroductionActions(book, devices, operation, output = { output = it })
            else if (contact != null)
                RotationActions(book, devices, operation, contact, output = { output = it })
            output?.let { document ->
                DeliverDeviceDocument(document, operation) { output = null }
            }
        }
        contact != null ->
            TransferButton(R.string.pending_open) {
                model.withSelection(book) { model.select(contact, opened) }
            }
    }
}
