// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
 * [ListItem] with a leading icon, then the status view below it.
 *
 * The name is the name that the user gave during pairing. A name inside a request does not replace
 * it (docs/DESIGN.md §4). The header shows the name and the device name exactly as the caller gives
 * them. The device name has the primary text color, because the secondary color does not have a
 * contrast of 4.5:1 on each background. The name has the heading semantics. The list item merges
 * the name and the device name into its node. That node and the two text nodes are sensitive data:
 * only an accessibility tool gets them (docs/ARCHITECTURE.md §14.9).
 *
 * The status view is not in the list item. It has the same leading and trailing edges as the rows
 * below the header, [CONTENT_EDGE] from each side. If the status view is in the list item, it
 * starts after the slot of the icon, and its edge does not align with the text of the screen.
 */
@Composable
public fun ContactHeader(
    localName: String,
    deviceName: String,
    status: StatusContent,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        ListItem(
            modifier = Modifier.sensitiveData(),
            leadingContent = {
                Icon(painter = painterResource(R.drawable.symbol_person), contentDescription = null)
            },
            supportingContent = {
                Text(
                    text = deviceName,
                    modifier = Modifier.sensitiveData(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
        ) {
            Text(
                text = localName,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }.sensitiveData(),
            )
        }
        StatusView(
            status,
            Modifier.padding(start = CONTENT_EDGE, end = CONTENT_EDGE, bottom = STATUS_BOTTOM)
                .fillMaxWidth(),
        )
    }
}

/** The horizontal padding of a Material 3 [ListItem]: the edge of the content of a list screen. */
private val CONTENT_EDGE = 16.dp

/** The space below the status view: the vertical padding of a Material 3 [ListItem]. */
private val STATUS_BOTTOM = 8.dp
