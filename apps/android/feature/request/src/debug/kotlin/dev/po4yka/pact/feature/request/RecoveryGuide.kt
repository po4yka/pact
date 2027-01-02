// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.RecoveredData
import dev.po4yka.pact.core.ffi.ReplacementPlan
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class RecoveryGuide(val records: RecoveredData, val plan: ReplacementPlan?) {
    val empty: Boolean
        get() =
            plan == null &&
                records.haptics == null &&
                records.history.isEmpty() &&
                records.contacts.isEmpty()
}

internal fun LazyListScope.replacementSteps(
    guide: RecoveryGuide,
    pick: () -> Unit,
    pair: () -> Unit,
) {
    val plan = guide.plan
    item {
        val title = if (plan == null) R.string.replace_remaining else R.string.replace_title
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
    }
    if (plan == null) {
        item { Text(stringResource(R.string.replace_old)) }
        item { TransferButton(R.string.pairing_start_title, pair) }
        return
    }
    item {
        Column {
            Text(stringResource(R.string.replace_source))
            Text(plan.sourceName, Modifier.sensitiveData())
            Text(plan.sourceId, Modifier.sensitiveData(), fontFamily = FontFamily.Monospace)
            Text(stringResource(R.string.replace_guide))
            TransferButton(R.string.replace_pick, pick)
            Text(stringResource(R.string.replace_new))
            Text(plan.replacementId, Modifier.sensitiveData(), fontFamily = FontFamily.Monospace)
        }
    }
    if (plan.remainingIds.isEmpty()) {
        item { Text(stringResource(R.string.replace_done)) }
    } else {
        item { Text(stringResource(R.string.replace_remaining)) }
        guide.records.contacts.forEach { contact ->
            if (!contact.revoked && contact.deviceId in plan.remainingIds) {
                item {
                    Column {
                        Text(contact.deviceName, Modifier.sensitiveData())
                        Text(
                            contact.deviceId,
                            Modifier.sensitiveData(),
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
        item { Text(stringResource(R.string.replace_compare)) }
        item { TransferButton(R.string.pairing_start_title, pair) }
    }
}

/** Keep the verified bytes. A document provider can change a URL after verification. */
@Composable
internal fun replacementPicker(
    archive: ArchiveOperations,
    operation: DirectoryOperation,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var checked by remember { mutableStateOf<ByteArray?>(null) }
    val failed = { operation.notice = R.string.replace_mismatch }
    val pick = documentPicker { uri ->
        scope.launch {
            attemptTransfer(failed) {
                val bytes = context.readDocument(uri, Document.Packet)
                operation.run(R.string.replace_mismatch) {
                    if (archive.checkLostDevice(bytes)) checked = bytes else failed()
                }
            }
        }
    }
    checked?.let { bytes ->
        PaneAlertDialog(
            onDismissRequest = { checked = null },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.replace_warning))
                }
            },
            confirmButton = {
                ProtectWindow()
                TransferButton(R.string.replace_share) {
                    checked = null
                    operation.run(R.string.replace_mismatch) {
                        if (!archive.checkLostDevice(bytes)) {
                            failed()
                            return@run
                        }
                        attemptTransfer({ operation.notice = R.string.transfer_error }) {
                            context.shareDocument(Document.Packet, bytes) {
                                check(
                                    scope.isActive &&
                                        lifecycle.currentState == Lifecycle.State.RESUMED,
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = { TransferButton(R.string.confirm_cancel) { checked = null } },
        )
    }
    return pick
}
