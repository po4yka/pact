// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.ffi.DeviceRemoval
import dev.po4yka.pact.core.ffi.SavedDevice

/** Blocked devices are not contacts. The row shows their number and opens their screen. */
@Composable
internal fun BlockedDevicesRow(model: InboxModel, book: ContactBook) {
    val blocked = book.saved.count { it.blocked }
    if (blocked == 0) return
    DirectoryRow(R.string.blocked_title, DesignR.drawable.symbol_block, count = blocked) {
        model.withSelection(book) { model.directory.openBlocked() }
    }
}

/** Each device with its remove action, or with the reason why Pact keeps it. */
@Composable
internal fun BlockedDevicesScreen(model: InboxModel, modifier: Modifier = Modifier) {
    val state by model.state.collectAsState()
    val directory by model.book.collectAsState()
    val book = directory ?: return
    val blocked = book.saved.filter { it.blocked }
    val list = rememberLazyListState()
    ShowMessage(state, list)
    RequestScaffold(stringResource(R.string.blocked_title), model::back, modifier) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            list,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.message?.let { item { MessageText(it, contactLabel = "", durable = true) } }
            items(blocked.size) { index ->
                val device = blocked[index]
                key(book, device) { BlockedDeviceCard(model, book, device) }
            }
        }
    }
}

@Composable
private fun BlockedDeviceCard(model: InboxModel, book: ContactBook, device: SavedDevice) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DeviceName(device.name)
            FingerprintBlock(
                stringResource(R.string.device_fingerprint),
                device.deviceId,
                large = false,
                copyOwner = "${isolated(device.name)} · ${device.deviceId}",
            ) {
                DialogTerm(stringResource(R.string.device_reported), device.name)
            }
            RemoveDevice(model, book, device, RequestRoute.Blocked)
        }
    }
}

/** The remove action, or the reason why the core keeps the record. */
@Composable
internal fun RemoveDevice(
    model: InboxModel,
    book: ContactBook,
    device: SavedDevice,
    screen: RequestRoute = RequestRoute.Inbox,
) {
    when (device.removal) {
        DeviceRemoval.Allowed ->
            ConfirmAction(
                R.string.blocked_remove,
                stringResource(
                    R.string.blocked_remove_body,
                    isolated(device.name),
                    device.deviceId,
                ),
                target = "${isolated(device.name)} · ${device.deviceId}",
            ) {
                model.withSelection(book, screen) { model.directory.remove(device) }
            }
        DeviceRemoval.Linked -> Text(stringResource(R.string.blocked_linked))
        DeviceRemoval.Retired -> Text(stringResource(R.string.blocked_retired))
        DeviceRemoval.Revoked -> Text(stringResource(R.string.blocked_signed))
    }
}
