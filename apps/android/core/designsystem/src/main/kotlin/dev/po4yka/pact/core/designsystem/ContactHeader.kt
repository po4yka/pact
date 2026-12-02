// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The local name of a contact, the device, and a status view (docs/DESIGN.md §4, §9.4): a
 * [ListItem] with a leading icon.
 *
 * The name is the name that the user gave during pairing. A name inside a request does not replace
 * it (docs/DESIGN.md §4). The header shows the name and the device name exactly as the caller gives
 * them. The name has the heading semantics.
 */
@Composable
public fun ContactHeader(
    localName: String,
    deviceName: String,
    status: StatusContent,
    modifier: Modifier = Modifier,
) {
    ListItem(
        modifier = modifier,
        leadingContent = {
            // The name follows the icon, so the icon has no description of its own.
            Icon(painter = painterResource(R.drawable.symbol_person), contentDescription = null)
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = deviceName)
                StatusView(status, Modifier.fillMaxWidth())
            }
        },
    ) {
        Text(
            text = localName,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
    }
}
