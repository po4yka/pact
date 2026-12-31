// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.StatusContent
import dev.po4yka.pact.core.designsystem.StatusRole
import dev.po4yka.pact.core.designsystem.StatusSymbol
import dev.po4yka.pact.core.designsystem.StatusView
import dev.po4yka.pact.core.designsystem.TrustStatePresentation
import dev.po4yka.pact.core.designsystem.content
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.SavedContact
import java.util.Date

/**
 * A contact of the directory: its names and fingerprint in a card, its status below, then a card
 * with its actions. [openRequests] is null for a paused contact. [trust] shows the action that can
 * end the pause.
 */
@Composable
internal fun ContactCard(
    device: SavedContact,
    added: NewContact?,
    openRequests: (() -> Unit)?,
    trust: (@Composable () -> Unit)?,
    details: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ContactSummary(device, added)
        OutlinedCard(Modifier.fillMaxWidth()) {
            if (openRequests != null) {
                DirectoryRow(
                    R.string.book_open_requests,
                    R.drawable.request_inbox,
                    device.label,
                    onClick = openRequests,
                )
                HorizontalDivider()
            }
            if (trust != null) {
                trust()
                HorizontalDivider()
            }
            details()
        }
    }
}

/** The contact at the top of its requests. Its fingerprint is large, thus it has no larger view. */
@Composable
internal fun ContactHeader(device: SavedContact) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ContactSummary(device, added = null, large = true)
    }
}

@Composable
private fun ContactSummary(device: SavedContact, added: NewContact?, large: Boolean = false) {
    OutlinedCard(Modifier.fillMaxWidth(), colors = newContactCardColors(added)) {
        if (added != null) NewContactLabel(added)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DeviceName(device.name, device.localAlias)
            if (large) {
                FingerprintBlock(
                    stringResource(R.string.device_fingerprint),
                    device.deviceId,
                    copyOwner = device.label,
                )
            } else DeviceFingerprint(device)
        }
    }
    contactStatus(device).forEach { StatusView(it, Modifier.fillMaxWidth()) }
}

@Composable
internal fun DeviceName(name: String, alias: String? = null) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(DesignR.drawable.symbol_smartphone), contentDescription = null)
        Column(Modifier.semantics(mergeDescendants = true) {}.sensitiveData()) {
            alias?.let {
                Text(
                    stringResource(R.string.alias_label, isolated(it)),
                    Modifier.sensitiveData(),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                name,
                Modifier.sensitiveData(),
                style =
                    if (alias == null) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.device_reported),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** The facts of the core about a contact. A pause does not hide how the contact was added. */
@Composable
@ReadOnlyComposable
private fun contactStatus(device: SavedContact): List<StatusContent> = buildList {
    val method = device.remote
    when {
        method != null ->
            add(
                StatusContent(
                    StatusRole.Attention,
                    StatusSymbol.Warning,
                    stringResource(R.string.remote_contact_check),
                    listOfNotNull(
                            remoteMethodLabel(method),
                            device.verifiedAt?.let { dateTimeFormat().format(Date.from(it)) },
                        )
                        .joinToString("\n"),
                ),
            )
        device.introduced == true ->
            add(
                StatusContent(
                    StatusRole.Attention,
                    StatusSymbol.Warning,
                    stringResource(R.string.contact_introduced),
                ),
            )
        device.introduced == false -> add(TrustStatePresentation.Verified.content())
    }
    if (device.effectiveAccess == ContactAccess.Paused) {
        add(TrustStatePresentation.Suspended.content())
    } else if (device.access == ContactAccess.Checks) {
        add(
            StatusContent(
                StatusRole.Neutral,
                StatusSymbol.HowToReg,
                stringResource(R.string.contact_checks),
            ),
        )
    }
}

private const val EXPANDED_ROTATION = 180f

/** A row that opens a screen or a task. [target] names the contact for TalkBack. */
@Composable
internal fun DirectoryRow(
    label: Int,
    icon: Int,
    target: String? = null,
    supporting: String? = null,
    expanded: Boolean? = null,
    count: Int? = null,
    disclosure: Boolean = true,
    onClick: () -> Unit,
) {
    val title = stringResource(label)
    val toggle =
        when (expanded) {
            null -> Modifier
            true -> Modifier.semantics { collapse { true.also { onClick() } } }
            false -> Modifier.semantics { expand { true.also { onClick() } } }
        }
    val owner =
        if (target == null) Modifier
        else Modifier.sensitiveData().semantics { contentDescription = "$title · $target" }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = owner.then(toggle).clickable(role = Role.Button, onClick = onClick),
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                count?.let { Text("$it", style = MaterialTheme.typography.bodyLarge) }
                if (disclosure) DisclosureIcon(expanded)
            }
        },
        supportingContent = supporting?.let { { Text(it) } },
    ) {
        Text(title)
    }
}

@Composable
private fun DisclosureIcon(expanded: Boolean?) {
    Icon(
        painterResource(
            if (expanded == null) R.drawable.request_disclosure else R.drawable.request_expand,
        ),
        contentDescription = null,
        Modifier.rotate(if (expanded == true) EXPANDED_ROTATION else 0f),
    )
}

@Composable
private fun DeviceFingerprint(device: SavedContact) {
    FingerprintBlock(
        stringResource(R.string.device_fingerprint),
        device.deviceId,
        large = false,
        copyOwner = device.label,
        canCompare = true,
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
}
