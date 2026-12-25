// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.DeviceRemoval
import dev.po4yka.pact.core.ffi.SavedDevice

/** Blocked devices are not contacts. This list shows them and lets the user remove a record. */
internal fun LazyListScope.blockedDevices(model: InboxModel, book: ContactBook) {
    val blocked = book.saved.filter { it.blocked }
    if (blocked.isEmpty()) return
    item { SectionTitle(stringResource(R.string.blocked_title)) }
    items(blocked.size) { index ->
        val device = blocked[index]
        key(book, device) {
            OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(device.name, Modifier.sensitiveData())
                    FingerprintBlock(
                        stringResource(R.string.device_fingerprint),
                        device.deviceId,
                        large = false,
                        copyOwner = "${isolated(device.name)} · ${device.deviceId}",
                    ) {
                        DialogTerm(stringResource(R.string.device_reported), device.name)
                    }
                    RemoveDevice(model, book, device)
                }
            }
        }
    }
}

/** The remove action, or the reason why the core keeps the record. */
@Composable
internal fun RemoveDevice(model: InboxModel, book: ContactBook, device: SavedDevice) {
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
                model.withSelection(book) { model.remove(device) }
            }
        DeviceRemoval.Linked -> Text(stringResource(R.string.blocked_linked))
        DeviceRemoval.Retired -> Text(stringResource(R.string.blocked_retired))
        DeviceRemoval.Revoked -> Text(stringResource(R.string.blocked_signed))
    }
}
