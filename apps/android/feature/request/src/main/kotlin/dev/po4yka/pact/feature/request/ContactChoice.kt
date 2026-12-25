// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.SavedContact
import java.util.Date

@Composable
internal fun ContactChoice(
    device: SavedContact,
    selected: Boolean,
    opensRequests: Boolean = false,
    onSelect: () -> Unit,
) {
    val available = device.effectiveAccess != ContactAccess.Paused
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier.sensitiveData().selectable(
                selected = selected,
                enabled = available,
                role = if (opensRequests) Role.Button else Role.RadioButton,
            ) {
                onSelect()
            },
        supportingContent = {
            Column {
                FingerprintBlock(
                    stringResource(R.string.device_fingerprint),
                    device.deviceId,
                    large = false,
                    copyOwner = device.label,
                ) {
                    device.localAlias?.let {
                        Text(
                            stringResource(R.string.alias_label, isolated(it)),
                            Modifier.sensitiveData(),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    DialogTerm(stringResource(R.string.device_reported), device.name)
                }
                if (available) {
                    Text(
                        stringResource(
                            if (opensRequests) R.string.book_open_requests
                            else if (selected) R.string.book_selected else R.string.book_choose,
                        ),
                        Modifier.sensitiveData(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
    ) {
        DeviceTrust(device)
    }
}

@Composable
internal fun DeviceTrust(device: SavedContact) {
    Column {
        device.localAlias?.let {
            Text(stringResource(R.string.alias_label, isolated(it)), Modifier.sensitiveData())
        }
        Text(device.name, Modifier.sensitiveData())
        device.introduced?.let { introduced ->
            val origin = if (introduced) R.string.contact_introduced else R.string.contact_person
            Text(stringResource(origin), Modifier.sensitiveData())
        }
        val status =
            when {
                device.access == ContactAccess.Paused -> R.string.contact_paused
                device.rotationPending -> R.string.book_rotation_pending
                device.access == ContactAccess.Checks -> R.string.contact_checks
                else -> null
            }
        if (status != null) Text(stringResource(status), Modifier.sensitiveData())
        device.remote?.let {
            Text(
                stringResource(R.string.remote_status, remoteMethodLabel(it)) +
                    device.verifiedAt
                        ?.let { instant ->
                            "\n" + dateTimeFormat().format(Date.from(instant))
                        }
                        .orEmpty(),
                Modifier.sensitiveData(),
            )
        }
    }
}
