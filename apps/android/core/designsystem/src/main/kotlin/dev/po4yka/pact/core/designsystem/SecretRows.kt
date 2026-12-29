// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp

/**
 * A [secret] in numbered rows of 16 characters that the user writes down. A tap marks a row. The
 * user cannot select or copy the secret, because other applications can read the clipboard.
 */
@Composable
public fun SecretRows(secret: String, modifier: Modifier = Modifier) {
    var marked by remember { mutableStateOf<Int?>(null) }
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column {
            fingerprintRows(secret).forEachIndexed { index, code ->
                val number = index + 1
                val isMarked = marked == number
                SecretRow(number, code, isMarked, marked != null && !isMarked) {
                    marked = if (it) number else null
                }
            }
        }
    }
}

@Composable
private fun SecretRow(
    number: Int,
    code: String,
    marked: Boolean,
    dimmed: Boolean,
    onMark: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.code_row, number.toString())
    Row(
        Modifier.fillMaxWidth()
            .background(if (marked) colors.surfaceContainerHighest else Color.Transparent)
            .toggleable(marked, role = Role.Checkbox, onValueChange = onMark)
            .semantics { isSensitiveData = true }
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.clearAndSetSemantics { text = AnnotatedString(label) }) {
            RowBadge(number, marked)
        }
        CompositionLocalProvider(
            LocalContentColor provides if (dimmed) colors.onSurfaceVariant else colors.onSurface,
        ) {
            FingerprintText(code)
        }
    }
}
