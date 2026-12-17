// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A status: the symbol, the label, and the optional detail line of [status] in one row
 * (docs/DESIGN.md §3.1, §9.3, §9.4).
 *
 * The view is a [Surface] with the fixed container color and content color of the role. It is the
 * only component that uses a status color (docs/DESIGN.md §2.1). Color is never the only signal:
 * the view always shows the label. The symbol and the text are one semantics node, so TalkBack
 * reads the label and the detail line as one element. The node and its text nodes are sensitive
 * data: only an accessibility tool gets them (docs/ARCHITECTURE.md §14.9). The symbol grows with
 * the font scale.
 *
 * The view is as wide as its content. On a screen, give the view the full width of the content, so
 * that its leading and trailing edges are the edges of the text and the rows near it, for example
 * [ContactHeader].
 */
@Composable
public fun StatusView(status: StatusContent, modifier: Modifier = Modifier) {
    StatusSurface(status, modifier.semantics(mergeDescendants = true) { isSensitiveData = true })
}

/**
 * The [StatusView] without its own semantics node. Its text nodes are sensitive data.
 *
 * Use it only in a container that merges its children into one sensitive node, for example
 * [FactListItem]. A second merged node in such a container makes an empty TalkBack stop.
 */
@Composable
internal fun StatusSurface(status: StatusContent, modifier: Modifier = Modifier) {
    val colors = PactTheme.statusColors.colorOf(status.role)
    val symbolSize = with(LocalDensity.current) { SYMBOL_SIZE.toDp() }
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = colors.container,
        contentColor = colors.content,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                painter = painterResource(status.symbol.drawable),
                contentDescription = null,
                modifier = Modifier.size(symbolSize),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = status.label,
                    modifier = Modifier.sensitiveData(),
                    style = MaterialTheme.typography.bodyLarge,
                )
                status.detail?.let { detail ->
                    Text(
                        text = detail,
                        modifier = Modifier.sensitiveData(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** The size of the symbol: the line height of `bodyLarge`, so that it scales like the label. */
private val SYMBOL_SIZE = 24.sp
