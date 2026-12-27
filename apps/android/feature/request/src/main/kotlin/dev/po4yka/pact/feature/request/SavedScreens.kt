// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun RevocationDialog(target: RevocationPreview, model: InboxModel) {
    val dismiss = { model.dismissRevocation(target) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.book_verified_revocation)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DialogTerm(stringResource(R.string.device_reported), target.name)
                FingerprintBlock(stringResource(R.string.device_fingerprint), target.deviceId)
                Text(stringResource(R.string.book_revoke_effect))
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton({ model.applyRevocation(target) }) {
                Text(stringResource(R.string.book_revoke))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}

@Composable
internal fun ConfirmAction(
    label: Int,
    body: String,
    target: String? = null,
    icon: Int? = null,
    action: () -> Unit,
) {
    var showing by remember(body) { mutableStateOf(false) }
    val title = stringResource(label)
    val button =
        if (target == null) Modifier
        else Modifier.sensitiveData().semantics { contentDescription = "$title · $target" }
    if (icon == null) TextButton({ showing = true }, button) { Text(title) }
    else DirectoryRow(label, icon, target) { showing = true }
    if (showing)
        AlertDialog(
            onDismissRequest = { showing = false },
            title = { Text(title) },
            text = { Text(body, Modifier.verticalScroll(rememberScrollState()).sensitiveData()) },
            confirmButton = {
                ProtectWindow()
                TextButton({
                    showing = false
                    action()
                }) {
                    Text(title)
                }
            },
            dismissButton = {
                TextButton({ showing = false }) { Text(stringResource(R.string.confirm_cancel)) }
            },
        )
}

@Composable
internal fun HistoryScreen(
    records: ImmutableList<RequestRecord>,
    model: InboxModel,
    modifier: Modifier = Modifier,
    contact: SavedContact? = null,
    lookup: Boolean? = null,
) {
    val displayed =
        if (contact == null) records else records.filter { it.deviceId == contact.deviceId }
    RequestScaffold(stringResource(R.string.book_history), model::back, modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (contact != null) item { Paragraph(contact.label, Modifier.sensitiveData()) }
            if (lookup != null)
                item {
                    Paragraph(
                        stringResource(
                            if (lookup) R.string.history_exact else R.string.history_missing,
                        ),
                    )
                }
            if (displayed.isEmpty()) item { Paragraph(stringResource(R.string.history_empty)) }
            else if (contact == null && lookup == null)
                item {
                    ConfirmAction(
                        R.string.history_clear,
                        stringResource(R.string.history_clear_body),
                        action = model::clearHistory,
                    )
                }
            displayed.forEach { record ->
                item { HistoryEntry(record) }
                record.terms?.let { terms(it) }
            }
        }
    }
}

@Composable
internal fun ExportRevocation(
    text: String,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    tools: TransferSlots? = null,
) {
    val context = LocalContext.current
    RequestScaffold(stringResource(R.string.book_export), close, modifier) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Paragraph(stringResource(R.string.book_export_body)) }
            item { tools?.revoke?.invoke(text) }
            item {
                Button({ shareText(context, text) }, Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.book_save))
                }
            }
        }
    }
}
