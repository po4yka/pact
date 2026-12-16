// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData

internal fun fingerprintGroups(value: String): List<String> = value.split(' ')

/** Highlight only the current reading position. This control cannot confirm a match. */
@Composable
internal fun Fingerprint(value: String) {
    val groups = remember(value) { fingerprintGroups(value) }
    var current by remember(value) { mutableIntStateOf(-1) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.highlight_hint), style = MaterialTheme.typography.bodyMedium)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 312.dp * LocalDensity.current.fontScale) 2 else 1
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.chunked(columns).forEachIndexed { row, line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        line.forEachIndexed { column, group ->
                            val index = row * columns + column
                            FingerprintGroup(
                                group,
                                index + 1,
                                groups.size,
                                current == index,
                                modifier = Modifier.weight(1f),
                            ) {
                                current = if (current == index) -1 else index
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FingerprintGroup(
    group: String,
    number: Int,
    total: Int,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shade by
        animateColorAsState(
            if (highlighted) colors.primary else colors.surfaceContainer,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "Reading position",
        )
    val spoken =
        stringResource(R.string.fingerprint_group, number, total, group.toList().joinToString(" "))
    Surface(
        onClick = toggle,
        modifier =
            modifier.sensitiveData().semantics {
                selected = highlighted
                contentDescription = spoken
            },
        shape = MaterialTheme.shapes.medium,
        color = shade,
        contentColor = if (highlighted) colors.onPrimary else colors.onSurface,
    ) {
        Row(
            modifier = Modifier.clearAndSetSemantics {}.heightIn(min = 48.dp).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(number.toString(), style = MaterialTheme.typography.labelMedium)
            Text(
                group,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
