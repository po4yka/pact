// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

internal enum class VaultSection(val title: Int) {
    NAME(R.string.vault_label),
    DATA(R.string.vault_data),
    INCOMING(R.string.vault_incoming),
    JOURNAL(R.string.journal_title),
}

internal class VaultActions(
    val save: (String) -> Unit,
    val rotate: () -> Unit,
    val verify: () -> Unit,
    val rotateRecipient: () -> Unit,
    val prepare: () -> Unit = {},
    val clean: () -> Unit = {},
)

@Composable
internal fun VaultActionLabel(running: Boolean, progress: Int, title: Int) {
    if (running) ProgressIcon()
    Text(
        stringResource(if (running) progress else title),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (running) MaterialTheme.colorScheme.onSurface else LocalContentColor.current,
    )
}
