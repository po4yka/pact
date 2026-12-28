// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun ManageDevicesRow(model: InboxModel, book: ContactBook) {
    DirectoryRow(R.string.device_manage, R.drawable.request_devices) {
        model.withSelection(book) { model.directory.openManage() }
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
    val list = rememberLazyListState()
    ShowMessage(state, list)
    RequestScaffold(stringResource(R.string.device_manage), model::back, modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = padding) {
            item {
                state.message?.let { MessageText(it, contactLabel = "", durable = true) }
                key(book) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        DeviceActions(model, book)
                        CircleActions(model, book)
                        ArchiveActions(model, book, haptics.enabled, haptics.apply)
                        ScanEmergency(model, radio)
                    }
                }
            }
        }
    }
}
