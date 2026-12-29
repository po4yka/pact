// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun ManageDevicesRow(model: InboxModel, book: ContactBook) {
    DirectoryRow(R.string.device_manage, R.drawable.request_devices) {
        model.withSelection(book) { model.directory.openManage() }
    }
}

@Composable
internal fun ToolGroup(
    title: Int,
    note: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        OutlinedCard(Modifier.fillMaxWidth(), content = content)
        note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
    }
}

/**
 * The tools for the devices of the user and for recovery. One item keeps the state of the tools in
 * the composition when a message shows or the user scrolls.
 */
@Composable
internal fun ManageDevicesScreen(
    model: InboxModel,
    book: ContactBook,
    radio: RadioUi,
    haptics: TransferHaptics,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val list = retain { LazyListState() }
    var archive by remember(book) { mutableStateOf<ByteArray?>(null) }
    archive?.let {
        RestoreArchive(model, book, it, { archive = null }, modifier)
        return
    }
    ShowMessage(state, list)
    RequestScaffold(stringResource(R.string.device_manage), model::back, modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = padding) {
            item {
                state.message?.let { MessageText(it, contactLabel = "", durable = true) }
                key(book) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        DeviceActions(model, book)
                        ArchiveActions(model, book, haptics.enabled, haptics.apply) { archive = it }
                        ToolGroup(R.string.manage_paper, R.string.paper_help) {
                            ScanEmergency(model, radio)
                        }
                    }
                }
            }
        }
    }
}
